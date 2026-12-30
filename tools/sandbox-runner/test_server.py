import json, os, threading, time, unittest, urllib.error, urllib.request
import server

TOKEN = "test-token-0123456789abcdef"


class RunnerTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        server.TIMEOUT_S = 3
        cls.http = server.make_server("127.0.0.1", 0, TOKEN)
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


if __name__ == "__main__":
    unittest.main()
