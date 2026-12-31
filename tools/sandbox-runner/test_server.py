import base64, json, os, tempfile, threading, time, unittest, urllib.error, urllib.request
import server

TOKEN = "test-token-0123456789abcdef"


class RunnerTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        server.TIMEOUT_S = 3
        cls.audit = os.path.join(tempfile.mkdtemp(), "audit.jsonl")
        cls.http = server.make_server("127.0.0.1", 0, TOKEN, cls.audit, "runner-under-test")
        threading.Thread(target=cls.http.serve_forever, daemon=True).start()
        cls.url = f"http://127.0.0.1:{cls.http.server_address[1]}/mcp"

    @classmethod
    def tearDownClass(cls):
        cls.http.shutdown()
        cls.http.sessions.close_all()

    def post(self, method, params=None, sid=None, token=TOKEN):
        headers = {"Authorization": f"Bearer {token}"}
        if sid:
            headers["Mcp-Session-Id"] = sid
        body = json.dumps({"jsonrpc": "2.0", "id": 1, "method": method, "params": params or {}}).encode()
        with urllib.request.urlopen(urllib.request.Request(self.url, body, headers)) as r:
            return json.load(r), r.headers.get("Mcp-Session-Id")

    def session(self):
        return self.post("initialize")[1]

    def run_cmd(self, command, sid=None):
        params = {"name": "run_command", "arguments": {"command": command}}
        return self.post("tools/call", params, sid or self.session())[0]["result"]["content"][0]["text"]

    def test_wrong_token_is_rejected(self):
        with self.assertRaises(urllib.error.HTTPError) as ctx:
            self.post("initialize", token="nope")
        self.assertEqual(401, ctx.exception.code)

    def test_files_persist_inside_a_session_only(self):
        a, b = self.session(), self.session()
        self.run_cmd("echo hi > f.txt", a)
        self.assertIn("hi", self.run_cmd("cat f.txt", a))
        self.assertIn("exit code 1", self.run_cmd("test -f f.txt", b))

    def test_environment_host_files_and_network_are_hidden(self):
        os.environ["SECRET_PROBE"] = "leak"
        self.assertNotIn("leak", self.run_cmd("env"))
        self.assertIn("exit code", self.run_cmd(f"cat {os.path.abspath(server.__file__)}"))
        self.assertNotIn("AI-V0 sandbox", self.run_cmd(f"cat {os.path.abspath(server.__file__)}"))
        devices = self.run_cmd("cat /proc/net/dev")
        self.assertNotIn("eth0", devices)

    def call(self, arguments, sid):
        params = {"name": "run_command", "arguments": arguments}
        return self.post("tools/call", params, sid)[0]["result"]

    def test_files_are_written_and_cannot_escape_the_workspace(self):
        sid = self.session()
        done = self.call({"command": "cat src/a.py", "files": {"src/a.py": "print(1)"}}, sid)
        self.assertIn("print(1)", done["content"][0]["text"])
        outside = "/tmp/aiv0-escape-probe"
        self.run_cmd(f"ln -s /tmp out; ln -s {outside} link; mkfifo pipe", sid)
        for name in ("../x", "/etc/x", "out/aiv0-escape-probe"):
            self.assertTrue(self.call({"command": "true", "files": {name: "owned"}}, sid)["isError"], name)
        self.call({"command": "true", "files": {"link": "owned", "pipe": "ok"}}, sid)
        self.assertFalse(os.path.exists(outside))

    def test_system_is_read_only(self):
        self.assertNotIn("exit code 0", self.run_cmd("touch /usr/x"))

    def test_timeout_kills_background_processes(self):
        self.assertIn("timed out", self.run_cmd("sleep 61 & sleep 62"))
        def alive():
            found = []
            for pid in filter(str.isdigit, os.listdir("/proc")):
                try:
                    with open(f"/proc/{pid}/cmdline", "rb") as f:
                        if f.read() in (b"sleep\x0061\x00", b"sleep\x0062\x00"):
                            found.append(pid)
                except OSError:
                    pass
            return found

        deadline = time.monotonic() + 3  # namespace teardown is asynchronous
        while alive() and time.monotonic() < deadline:
            time.sleep(0.05)
        self.assertEqual([], alive())

    def result(self, arguments, sid=None):
        return self.call(arguments, sid or self.session())

    def report(self, command, sid=None, **extra):
        return self.result({"command": command, **extra}, sid)["structuredContent"]

    def test_runner_describes_itself_and_passes_its_self_test(self):
        d = self.post("aiv0/runner.describe", sid=self.session())[0]["result"]
        self.assertEqual(("runner-under-test", 1, "bubblewrap", "none", True),
                         (d["runnerId"], d["protocol"], d["backend"]["name"], d["network"], d["selfTest"]))
        self.assertIn("python", d["toolchains"])
        self.assertEqual(server.policy_digest(), d["policyDigest"])

    def test_notifications_are_never_executed_or_listed_as_tools(self):
        sid = self.session()
        body = json.dumps({"jsonrpc": "2.0", "method": "tools/call", "params": {
            "name": "run_command", "arguments": {"command": "touch made-by-notification"}}}).encode()
        request = urllib.request.Request(self.url, body, {"Authorization": f"Bearer {TOKEN}", "Mcp-Session-Id": sid})
        with urllib.request.urlopen(request) as r:
            self.assertEqual(202, r.status)
        self.assertIn("exit code 1", self.run_cmd("test -f made-by-notification", sid))
        tools = self.post("tools/list", sid=sid)[0]["result"]["tools"]
        self.assertEqual(["run_command"], [t["name"] for t in tools])

    def test_dns_tcp_and_udp_are_denied(self):
        probe = (
            "python3 - <<'P'\n"
            "import socket\n"
            "for name, f in (('dns', lambda: socket.getaddrinfo('example.com', 80)),\n"
            "                ('tcp', lambda: socket.create_connection(('1.1.1.1', 80), 1)),\n"
            "                ('udp', lambda: socket.socket(socket.AF_INET, socket.SOCK_DGRAM).sendto(b'x', ('1.1.1.1', 53)))):\n"
            "    try: f(); print(name, 'OPEN')\n"
            "    except OSError: print(name, 'denied')\n"
            "P")
        text = self.run_cmd(probe)
        for line in ("dns denied", "tcp denied", "udp denied"):
            self.assertIn(line, text)

    def test_outputs_are_returned_and_links_are_not_followed(self):
        sid = self.session()
        report = self.report("echo changed > a.txt; echo new > b.txt; rm gone.txt; ln -s /etc/passwd leak; mkfifo p",
                             sid, files={"a.txt": "a", "same.txt": "s", "gone.txt": "g"})
        got = {o["path"]: base64.b64decode(o["contentB64"]) for o in report["outputs"]}
        self.assertEqual({"a.txt": b"changed\n", "b.txt": b"new\n"}, got)
        self.assertEqual(["gone.txt"], report["deleted"])

    def test_requested_timeout_is_enforced_and_reported(self):
        started = time.monotonic()
        report = self.report("sleep 30", timeout_ms=700)
        self.assertEqual(("TIMED_OUT", None, []), (report["reason"], report["exitCode"], report["outputs"]))
        self.assertLess(time.monotonic() - started, 2.5)

    def test_process_count_limit(self):
        report = self.report("i=0; while [ $i -lt 200 ]; do sleep 5 & i=$((i+1)); done; sleep 5")
        self.assertEqual(("RESOURCE_LIMIT", "processes"), (report["reason"], report["limit"]))

    def test_tree_memory_limit(self):
        old = server.TOTAL_RSS_BYTES
        server.TOTAL_RSS_BYTES = 120 * server.MB
        try:
            report = self.report("python3 -c 'import time; x=bytearray(200*1024*1024); time.sleep(5)'")
        finally:
            server.TOTAL_RSS_BYTES = old
        self.assertEqual(("RESOURCE_LIMIT", "memory"), (report["reason"], report["limit"]))

    def test_disk_and_single_file_limits(self):
        old = server.DISK_BYTES, server.FILE_BYTES
        server.DISK_BYTES, server.FILE_BYTES = 3 * server.MB, 2 * server.MB
        try:
            disk = self.report("for i in 1 2 3 4; do head -c 1500000 /dev/zero > f$i; done; sleep 2")
            one = self.report("exec head -c 9000000 /dev/zero > big")
        finally:
            server.DISK_BYTES, server.FILE_BYTES = old
        self.assertEqual(("RESOURCE_LIMIT", "disk"), (disk["reason"], disk["limit"]))
        self.assertEqual(("RESOURCE_LIMIT", "file-size"), (one["reason"], one["limit"]))

    def test_closing_the_session_cancels_the_running_command(self):
        sid, box = self.session(), {}
        worker = threading.Thread(target=lambda: box.update(self.report("sleep 3", sid)))
        worker.start()
        time.sleep(0.5)
        started = time.monotonic()
        urllib.request.urlopen(urllib.request.Request(
            self.url, method="DELETE", headers={"Authorization": f"Bearer {TOKEN}", "Mcp-Session-Id": sid}))
        worker.join(5)
        self.assertEqual("CANCELLED", box["reason"])
        self.assertLess(time.monotonic() - started, 1.5)

    def test_a_run_id_is_executed_once(self):
        sid = self.session()
        params = {"name": "run_command", "arguments": {"command": "echo x >> n; wc -l < n", "run_id": "run-1"}}
        self.assertIn("result", self.post("tools/call", params, sid)[0])
        self.assertEqual(-32000, self.post("tools/call", params, sid)[0]["error"]["code"])
        self.assertIn("1", self.run_cmd("wc -l < n", sid))

    def test_server_enforces_input_limits(self):
        big = self.result({"command": "true", "files": {"a": "x" * (server.MB + 1)}})
        many = self.result({"command": "true", "files": {f"f{i}": "" for i in range(102)}})
        self.assertTrue(big["isError"] and many["isError"])

    def test_audit_holds_no_command_content_or_token(self):
        canary = "CANARY-SECRET-93f1"
        self.report(f"echo {canary}", run_id="run-audit", files={f"{canary}.txt": canary})
        with open(self.audit, encoding="utf-8") as f:
            log = f.read()
        self.assertIn("run-audit", log)
        self.assertNotIn(canary, log)
        self.assertNotIn(TOKEN, log)

    def test_background_processes_die_when_the_command_exits(self):
        self.run_cmd("sleep 47 & exit 0")
        time.sleep(0.5)
        for pid in filter(str.isdigit, os.listdir("/proc")):
            try:
                with open(f"/proc/{pid}/cmdline", "rb") as f:
                    self.assertNotEqual(b"sleep\x0047\x00", f.read())
            except OSError:
                pass


if __name__ == "__main__":
    unittest.main()
