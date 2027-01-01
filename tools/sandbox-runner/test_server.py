import base64, itertools, json, os, shutil, subprocess, tempfile, threading, time, unittest, urllib.error, urllib.request

import server

TOKEN = "test-token-0123456789abcdef"
CGROUP = server.CgroupV2(os.environ.get("AIV0_CGROUP_ROOT"))


def environment_workaround():
    """Some containers mask /proc, which makes a private procfs mount impossible (`--proc` fails with
    EPERM). Only in this TEST SUITE the sandbox argv is then swapped for a read-only bind of the
    container's /proc (and `--disable-userns`, which needs a writable procfs, is dropped: the seccomp
    filter below forbids namespace creation anyway). The production argv keeps `--proc`; the runner's
    self test reports host_proc isolation as unavailable in such an environment instead of hiding it."""
    real = server.sandbox_argv
    probe = subprocess.run(real(tempfile.gettempdir(), "x86_64", True) + ["true"], capture_output=True, text=True)
    if probe.returncode == 0 or "mount proc" not in probe.stderr:
        return False
    server.sandbox_argv = lambda upload_dir, arch, with_seccomp: (
        lambda a: a[:a.index("--proc")] + ["--ro-bind", "/proc", "/proc"] + a[a.index("--proc") + 2:]
    )([x for x in real(upload_dir, arch, with_seccomp) if x != "--disable-userns"])
    return True


DEGRADED_PROC = environment_workaround()


PROBE_SLEEPS = (61, 62, 3, 4, 47)   # durations no other process on the test host is likely to sleep


def leftover_sleeps():
    found = []
    for pid in filter(str.isdigit, os.listdir("/proc")):
        try:
            with open(f"/proc/{pid}/cmdline", "rb") as f:
                if f.read() in {b"sleep\x00%d\x00" % d for d in PROBE_SLEEPS}:
                    found.append(pid)
        except OSError:
            pass
    return found


class RunnerTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        if shutil.which("bwrap") is None:
            raise unittest.SkipTest("bubblewrap is not installed; the runner tests need the real backend")
        if DEGRADED_PROC:
            print("\nENVIRONMENT: private /proc unavailable in this container — tests run with --ro-bind /proc\n"
                  "             (CI runs the production --proc argv); the runner self test reports this.", flush=True)
        cls.audit = os.path.join(tempfile.mkdtemp(), "audit.jsonl")
        cls.http = server.make_server("127.0.0.1", 0, TOKEN, cls.audit, "runner-under-test",
                                      os.environ.get("AIV0_CGROUP_ROOT"))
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

    def result(self, arguments, sid=None):
        params = {"name": "run_command", "arguments": arguments}
        reply = self.post("tools/call", params, sid or self.session())[0]
        self.assertNotIn("error", reply, reply.get("error"))
        return reply["result"]["structuredContent"]

    def run_cmd(self, command, sid=None, **extra):
        arguments = {"command": command, "run_id": f"run-{time.time_ns()}-{next(COUNTER)}"}
        arguments.update(extra)
        return self.result(arguments, sid)

    def text(self, command, sid=None, **extra):
        return self.run_cmd(command, sid, **extra)["text"]

    # ---- protocol ----

    def test_wrong_token_is_rejected(self):
        with self.assertRaises(urllib.error.HTTPError) as ctx:
            self.post("initialize", token="nope")
        self.assertEqual(401, ctx.exception.code)

    def test_runner_describes_itself_its_protocol_and_every_enforcement_mechanism(self):
        d = self.post("aiv0/runner.describe", sid=self.session())[0]["result"]
        self.assertEqual(("runner-under-test", 2, "bubblewrap", "none"), (d["runnerId"], d["protocol"], d["backend"]["name"], d["network"]))
        self.assertEqual(sorted(server.ENFORCEMENT_KEYS), sorted(d["enforcement"]))
        self.assertEqual(server.policy_digest(server.enforcement_map(CGROUP, "x86_64"), "x86_64"), d["policyDigest"])
        self.assertEqual(d["selfTest"], not d["selfTestProblems"])
        self.assertEqual(set(d["toolchains"]) <= {"python", "java", "kotlinc"}, True)
        # Every mechanism claimed is one of the known kernel mechanisms or an honest "none".
        for key, mechanism in d["enforcement"].items():
            self.assertTrue(mechanism == "none" or any(tag in mechanism for tag in ("ns", "bwrap", "rlimit", "cgroup", "tmpfs", "pipe", "timer", "pidns", "caps", "procfs")), (key, mechanism))

    def test_the_policy_digest_changes_with_any_limit_or_mechanism(self):
        base = server.policy_digest(server.enforcement_map(CGROUP, "x86_64"), "x86_64")
        old = server.DISK_BYTES
        try:
            server.DISK_BYTES = old + 1
            self.assertNotEqual(base, server.policy_digest(server.enforcement_map(CGROUP, "x86_64"), "x86_64"))
        finally:
            server.DISK_BYTES = old
        live = server.enforcement_map(CGROUP, "x86_64")
        enforced = next(k for k, v in live.items() if v != "none")
        unenforced = next(k for k, v in live.items() if v == "none")
        self.assertNotEqual(base, server.policy_digest(dict(live, **{enforced: "none"}), "x86_64"))
        self.assertNotEqual(base, server.policy_digest(dict(live, **{unenforced: "cgroup-v2"}), "x86_64"))
        self.assertEqual(base, server.policy_digest(live, "x86_64"))

    def test_a_run_requires_a_run_id_and_a_run_id_is_executed_once(self):
        sid = self.session()
        params = {"name": "run_command", "arguments": {"command": "echo x"}}
        self.assertEqual(-32602, self.post("tools/call", params, sid)[0]["error"]["code"])
        params["arguments"]["run_id"] = "run-once"
        self.assertIn("result", self.post("tools/call", params, sid)[0])
        self.assertEqual(-32000, self.post("tools/call", params, sid)[0]["error"]["code"])

    def test_a_run_whose_required_limit_is_unenforced_is_refused_before_starting(self):
        sid = self.session()
        enforcement = self.http.enforcement
        unenforced = [k for k, v in enforcement.items() if v == "none"]
        if not unenforced:
            self.skipTest("this runner enforces every limit (nothing to refuse)")
        reply = self.post("tools/call", {"name": "run_command", "arguments": {
            "command": "echo started > /work/started", "run_id": "run-refused", "required_enforcement": server.ENFORCEMENT_KEYS}}, sid)[0]
        self.assertEqual((-32001, unenforced), (reply["error"]["code"], reply["error"]["message"].split(": ")[1].split(", ")))
        self.assertEqual("UNKNOWN", self.post("aiv0/run.status", {"run_id": "run-refused"}, sid)[0]["result"]["state"])

    def test_notifications_are_never_executed_or_listed_as_tools(self):
        sid = self.session()
        body = json.dumps({"jsonrpc": "2.0", "method": "tools/call", "params": {
            "name": "run_command", "arguments": {"command": "echo x", "run_id": "run-notification"}}}).encode()
        request = urllib.request.Request(self.url, body, {"Authorization": f"Bearer {TOKEN}", "Mcp-Session-Id": sid})
        with urllib.request.urlopen(request) as r:
            self.assertEqual(202, r.status)
        self.assertEqual("UNKNOWN", self.post("aiv0/run.status", {"run_id": "run-notification"}, sid)[0]["result"]["state"])
        self.assertEqual(["run_command"], [t["name"] for t in self.post("tools/list", sid=sid)[0]["result"]["tools"]])
        self.assertEqual("run_id", self.post("tools/list", sid=sid)[0]["result"]["tools"][0]["inputSchema"]["required"][-1])

    # ---- isolation ----

    def test_files_are_per_run_and_never_leak_into_the_next_run_of_the_same_session(self):
        sid = self.session()
        done = self.result({"command": "echo secret-marker > f.txt; mkdir -p d; echo x > d/g.txt", "run_id": "run-a", "files": {"in.txt": "input"}}, sid)
        self.assertEqual({"f.txt", "d/g.txt"}, {o["path"] for o in done["outputs"]})
        self.assertIn("secret-marker", base64.b64decode(next(o for o in done["outputs"] if o["path"] == "f.txt")["contentB64"]).decode())
        self.assertEqual("run-a", self.post("aiv0/run.status", {"run_id": "run-a"}, sid)[0]["result"]["runId"])
        # Same session, no files sent: nothing of the previous run exists.
        again = self.result({"command": "ls -A /work; test -e f.txt && echo LEAK-f || echo clean-f; test -e d/g.txt && echo LEAK-d || echo clean-d; test -e in.txt && echo LEAK-in || echo clean-in", "run_id": "run-b"}, sid)
        self.assertNotIn("LEAK", again["text"])
        self.assertEqual(3, again["text"].count("clean-"))
        # And when a different file IS sent, the earlier ones are still absent.
        partial = self.result({"command": "ls -A /work; test -e f.txt && echo LEAK || echo clean", "run_id": "run-c", "files": {"other.txt": "x"}}, sid)
        self.assertNotIn("LEAK", partial["text"])
        self.assertIn("clean", partial["text"])
        self.assertIn("other.txt", partial["text"])

    def test_outputs_are_returned_with_hashes_and_links_are_never_followed(self):
        report = self.result({"command": "echo changed > a.txt; echo new > b.txt; rm gone.txt; rm -rf sub; ln -s /etc/passwd leak; mkfifo p; mkdir -p sub && echo deep > sub/deep.txt",
                              "run_id": "run-outputs", "files": {"a.txt": "a", "same.txt": "s", "gone.txt": "g", "sub/old.txt": "o"}})
        got = {o["path"]: base64.b64decode(o["contentB64"]) for o in report["outputs"]}
        self.assertEqual({"a.txt": b"changed\n", "b.txt": b"new\n", "sub/deep.txt": b"deep\n"}, got)
        self.assertEqual(["gone.txt", "sub/old.txt"], report["deleted"])
        self.assertEqual(report["outputs"][0]["sha256"], server.hashlib.sha256(got[report["outputs"][0]["path"]]).hexdigest())
        self.assertEqual("EXITED", report["reason"])
        self.assertEqual(0, report["exitCode"])

    def test_environment_host_files_and_network_are_hidden(self):
        os.environ["SECRET_PROBE"] = "leak"
        self.assertNotIn("leak", self.text("env"))
        self.assertNotIn("AI-V0 sandbox", self.text(f"cat {os.path.abspath(server.__file__)} 2>&1"))
        self.assertNotIn("token", self.text("cat /proc/self/environ 2>/dev/null | tr '\\0' '\\n'"))
        self.assertNotIn("eth0", self.text("cat /proc/net/dev"))
        probe = ("python3 - <<'P'\nimport socket\n"
                 "for name, f in (('dns', lambda: socket.getaddrinfo('example.com', 80)),\n"
                 "                 ('tcp', lambda: socket.create_connection(('1.1.1.1', 80), 1)),\n"
                 "                 ('udp', lambda: socket.socket(socket.AF_INET, socket.SOCK_DGRAM).sendto(b'x', ('1.1.1.1', 53)))):\n"
                 "    try: f(); print(name, 'OPEN')\n"
                 "    except OSError: print(name, 'denied')\nP")
        for line in ("dns denied", "tcp denied", "udp denied"):
            self.assertIn(line, self.text(probe))

    def test_system_and_uploads_are_read_only_and_writes_outside_the_workspace_fail(self):
        self.assertNotIn("exit code 0", self.text("touch /usr/x"))
        self.assertNotIn("exit code 0", self.text("touch /upload/x 2>&1"))
        outside = "/tmp/aiv0-escape-probe"
        self.text(f"ln -s /tmp out; ln -s {outside} link; mkfifo pipe; echo owned > link 2>&1; echo owned > out/aiv0-escape-probe 2>&1")
        self.assertFalse(os.path.exists(outside))
        # "out/..." and "link" need no refusal: each run's upload dir is fresh, so they are plain new
        # files there — the links a previous run planted existed only in that run's (now gone) workspace.
        for index, name in enumerate(("../x", "/etc/x", "a/../b", "", "a//b", "a/./b", "a/", "/abs", "a\\b", ".", "..")):
            reply = self.post("tools/call", {"name": "run_command", "arguments": {"command": "true", "run_id": f"run-path-{index}", "files": {name: "owned"}}}, self.session())[0]
            self.assertTrue(reply["result"].get("isError"), name)
        self.assertFalse(os.path.exists(outside))

    def test_unsafe_input_file_paths_and_sizes_are_refused(self):
        big = self.post("tools/call", {"name": "run_command", "arguments": {"command": "true", "run_id": "run-big", "files": {"a": "x" * (server.MB + 1)}}}, self.session())[0]["result"]
        many = self.post("tools/call", {"name": "run_command", "arguments": {"command": "true", "run_id": "run-many", "files": {f"f{i}": "" for i in range(102)}}}, self.session())[0]["result"]
        self.assertTrue(big["isError"] and many["isError"])

    def test_sandboxed_code_cannot_create_namespaces_mount_or_use_keyctl_but_can_fork(self):
        script = ("unshare -Ur true 2>&1 || echo UNSHARE_BLOCKED; mkdir -p /tmp/m; mount -t tmpfs none /tmp/m 2>&1 | head -1 || true; "
                  "python3 -c 'import ctypes, os, threading\n"
                  "libc = ctypes.CDLL(None, use_errno=True)\n"
                  "for name, nr in ((\"keyctl\", 250), (\"add_key\", 248), (\"unshare\", 272), (\"setns\", 308), (\"ptrace\", 101)):\n"
                  "    ctypes.set_errno(0); libc.syscall(ctypes.c_long(nr), *[ctypes.c_long(0)] * 6); print(name, ctypes.get_errno())\n"
                  "threading.Thread(target=lambda: print(\"thread-ok\")).start()\n"
                  "pid = os.fork()\n"
                  "if pid == 0: os._exit(0)\n"
                  "os.waitpid(pid, 0); print(\"fork-ok\")' 2>&1")
        text = self.text(script)
        self.assertIn("UNSHARE_BLOCKED", text)
        self.assertIn("fork-ok", text)
        self.assertIn("thread-ok", text)
        for name in ("keyctl", "add_key", "unshare", "setns", "ptrace"):
            self.assertRegex(text, rf"{name} [1-9]", f"{name} was not refused")   # non-zero errno
        self.assertNotIn("exit code 0", self.text("mount -t tmpfs none /tmp 2>&1"))

    # ---- kernel-enforced limits ----

    def test_requested_timeout_is_enforced_and_kills_background_processes(self):
        started = time.monotonic()
        report = self.run_cmd("sleep 61 & sleep 62", timeout_ms=700)
        self.assertEqual(("TIMED_OUT", "TIMED_OUT", None, []), (report["reason"], report["state"], report["exitCode"], report["outputs"]))
        self.assertLess(time.monotonic() - started, 2.5)
        deadline = time.monotonic() + 3  # namespace teardown is asynchronous
        while leftover_sleeps() and time.monotonic() < deadline:
            time.sleep(0.05)
        self.assertEqual([], leftover_sleeps())

    def test_per_process_memory_limit_is_enforced_by_the_kernel(self):
        report = self.run_cmd(f"python3 -c 'x = bytearray({server.PROCESS_MEMORY_BYTES + 64 * server.MB}); print(\"ALLOCATED\")'")
        self.assertEqual("EXITED", report["reason"])
        self.assertNotEqual(0, report["exitCode"])
        self.assertNotIn("\nALLOCATED\n", report["text"])
        self.assertIn("MemoryError", report["text"])

    def test_single_file_size_limit_is_enforced_by_the_kernel(self):
        report = self.run_cmd(f"head -c {server.FILE_BYTES + 1} /dev/zero > /work/big")
        self.assertEqual(("RESOURCE_LIMIT", "file-size"), (report["reason"], report["limit"]))
        self.assertEqual([], report["outputs"])

    def test_workspace_disk_limit_is_enforced_by_the_tmpfs_size(self):
        each = server.FILE_BYTES - server.MB
        count = server.DISK_BYTES // each + 2
        report = self.run_cmd(f"n=0; for i in $(seq 1 {count}); do head -c {each} /dev/zero > /work/f$i 2>/dev/null || break; n=$((n+1)); done; "
                              f"echo written=$n; df -k /work | tail -1 | awk '{{print $2}}'")
        self.assertEqual("EXITED", report["reason"])
        self.assertRegex(report["text"], rf"written={server.DISK_BYTES // each}")
        self.assertEqual(str(server.DISK_BYTES // 1024), report["text"].split("\n")[1].strip())

    def test_open_file_limit_is_enforced_by_the_kernel(self):
        report = self.run_cmd("python3 -c 'import os, sys\nn = 0\ntry:\n    while True: os.open(\"/dev/null\", os.O_RDONLY); n += 1\nexcept OSError: pass\nprint(\"opened\", n)\nsys.exit(0 if n < %d else 1)'" % (server.NOFILE + 10))
        self.assertEqual(0, report["exitCode"], report["text"])

    def test_output_capture_is_bounded_by_construction(self):
        report = self.run_cmd(f"head -c {server.CAPTURE_BYTES * 3} /dev/zero | tr '\\0' 'x'; echo; echo done")
        self.assertLessEqual(len(report["text"]), server.OUTPUT_CHARS + 100)
        self.assertIn("[output truncated]", report["text"])
        self.assertEqual(0, report["exitCode"])
        self.assertTrue(report["text"].startswith("x" * 1000))
        self.assertNotIn("done", report["text"])

    def test_every_run_inherits_the_kernel_rlimits_and_the_hardened_process_flags(self):
        # RLIMIT_CPU (timeout + 1s per process) can never fire before the wall-clock timeout ends the
        # run, so it is verified as a setting, together with the other rlimits, from inside the sandbox.
        text = self.text("python3 -c 'import resource\n"
                         "for n in (\"CPU\", \"AS\", \"FSIZE\", \"NOFILE\", \"CORE\"):\n"
                         "    lim = getattr(resource, \"RLIMIT_\" + n)\n"
                         "    print(n, resource.getrlimit(lim)[0])'", timeout_ms=12000)
        for line in ("CPU 13", f"AS {server.PROCESS_MEMORY_BYTES}", f"FSIZE {server.FILE_BYTES}",
                     f"NOFILE {server.NOFILE}", "CORE 0"):
            self.assertIn(line, text)
        status = self.text("grep -E 'CapEff|NoNewPrivs|Seccomp:' /proc/self/status")
        for line in ("CapEff:\t0000000000000000", "NoNewPrivs:\t1", "Seccomp:\t2"):
            self.assertIn(line, status)

    @unittest.skipUnless(CGROUP.available, "cgroup v2 delegation unavailable here: tree limits are reported 'none' and runs requiring them are refused")
    def test_tree_memory_limit_is_enforced_by_cgroup_v2(self):
        old = server.TREE_MEMORY_BYTES
        server.TREE_MEMORY_BYTES = 150 * server.MB
        try:
            report = self.run_cmd(f"python3 -c 'import time; x = bytearray({old + 64 * server.MB}); time.sleep(5)'")
        finally:
            server.TREE_MEMORY_BYTES = old
        self.assertEqual(("RESOURCE_LIMIT", "memory"), (report["reason"], report["limit"]))

    @unittest.skipUnless(CGROUP.available, "cgroup v2 delegation unavailable here: tree limits are reported 'none' and runs requiring them are refused")
    def test_process_count_limit_is_enforced_by_cgroup_v2(self):
        report = self.run_cmd(f"for i in $(seq 1 {server.MAX_PROCESSES * 2}); do sleep 5 & done; sleep 5")
        self.assertEqual(("RESOURCE_LIMIT", "processes"), (report["reason"], report["limit"]))
        deadline = time.monotonic() + 3
        while leftover_sleeps() and time.monotonic() < deadline:
            time.sleep(0.05)
        self.assertEqual([], leftover_sleeps())

    # ---- lifecycle ----

    def test_closing_the_session_cancels_and_waits_for_the_process_tree_to_die(self):
        sid, box = self.session(), {}
        worker = threading.Thread(target=lambda: box.update(self.run_cmd("sleep 3 & sleep 4", sid, run_id="run-cancel")))
        worker.start()
        time.sleep(0.5)
        started = time.monotonic()
        urllib.request.urlopen(urllib.request.Request(self.url, method="DELETE", headers={"Authorization": f"Bearer {TOKEN}", "Mcp-Session-Id": sid}))
        worker.join(5)
        self.assertEqual(("CANCELLED", "CANCELLED"), (box["reason"], box["state"]))
        self.assertLess(time.monotonic() - started, 1.5)
        self.assertEqual([], leftover_sleeps())
        with self.assertRaises(urllib.error.HTTPError) as gone:
            urllib.request.urlopen(urllib.request.Request(self.url, method="DELETE", headers={"Authorization": f"Bearer {TOKEN}", "Mcp-Session-Id": sid}))
        self.assertEqual(404, gone.exception.code)

    def test_run_status_is_fetchable_after_the_fact_and_unknown_runs_are_unknown(self):
        sid = self.session()
        self.result({"command": "echo done", "run_id": "run-status"}, sid)
        status = self.post("aiv0/run.status", {"run_id": "run-status"}, sid)[0]["result"]
        self.assertEqual(("COMPLETED", 0, "done"), (status["state"], status["result"]["exitCode"], status["result"]["text"].split("\n")[0]))
        self.assertEqual("UNKNOWN", self.post("aiv0/run.status", {"run_id": "run-never-seen"}, sid)[0]["result"]["state"])

    def test_background_processes_die_when_the_command_exits(self):
        self.text("sleep 47 & exit 0")
        deadline = time.monotonic() + 3
        while leftover_sleeps() and time.monotonic() < deadline:
            time.sleep(0.05)
        self.assertEqual([], leftover_sleeps())

    def test_two_concurrent_runs_on_one_runner_are_independent(self):
        results = {}

        def run(name, content):
            results[name] = self.result({"command": f"echo {content} > mine.txt; sleep 0.6; cat mine.txt; ls -A /work",
                                         "run_id": f"run-concurrent-{name}", "files": {"in.txt": content}}, self.session())

        threads = [threading.Thread(target=run, args=(n, f"payload-{n}")) for n in ("a", "b", "c")]
        for t in threads:
            t.start()
        for t in threads:
            t.join(20)
        for name in ("a", "b", "c"):
            self.assertEqual(0, results[name]["exitCode"], results[name]["text"])
            self.assertEqual([f"payload-{name}"], [line for line in results[name]["text"].splitlines() if line.startswith("payload-")])
            # Only the file the run created comes back; the unchanged upload is not an output.
            self.assertEqual({"mine.txt": f"payload-{name}\n"}, {o["path"]: base64.b64decode(o["contentB64"]).decode() for o in results[name]["outputs"]})

    def test_audit_holds_no_command_content_file_names_or_token(self):
        canary = "CANARY-SECRET-93f1"
        self.result({"command": f"echo {canary} > /work/{canary}.txt", "run_id": "run-audit", "files": {f"{canary}.txt": canary}})
        with open(self.audit, encoding="utf-8") as f:
            log = f.read()
        self.assertIn("run-audit", log)
        self.assertNotIn(canary, log)
        self.assertNotIn(TOKEN, log)


COUNTER = itertools.count(1)
if __name__ == "__main__":
    unittest.main()
