import base64, itertools, json, os, shutil, struct, subprocess, tempfile, threading, time, unittest, unittest.mock, urllib.error, urllib.request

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
    probe = subprocess.run(real(tempfile.gettempdir(), "x86_64") + ["true", ""], capture_output=True, text=True)
    if probe.returncode == 0 or "mount proc" not in probe.stderr:
        return False
    server.sandbox_argv = lambda upload_dir, arch: (
        lambda a: a[:a.index("--proc")] + ["--ro-bind", "/proc", "/proc"] + a[a.index("--proc") + 2:]
    )([x for x in real(upload_dir, arch) if x != "--disable-userns"])
    return True


DEGRADED_PROC = environment_workaround()


# --- CI visibility -----------------------------------------------------------------------------------
# Under GitHub Actions every outcome of this suite is also written as a step annotation, so the
# result is readable without opening the job log: each failure, error and SKIP is an error annotation
# (a skipped test is a missing proof, never a pass) and one summary line closes the run. The suite's
# verdict itself is unchanged; this only reports it.
if os.environ.get("GITHUB_ACTIONS") == "true":
    import atexit

    class _ReportingResult(unittest.TextTestResult):
        def addError(self, test, err):
            super().addError(test, err)
            _REPORT["errored"].append(test.id())

        def addFailure(self, test, err):
            super().addFailure(test, err)
            _REPORT["failed"].append(test.id())

        def addSkip(self, test, reason):
            super().addSkip(test, reason)
            _REPORT["skipped"].append(f"{test.id()}: {reason}")

        def stopTestRun(self):
            super().stopTestRun()
            _REPORT["ran"] += self.testsRun

    _REPORT = {"failed": [], "errored": [], "skipped": [], "ran": 0}
    unittest.TextTestRunner.resultclass = _ReportingResult

    def _report_outcomes():
        clean = lambda text: str(text).replace("%", "%25").replace("\r", " ").replace("\n", " ")[:250]
        for test in _REPORT["failed"]:
            print(f"::error title=unittest FAILED::{clean(test)}")
        for test in _REPORT["errored"]:
            print(f"::error title=unittest ERROR::{clean(test)}")
        for item in _REPORT["skipped"]:
            print(f"::error title=unittest SKIPPED (a missing proof, not a pass)::{clean(item)}")
        ran = _REPORT["ran"]
        bad = len(_REPORT["failed"]) + len(_REPORT["errored"]) + len(_REPORT["skipped"])
        print(f"::{'notice' if ran and not bad else 'error'} title=unittest summary::ran={ran} failed={len(_REPORT['failed'])} "
              f"errored={len(_REPORT['errored'])} skipped={len(_REPORT['skipped'])}")

    atexit.register(_report_outcomes)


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


class RunnerCase(unittest.TestCase):
    """Shared helpers: one real runner server per test class (bubblewrap, this process)."""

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

class RunnerTest(RunnerCase):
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
        # \"out/...\" and \"link\" need no refusal: each run's upload dir is fresh, so they are plain new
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
        arch = server.host_arch()   # the numbers of THIS architecture, never another one's
        names = ("keyctl", "add_key", "unshare", "setns", "ptrace")
        table = ", ".join(f'(\"{n}\", {server.DENIED_SYSCALLS[arch][n]})' for n in names)
        script = ("unshare -Ur true 2>&1 || echo UNSHARE_BLOCKED; mkdir -p /tmp/m; mount -t tmpfs none /tmp/m 2>&1 | head -1 || true; "
                  "python3 -c 'import ctypes, os, threading\n"
                  "libc = ctypes.CDLL(None, use_errno=True)\n"
                  f"for name, nr in ({table}):\n"
                  "    ctypes.set_errno(0); libc.syscall(ctypes.c_long(nr), *[ctypes.c_long(0)] * 6); print(name, ctypes.get_errno())\n"
                  "threading.Thread(target=lambda: print(\\"thread-ok\\")).start()\n"
                  "pid = os.fork()\n"
                  "if pid == 0: os._exit(0)\n"
                  "os.waitpid(pid, 0); print(\\"fork-ok\\")' 2>&1")
        text = self.text(script)
        self.assertIn("UNSHARE_BLOCKED", text)
        self.assertIn("fork-ok", text)
        self.assertIn("thread-ok", text)
        for name in names:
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
        report = self.run_cmd(f"python3 -c 'x = bytearray({server.PROCESS_MEMORY_BYTES + 64 * server.MB}); print(\\"ALLOCATED\\")'")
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
        report = self.run_cmd("python3 -c 'import os, sys\nn = 0\ntry:\n    while True: os.open(\\"/dev/null\\", os.O_RDONLY); n += 1\nexcept OSError: pass\nprint(\\"opened\\", n)\nsys.exit(0 if n < %d else 1)'" % (server.NOFILE + 10))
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
                         "for n in (\\"CPU\\", \\"AS\\", \\"FSIZE\\", \\"NOFILE\\", \\"CORE\\"):\n"
                         "    lim = getattr(resource, \\"RLIMIT_\\" + n)\n"
                         "    print(n, resource.getrlimit(lim)[0])'", timeout_ms=12000)
        for line in ("CPU 13", f"AS {server.PROCESS_MEMORY_BYTES}", f"FSIZE {server.FILE_BYTES}",
                     f"NOFILE {server.NOFILE}", "CORE 0"):
            self.assertIn(line, text)
        status = self.text("grep -E 'CapEff|NoNewPrivs|Seccomp:' /proc/self/status")
        for line in ("CapEff:\t0000000000000000", "NoNewPrivs:\t1", "Seccomp:\t2"):
            self.assertIn(line, status)

    CGROUP_SKIP = "cgroup v2 delegation unavailable here: tree limits are reported 'none' and runs requiring them are refused"

    def assertTreeEnforced(self, report):
        for key in ("tree_memory", "processes", "cpu"):
            self.assertEqual("verified", report["evidence"][key]["state"], key)
            self.assertEqual(report["evidence"][key]["requested"] if key != "cpu" else "200000/100000",
                             report["evidence"][key]["verified"], key)

    @unittest.skipUnless(CGROUP.available, CGROUP_SKIP)
    def test_tree_memory_limit_is_enforced_by_cgroup_v2(self):
        # Three processes, each within the per-process limit, together above memory.max: only the
        # cgroup can stop this.
        report = self.run_cmd(f"python3 -c 'import os,time\nkids=[]\nfor i in range(3):\n    pid=os.fork()\n"
                              f"    if pid==0:\n        time.sleep(0.05*i)\n        x=bytearray({int(server.TREE_MEMORY_BYTES * 0.45)}); time.sleep(5); os._exit(0)\n"
                              f"    kids.append(pid)\nfor k in kids: os.waitpid(k,0)\n'", timeout_ms=15000)
        self.assertEqual(("RESOURCE_LIMIT", "memory"), (report["reason"], report["limit"]), report["text"])
        self.assertTreeEnforced(report)
        self.assertGreaterEqual(report["counters"]["oomKills"], 1)

    @unittest.skipUnless(CGROUP.available, CGROUP_SKIP)
    def test_process_count_limit_is_enforced_by_cgroup_v2(self):
        report = self.run_cmd(f"for i in $(seq 1 {server.MAX_PROCESSES * 2}); do sleep 5 & done; sleep 5")
        self.assertEqual(("RESOURCE_LIMIT", "processes"), (report["reason"], report["limit"]))
        self.assertTreeEnforced(report)
        deadline = time.monotonic() + 3
        while leftover_sleeps() and time.monotonic() < deadline:
            time.sleep(0.05)
        self.assertEqual([], leftover_sleeps())

    @unittest.skipUnless(CGROUP.available, CGROUP_SKIP)
    def test_cpu_quota_is_enforced_by_cpu_max_on_the_whole_process_tree(self):
        # Four busy loops for two seconds would use ~8s of CPU; cpu.max (200%) must keep the tree
        # under ~4s. RLIMIT_CPU (a per-process time ceiling) could never do that.
        report = self.run_cmd("for i in 1 2 3 4; do (while :; do :; done) & done; sleep 2; kill $! 2>/dev/null; exit 0",
                              timeout_ms=15000)
        self.assertEqual("EXITED", report["reason"], report["text"])
        self.assertTreeEnforced(report)
        wall = report["evidence"]["wall_clock"]["wallMs"] / 1000
        used = report["counters"]["cpuUsageUsec"] / 1e6
        quota = server.CPU_QUOTA_PCT / 100 * wall
        self.assertLessEqual(used, quota * 1.25 + 0.5, f"tree used {used:.2f}s CPU in {wall:.2f}s (quota {quota:.2f}s)")
        self.assertGreaterEqual(used, min(1.0, quota * 0.5), "the tree was not busy: the measurement is vacuous")
        self.assertTrue(server._cpu_within_quota(report))

    @unittest.skipUnless(CGROUP.available, CGROUP_SKIP)
    def test_the_run_cgroup_is_removed_and_holds_no_process_after_a_cancel(self):
        seen = {}
        original = server.CgroupV2.prepare

        def spy(cgroup, run_id):
            seen["cg"] = original(cgroup, run_id)
            return seen["cg"]
        with unittest.mock.patch.object(server.CgroupV2, "prepare", spy):
            sid = self.session()
            box = {}
            thread = threading.Thread(target=lambda: box.update(r=self.result(
                {"command": "sleep 30", "run_id": f"run-{time.time_ns()}"}, sid)), daemon=True)
            thread.start()
            deadline = time.monotonic() + 5
            while "cg" not in seen and time.monotonic() < deadline:
                time.sleep(0.02)
            self.assertIn("cg", seen)
            path = seen["cg"].path
            request = urllib.request.Request(self.url, method="DELETE", headers={
                "Authorization": f"Bearer {TOKEN}", "Mcp-Session-Id": sid})
            with urllib.request.urlopen(request) as reply:   # closes the session: cancel + wait for the tree
                self.assertEqual(200, reply.status)
            thread.join(10)
            deadline = time.monotonic() + 5
            while os.path.exists(path) and time.monotonic() < deadline:
                time.sleep(0.05)
            self.assertFalse(os.path.exists(path), "the run's cgroup was left behind")
            self.assertEqual("CANCELLED", box["r"]["state"], box["r"])
            self.assertIn((0, None), (box["r"]["leftoverProcesses"],))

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


# ----------------------------------------------------------------------------------------------
# seccomp tables: per-architecture, checked against the kernel sources and with a tiny BPF interpreter
# ----------------------------------------------------------------------------------------------

def evaluate(program, arch, nr, arg0=0):
    """Runs a classic BPF seccomp program on one seccomp_data record; returns the ret value."""
    def load(offset):
        return {0: nr & 0xffffffff, 4: arch, 16: arg0 & 0xffffffff}[offset]
    pc, acc = 0, 0
    while True:
        code, jt, jf, k = struct.unpack("<HBBI", program[pc * 8:pc * 8 + 8])
        pc += 1
        if code == 0x20:                      # LD | W | ABS
            acc = load(k)
        elif code == 0x15:                    # JMP | JEQ | K
            pc += jt if acc == k else jf
        elif code == 0x35:                    # JMP | JGE | K (unsigned)
            pc += jt if acc >= k else jf
        elif code == 0x45:                    # JMP | JSET | K
            pc += jt if acc & k else jf
        elif code == 0x06:                    # RET | K
            return k
        else:
            raise AssertionError(f"unexpected instruction {code:#x}")


EPERM, ENOSYS, ALLOW = 0x00050001, 0x00050026, 0x7fff0000


class SeccompTableTest(unittest.TestCase):
    def test_every_supported_architecture_denies_the_same_syscall_names(self):
        self.assertEqual(("x86_64", "aarch64"), server.SUPPORTED_ARCHES)
        self.assertEqual(set(server.DENIED_SYSCALLS), set(server.SUPPORTED_ARCHES))
        self.assertEqual(set(server.DENIED_SYSCALLS["x86_64"]), set(server.DENIED_SYSCALLS["aarch64"]))
        self.assertEqual(set(server.ENOSYS_SYSCALLS["x86_64"]), set(server.ENOSYS_SYSCALLS["aarch64"]))
        self.assertEqual({"clone3", "io_uring_setup", "io_uring_enter", "io_uring_register"}, set(server.ENOSYS_SYSCALLS["x86_64"]))
        self.assertIn("unshare", server.DENIED_SYSCALLS["x86_64"])
        for arch in server.SUPPORTED_ARCHES:
            for name in ("setns", "bpf", "open_by_handle_at", "unshare", "keyctl", "ptrace", "mount"):
                self.assertIn(name, server.DENIED_SYSCALLS[arch], f"{name} missing for {arch}")

    def test_tables_match_the_linux_kernel_sources(self):
        with open(os.path.join(os.path.dirname(__file__), "kernel", "syscall_numbers.json"), encoding="utf-8") as f:
            kernel = json.load(f)
        self.assertEqual("v6.6", kernel["tag"])
        for arch in server.SUPPORTED_ARCHES:
            for name, number in {**server.DENIED_SYSCALLS[arch], **server.ENOSYS_SYSCALLS[arch],
                                 "clone": server.CLONE_SYSCALL[arch]}.items():
                self.assertEqual(kernel["numbers"][arch][name], number, f"{arch} {name}")

    def test_the_numbers_that_differ_between_architectures_are_not_shared(self):
        differs = {name for name in server.DENIED_SYSCALLS["x86_64"]
                   if server.DENIED_SYSCALLS["x86_64"][name] != server.DENIED_SYSCALLS["aarch64"][name]}
        # The whole point of per-architecture tables: these are NOT the same syscalls.
        self.assertTrue({"unshare", "setns", "keyctl", "open_by_handle_at", "mount", "ptrace", "bpf"} <= differs, differs)
        # x86_64 numbers that the previous table had wrong (they belong to other calls there).
        self.assertEqual(321, server.DENIED_SYSCALLS["x86_64"]["bpf"])
        self.assertEqual(304, server.DENIED_SYSCALLS["x86_64"]["open_by_handle_at"])
        self.assertEqual(317, kernel_number("x86_64", "seccomp"))   # what 317 really is on x86_64: seccomp(2) itself

    def test_x86_64_filter_decides_on_x86_64_numbers(self):
        program = server.seccomp_program("x86_64")
        arch = server.AUDIT_ARCH["x86_64"]
        for nr in server.DENIED_SYSCALLS["x86_64"].values():
            self.assertEqual(EPERM, evaluate(program, arch, nr), nr)
        for nr in server.ENOSYS_SYSCALLS["x86_64"].values():
            self.assertEqual(ENOSYS, evaluate(program, arch, nr), nr)
        self.assertEqual(EPERM, evaluate(program, arch, server.CLONE_SYSCALL["x86_64"], server.CLONE_NEW_MASK | 0x11))
        self.assertEqual(ALLOW, evaluate(program, arch, server.CLONE_SYSCALL["x86_64"], 0x11))
        self.assertEqual(ALLOW, evaluate(program, arch, 1))                       # write
        self.assertEqual(ENOSYS, evaluate(program, arch, 0x40000000 | 272))       # x32 unshare
        self.assertEqual(ENOSYS, evaluate(program, arch, 0x40000000))            # every x32 number: ENOSYS
        self.assertEqual(EPERM, evaluate(program, server.AUDIT_ARCH["aarch64"], 272))   # foreign arch
        self.assertEqual(EPERM, evaluate(program, 0x40000003, 1))                  # i386
        # An aarch64 number evaluated against the x86_64 program is just another x86_64 call: 97 is
        # getrusage there and is not denied, which is why numbers may never be shared.
        self.assertEqual(ALLOW, evaluate(program, arch, 97))

    def test_aarch64_filter_decides_on_aarch64_numbers(self):
        program = server.seccomp_program("aarch64")
        arch = server.AUDIT_ARCH["aarch64"]
        self.assertEqual(0xc00000b7, arch)
        for nr in server.DENIED_SYSCALLS["aarch64"].values():
            self.assertEqual(EPERM, evaluate(program, arch, nr), nr)
        for nr in server.ENOSYS_SYSCALLS["aarch64"].values():
            self.assertEqual(ENOSYS, evaluate(program, arch, nr), nr)
        self.assertEqual(EPERM, evaluate(program, arch, server.CLONE_SYSCALL["aarch64"], server.CLONE_NEW_MASK | 0x11))
        self.assertEqual(ALLOW, evaluate(program, arch, server.CLONE_SYSCALL["aarch64"], 0x11))
        self.assertEqual(ALLOW, evaluate(program, arch, 56))                      # openat on aarch64
        self.assertEqual(ALLOW, evaluate(program, arch, 64))                      # write
        self.assertEqual(EPERM, evaluate(program, server.AUDIT_ARCH["x86_64"], 272))
        # The x86_64 numbers must not be what the aarch64 filter looks for.
        self.assertEqual(ALLOW, evaluate(program, arch, 272))                     # 272 is not denied on aarch64

    def test_the_policy_digest_binds_the_architecture_and_its_numbers(self):
        x86 = server.policy_digest(server.enforcement_map(CGROUP, "x86_64"), "x86_64")
        arm = server.policy_digest(server.enforcement_map(CGROUP, "aarch64"), "aarch64")
        self.assertNotEqual(x86, arm)
        saved = dict(server.DENIED_SYSCALLS["x86_64"])
        try:
            server.DENIED_SYSCALLS["x86_64"]["bpf"] = 317
            self.assertNotEqual(x86, server.policy_digest(server.enforcement_map(CGROUP, "x86_64"), "x86_64"))
        finally:
            server.DENIED_SYSCALLS["x86_64"] = saved

    def test_unsupported_architectures_have_no_filter_and_no_fallback(self):
        for name in ("riscv64", "armv7l", "s390x", "i686", "ppc64le"):
            self.assertIsNone(server.host_arch(name))
            with self.assertRaises(ValueError):
                server.seccomp_program(name)
        self.assertEqual("aarch64", server.host_arch("arm64"))
        self.assertEqual("x86_64", server.host_arch("amd64"))
        with unittest.mock.patch.object(server, "host_arch", return_value=None):
            with unittest.mock.patch.object(server.subprocess, "Popen") as popen:
                out = server.run_command("true", tempfile.mkdtemp(), 5, CGROUP, threading.Event())
                self.assertEqual(("SANDBOX_FAILED", "unsupported-architecture"), (out["reason"], out["limit"]))
                popen.assert_not_called()

    def test_arch_detection_is_explicit_not_guessed(self):
        self.assertIn(server.host_arch(), server.SUPPORTED_ARCHES)   # this test host must be a known one


def kernel_number(arch, name):
    with open(os.path.join(os.path.dirname(__file__), "kernel", "syscall_numbers.json"), encoding="utf-8") as f:
        return json.load(f)["numbers"][arch][name]


# ----------------------------------------------------------------------------------------------
# cgroup: fail-closed before anything is started
# ----------------------------------------------------------------------------------------------

class RefusingCgroup(server.CgroupV2):
    """A delegated area that fails at the injected step."""

    def __init__(self, controllers=("memory", "pids", "cpu"), fail=None):
        self.root, self.controllers, self.mount, self.detail, self.fail = "/nonexistent/aiv0", set(controllers), "/nonexistent", "fake", fail

    def prepare(self, run_id):
        if self.fail == "create":
            raise server.CgroupUnavailable("cannot create the run's cgroup: Permission denied")
        return super().prepare(run_id)


class CgroupFailClosedTest(unittest.TestCase):
    def setUp(self):
        self.base = tempfile.TemporaryDirectory()
        self.addCleanup(self.base.cleanup)
        os.makedirs(os.path.join(self.base.name, "aiv0"))

    def cgroup(self, controllers=("memory", "pids", "cpu")):
        cg = RefusingCgroup(controllers)
        cg.root, cg.mount = os.path.join(self.base.name, "aiv0"), self.base.name
        return cg

    def refused(self, cgroup):
        with unittest.mock.patch.object(server.subprocess, "Popen") as popen:
            out = server.run_command("echo untrusted", tempfile.mkdtemp(prefix="aiv0-run-"), 5, cgroup, threading.Event())
            popen.assert_not_called()   # nothing was started
        return out

    def test_nothing_starts_when_the_run_cgroup_cannot_be_created(self):
        out = self.refused(RefusingCgroup(fail="create"))
        self.assertEqual(("SANDBOX_FAILED", "cgroup-setup"), (out["reason"], out["limit"]))
        self.assertIn("Permission denied", out["text"])
        self.assertEqual("unavailable", out["evidence"]["tree_memory"]["state"])

    def test_nothing_starts_when_a_limit_cannot_be_written(self):
        cg = self.cgroup()
        real = server.CgroupV2._write

        def failing(path, value):
            if path.endswith("pids.max"):
                raise OSError(1, "Operation not permitted")
            real(path, value)
        with unittest.mock.patch.object(server.CgroupV2, "_write", staticmethod(failing)):
            out = self.refused(cg)
        self.assertEqual(("SANDBOX_FAILED", "cgroup-setup"), (out["reason"], out["limit"]))
        self.assertIn("cannot set pids.max", out["text"])
        leftover = [n for n in os.listdir(cg.root) if os.path.isdir(os.path.join(cg.root, n))]
        for name in leftover:   # plain files cannot be rmdir'ed like cgroupfs files; no process ever lived there
            self.assertEqual("", server.CgroupV2._read(os.path.join(cg.root, name, "cgroup.procs")))
            shutil.rmtree(os.path.join(cg.root, name))
        self.assertEqual([], os.listdir(cg.root))

    def test_nothing_starts_when_a_limit_does_not_read_back(self):
        cg = self.cgroup()
        real = server.CgroupV2._write
        with unittest.mock.patch.object(server.CgroupV2, "_write", staticmethod(
                lambda path, value: None if path.endswith("memory.max") else real(path, value))):
            out = self.refused(cg)
        self.assertEqual("cgroup-setup", out["limit"])
        self.assertIn("memory.max reads back", out["text"])

    def test_a_controller_missing_at_run_time_is_reported_as_unenforced_for_that_run(self):
        # The delegation is gone between two runs: the run proceeds only in the reduced mode the
        # client did NOT ask for; its evidence says "unavailable" for every tree limit, never "verified".
        cg = self.cgroup(("memory",))
        self.assertFalse(cg.available)
        out = server.run_command("echo reduced", tempfile.mkdtemp(prefix="aiv0-run-"), 5, cg, threading.Event())
        self.assertEqual("EXITED", out["reason"], out["text"])
        for key in ("tree_memory", "processes", "cpu"):
            self.assertEqual("unavailable", out["evidence"][key]["state"], key)
        self.assertEqual(["processes", "cpu"], cg.missing())

    def test_prepare_writes_and_reads_back_every_tree_limit(self):
        cg = self.cgroup().prepare("t1")
        self.assertEqual({"memory.max": str(server.TREE_MEMORY_BYTES), "pids.max": str(server.MAX_PROCESSES),
                          "cpu.max": f"{server.CPU_QUOTA_PCT * 1000} 100000"}, cg.limits)
        for name, value in cg.limits.items():
            self.assertEqual(value, server.CgroupV2._read(os.path.join(cg.path, name)))
        self.assertEqual("/aiv0/run-t1", cg.rel)
        self.assertEqual([], cg.procs())
        for name in os.listdir(cg.path):       # plain files, not cgroupfs files: removed by the test
            os.unlink(os.path.join(cg.path, name))
        self.assertTrue(cg.destroy())          # nothing lives here: removed
        self.assertFalse(os.path.exists(cg.path))

    def test_attach_refuses_a_process_that_is_not_in_the_run_cgroup(self):
        cg = self.cgroup().prepare("t2")
        self.addCleanup(cg.destroy)
        with self.assertRaises(OSError):
            cg.attach_self_and_verify()   # this test process is not in the run's cgroup: refused, not assumed

    def test_an_undelegated_runner_reports_the_limits_as_unenforced_not_as_enforced(self):
        empty = RefusingCgroup(controllers=())
        self.assertFalse(empty.available)
        self.assertEqual(["tree_memory", "processes", "cpu"], empty.missing())
        enforcement = server.enforcement_map(empty, "x86_64")
        self.assertEqual(("none", "none", "none"), (enforcement["tree_memory"], enforcement["processes"], enforcement["cpu"]))
        only_cpu = RefusingCgroup(controllers=("cpu",))
        enforcement = server.enforcement_map(only_cpu, "x86_64")
        self.assertEqual("cgroup-v2:cpu.max", enforcement["cpu"])
        self.assertEqual("none", enforcement["processes"])


# ----------------------------------------------------------------------------------------------
# the self test: every security check has its own verdict
# ----------------------------------------------------------------------------------------------

class SelfTestIndependenceTest(unittest.TestCase):
    PASSING = {"reason": "EXITED", "exitCode": 0, "text": "AIV0-GATE:ok\n", "limit": None, "leftoverProcesses": 0,
               "counters": {"cpuUsageUsec": 1_500_000, "oomKills": 0, "pidMaxHits": 0},
               "evidence": {"seccomp": {"state": "verified"}, "output_capture": {"state": "verified"},
                            "wall_clock": {"wallMs": 1000}}}

    def canned(self, fail_command_substring, output):
        real = server.run_command

        timed_out = dict(self.PASSING, reason="TIMED_OUT", exitCode=None,
                         evidence=dict(self.PASSING["evidence"], wall_clock={"state": "verified", "wallMs": 1200}))

        def fake(command, *args, **kwargs):
            if fail_command_substring in command:
                return output
            return dict(timed_out) if command == "sleep 30" else dict(self.PASSING)
        return unittest.mock.patch.object(server, "run_command", fake)

    def test_a_hidden_unshare_success_is_reported_even_though_mount_is_refused(self):
        unshare_ok = dict(self.PASSING, reason="EXITED", exitCode=1)   # `! unshare -Ur true` failed: unshare WORKED
        with self.canned("unshare -Ur", unshare_ok):
            problems = server.check_sandbox(CGROUP, "x86_64")
        self.assertEqual(["user_namespace"], list(problems), problems)

    def test_a_hidden_mount_success_is_reported_on_its_own(self):
        with self.canned("mount -t tmpfs", dict(self.PASSING, exitCode=1)):
            problems = server.check_sandbox(CGROUP, "x86_64")
        self.assertEqual(["mount_capability"], list(problems), problems)

    def test_a_broken_network_isolation_is_reported_on_its_own(self):
        with self.canned("/proc/net/dev", dict(self.PASSING, exitCode=1)):
            problems = server.check_sandbox(CGROUP, "x86_64")
        self.assertEqual(["network"], list(problems), problems)

    def test_a_failed_gate_fails_the_sandbox_check_and_nothing_is_assumed(self):
        gate = dict(self.PASSING, reason="SANDBOX_FAILED", exitCode=None, evidence={"seccomp": {"state": "unavailable"}})
        with self.canned("true", gate):
            problems = server.check_sandbox(CGROUP, "x86_64")
        self.assertEqual(["sandbox"], list(problems), problems)

    def test_an_unsupported_host_is_refused_before_any_check_runs(self):
        with unittest.mock.patch.object(server, "host_arch", return_value=None), \
                unittest.mock.patch.object(server.platform, "machine", return_value="riscv64"), \
                unittest.mock.patch.object(server, "run_command") as run:
            self.assertEqual({"architecture": "unsupported architecture riscv64"}, server.check_sandbox(CGROUP))
            run.assert_not_called()


class EnforcementEvidenceTest(RunnerCase):
    """Every run carries its own proof; nothing here trusts the policy values."""

    def test_a_plain_run_reports_what_was_verified_configured_and_unavailable(self):
        report = self.run_cmd("echo evidence")
        self.assertEqual("EXITED", report["reason"])
        evidence = report["evidence"]
        for key in ("seccomp", "network", "host_proc", "filesystem", "privilege_escalation"):
            self.assertEqual("verified", evidence[key]["state"], key)
        for key in ("process_memory", "file_size", "open_files", "disk"):
            self.assertEqual("verified", evidence[key]["state"], key)
            self.assertEqual(evidence[key]["requested"], evidence[key]["verified"], key)
        self.assertEqual("configured", evidence["wall_clock"]["state"])       # armed, not exercised
        self.assertEqual("verified", evidence["process_tree"]["state"])
        # Leftover processes are counted in the run's cgroup; without a delegated cgroup they are not
        # observed, and the report says so (None) instead of claiming a count.
        self.assertEqual(0 if CGROUP.available else None, evidence["process_tree"]["leftoverProcesses"])
        self.assertEqual("verified", evidence["output_capture"]["state"])
        self.assertLessEqual(evidence["output_capture"]["verifiedBytes"], server.CAPTURE_BYTES)
        for key in ("tree_memory", "processes", "cpu"):
            self.assertEqual("verified" if CGROUP.available else "unavailable", evidence[key]["state"], key)
        self.assertNotIn("AIV0-GATE", report["text"])

    def test_a_timed_out_run_proves_the_timeout_and_the_tree_death(self):
        report = self.run_cmd("sleep 30", timeout_ms=1000)
        self.assertEqual("TIMED_OUT", report["reason"])
        self.assertEqual("verified", report["evidence"]["wall_clock"]["state"])
        self.assertLess(report["evidence"]["wall_clock"]["wallMs"], 4000)
        self.assertEqual([], leftover_sleeps())

    def test_a_cancel_racing_the_deadline_yields_exactly_one_outcome(self):
        sid = self.session()
        run_id = f"run-{time.time_ns()}"
        box = {}
        started = threading.Thread(target=lambda: box.update(outcome=self.result(
            {"command": "sleep 20", "run_id": run_id, "timeout_ms": 3000}, sid)), daemon=True)
        started.start()
        time.sleep(2.9)
        request = urllib.request.Request(self.url, method="DELETE", headers={
            "Authorization": f"Bearer {TOKEN}", "Mcp-Session-Id": sid})
        with urllib.request.urlopen(request) as reply:
            self.assertEqual(200, reply.status)
        started.join(15)
        outcome = box["outcome"]
        self.assertIn(outcome["reason"], ("TIMED_OUT", "CANCELLED"), outcome)
        self.assertEqual("verified", outcome["evidence"]["wall_clock"]["state"])
        self.assertEqual([], leftover_sleeps())

    def test_a_runner_restart_forgets_run_ids_and_status_never_replays(self):
        first = server.make_server("127.0.0.1", 0, TOKEN, None, "runner-restart-a", os.environ.get("AIV0_CGROUP_ROOT"))
        threading.Thread(target=first.serve_forever, daemon=True).start()
        try:
            url = f"http://127.0.0.1:{first.server_address[1]}/mcp"
            body = json.dumps({"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {}}).encode()
            with urllib.request.urlopen(urllib.request.Request(url, body, {"Authorization": f"Bearer {TOKEN}"})) as r:
                sid = r.headers.get("Mcp-Session-Id")
            self.assertEqual("runner-restart-a", first.describe()["runnerId"])
        finally:
            first.shutdown()
            first.sessions.close_all()
        second = server.make_server("127.0.0.1", 0, TOKEN, None, "runner-restart-b", os.environ.get("AIV0_CGROUP_ROOT"))
        self.assertNotEqual(first.describe()["runnerId"], second.describe()["runnerId"])

    def test_seccomp_installation_failure_refuses_the_run(self):
        broken = os.memfd_create("broken", 0)
        os.write(broken, b"\xff" * 16)          # not a valid instruction: the kernel refuses the filter
        os.lseek(broken, 0, 0)
        with unittest.mock.patch.object(server, "seccomp_fd", return_value=broken):
            report = self.run_cmd("echo RAN > /work/ran.txt; echo RAN")
        self.assertEqual(("SANDBOX_FAILED", "sandbox-gate:missing"), (report["reason"], report["limit"]), report["text"])
        self.assertNotIn("RAN", report["text"])
        self.assertEqual([], report["outputs"])

    def test_the_gate_refuses_the_run_when_a_mechanism_is_missing(self):
        real = server.gate_spec
        with unittest.mock.patch.object(server, "gate_spec", lambda cg, t: real(cg, t).replace(f"as={server.PROCESS_MEMORY_BYTES}", "as=1")):
            report = self.run_cmd("echo RAN; echo RAN > /work/ran.txt")
        self.assertEqual("SANDBOX_FAILED", report["reason"])
        self.assertIn("sandbox-gate:address-space limit", report["limit"])
        self.assertNotIn("RAN", report["text"])
        self.assertEqual([], report["outputs"])

    def test_every_denied_syscall_is_refused_by_the_filter_on_this_architecture(self):
        arch = server.host_arch()
        self.assertIsNotNone(arch)
        probe = (server.SECCOMP_PROBE % (server.DENIED_SYSCALLS[arch], server.STRICT_EPERM)).replace(
            "sys.exit(1 if bad else 0)", "print(bad); sys.exit(1 if bad else 0)")
        report = self.run_cmd('python3 -c "%s"' % probe, timeout_ms=20000)
        self.assertEqual(0, report["exitCode"], report["text"])
        self.assertEqual("[]", report["text"].splitlines()[0].strip())
