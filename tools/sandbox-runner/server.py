#!/usr/bin/env python3
"""AI-V0 sandbox runner: an MCP (Streamable HTTP) server exposing run_command.

Every command runs under bubblewrap: no network, empty environment, read-only
system, one private directory per MCP session. There is NO unsandboxed fallback.
Linux / WSL2 only (not Termux: Android does not allow the namespaces needed).
"""
import base64, collections, glob, hashlib, hmac, json, os, resource, secrets, shutil, signal, stat
import subprocess, sys, tempfile, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

VERSION = "2.0"
PROTOCOL = 1
MB = 1024 * 1024
TIMEOUT_S = min(int(os.environ.get("AIV0_RUNNER_TIMEOUT", "30")), 70)  # ceiling; a request may ask for less
# Address space per process. A JVM needs about 4096; the tree limit below still applies.
MEMORY_BYTES = int(os.environ.get("AIV0_RUNNER_MEMORY_MB", "512")) * MB
TOTAL_RSS_BYTES = 768 * MB       # whole process tree (sampled)
MAX_PROCESSES = 64               # whole process tree (sampled)
DISK_BYTES = 100 * MB            # the session's work directory (sampled)
FILE_BYTES = 50 * MB             # one file
TMP_BYTES = 64 * MB              # /tmp tmpfs
CAPTURE_BYTES = 8 * MB           # stdout + stderr
OUTPUT_CHARS = 64 * 1024
MAX_IN_FILES, MAX_IN_FILE, MAX_IN_TOTAL = 101, MB, 5 * MB   # 100 files + the inline program
MAX_OUT_FILES, MAX_OUT_FILE, MAX_OUT_TOTAL = 100, MB, 4 * MB
MAX_TREE_ENTRIES = 5000
MAX_REQUEST = 12 * MB
IDLE_S = 30 * 60
MAX_SESSIONS = 8
AUDIT_ROTATE_BYTES = 5 * MB
TOOL = {
    "name": "run_command",
    "description": "Run a shell command in an isolated Linux sandbox without network. Files persist per session.",
    "inputSchema": {"type": "object", "properties": {
        "command": {"type": "string"},
        "files": {"type": "object", "description": "relative path -> text content, written before the command"},
        "timeout_ms": {"type": "integer"},
        "run_id": {"type": "string", "description": "accepted once; a repeat is refused"}},
        "required": ["command"]},
}


def sandbox_argv(workdir, command):
    argv = ["bwrap", "--unshare-all", "--unshare-user", "--disable-userns", "--die-with-parent",
            "--new-session", "--clearenv",
            "--setenv", "PATH", "/usr/local/bin:/usr/bin:/bin", "--setenv", "HOME", "/work",
            "--setenv", "PYTHONDONTWRITEBYTECODE", "1",
            "--ro-bind", "/usr", "/usr", "--ro-bind-try", "/etc/alternatives", "/etc/alternatives",
            "--proc", "/proc", "--dev", "/dev", "--size", str(TMP_BYTES), "--tmpfs", "/tmp"]
    for name in ("bin", "sbin", "lib", "lib64"):
        path = "/" + name
        if os.path.islink(path):
            argv += ["--symlink", os.readlink(path), path]
        elif os.path.isdir(path):
            argv += ["--ro-bind", path, path]
    for path in sorted(glob.glob("/etc/java*")):  # the JDK keeps its security settings there
        argv += ["--ro-bind", path, path]
    return argv + ["--bind", workdir, "/work", "--remount-ro", "/dev", "--remount-ro", "/",
                   "--chdir", "/work", "/bin/sh", "-c", command]


def limits(cpu_s):
    def apply():
        resource.setrlimit(resource.RLIMIT_CPU, (cpu_s, cpu_s))
        resource.setrlimit(resource.RLIMIT_AS, (MEMORY_BYTES, MEMORY_BYTES))
        resource.setrlimit(resource.RLIMIT_FSIZE, (FILE_BYTES, FILE_BYTES))
        resource.setrlimit(resource.RLIMIT_NOFILE, (256, 256))
        resource.setrlimit(resource.RLIMIT_CORE, (0, 0))
    return apply


def write_files(workdir, files):
    """Writes files without following anything a previous command may have planted
    (symlinks, hard links, FIFOs): every component is opened with O_NOFOLLOW."""
    if len(files) > MAX_IN_FILES:
        raise ValueError("too many files")
    total = 0
    for name, content in files.items():
        parts = name.split("/")
        if not isinstance(content, str) or "\0" in name or any(p in ("", ".", "..") for p in parts):
            raise ValueError(f"unsafe file path: {name!r}")
        size = len(content.encode("utf-8"))
        total += size
        if size > MAX_IN_FILE or total > MAX_IN_TOTAL:
            raise ValueError("files exceed the size limit")
    for name, content in files.items():
        parts = name.split("/")
        fd = os.open(workdir, os.O_RDONLY | os.O_DIRECTORY)
        try:
            for part in parts[:-1]:
                try:
                    os.mkdir(part, dir_fd=fd)
                except FileExistsError:
                    pass
                child = os.open(part, os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW, dir_fd=fd)
                os.close(fd)
                fd = child
            try:
                os.unlink(parts[-1], dir_fd=fd)
            except FileNotFoundError:
                pass
            out = os.open(parts[-1], os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o644, dir_fd=fd)
            with os.fdopen(out, "w", encoding="utf-8", newline="") as f:
                f.write(content)
        finally:
            os.close(fd)


def read_regular(path, limit):
    """Bytes of a regular file (never through a link), or None."""
    try:
        fd = os.open(path, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
    except OSError:
        return None
    with os.fdopen(fd, "rb") as f:
        info = os.fstat(f.fileno())
        if not stat.S_ISREG(info.st_mode) or info.st_size > limit:
            return None
        return f.read(limit + 1)


def tree(workdir):
    """(relative path, lstat) of everything below workdir; links are not followed."""
    count = 0
    for root, dirs, names in os.walk(workdir, followlinks=False):
        dirs[:] = [d for d in dirs if d != "__pycache__"]
        for name in dirs + names:
            count += 1
            if count > MAX_TREE_ENTRIES:
                raise OverflowError("too many files")
            path = os.path.join(root, name)
            try:
                yield os.path.relpath(path, workdir).replace(os.sep, "/"), os.lstat(path)
            except OSError:
                pass


def fingerprints(workdir):
    found = {}
    for name, info in tree(workdir):
        if stat.S_ISREG(info.st_mode):
            digest = hashlib.sha256()
            try:
                fd = os.open(os.path.join(workdir, name), os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
                with os.fdopen(fd, "rb") as f:
                    for block in iter(lambda: f.read(MB), b""):
                        digest.update(block)
            except OSError:
                continue
            found[name] = digest.hexdigest()
    return found


def collect_outputs(workdir, before):
    """What the command created or changed, bounded; the app validates and quarantines it."""
    after = fingerprints(workdir)
    outputs, skipped, total = [], [], 0
    for name in sorted(after):
        if before.get(name) == after[name]:
            continue
        data = read_regular(os.path.join(workdir, name), MAX_OUT_FILE)
        try:
            name.encode("utf-8")
        except UnicodeEncodeError:
            continue
        if data is None or len(outputs) >= MAX_OUT_FILES or total + len(data) > MAX_OUT_TOTAL:
            skipped.append(name)
            continue
        total += len(data)
        outputs.append({"path": name, "size": len(data), "sha256": hashlib.sha256(data).hexdigest(),
                        "contentB64": base64.b64encode(data).decode()})
    return outputs, skipped, sorted(set(before) - set(after))


def descendants(root_pid):
    """(process count, resident bytes) of everything below root_pid."""
    children, rss = collections.defaultdict(list), {}
    page = os.sysconf("SC_PAGE_SIZE")
    for entry in os.listdir("/proc"):
        if not entry.isdigit():
            continue
        try:
            with open(f"/proc/{entry}/stat", "rb") as f:
                fields = f.read().rsplit(b")", 1)[1].split()
        except OSError:
            continue
        children[int(fields[1])].append(int(entry))
        rss[int(entry)] = int(fields[21]) * page
    count, total, queue = 0, 0, list(children.get(root_pid, []))
    while queue:
        pid = queue.pop()
        count += 1
        total += rss.get(pid, 0)
        queue += children.get(pid, [])
    return count, total


def disk_usage(workdir):
    return sum(info.st_blocks * 512 for _, info in tree(workdir))


def exceeded(proc, workdir, capture, check_disk):
    count, rss = descendants(proc.pid)
    if count > MAX_PROCESSES:
        return "processes"
    if rss > TOTAL_RSS_BYTES:
        return "memory"
    if os.fstat(capture.fileno()).st_size > CAPTURE_BYTES:
        return "output"
    if check_disk:
        try:
            if disk_usage(workdir) > DISK_BYTES:
                return "disk"
        except OverflowError:
            return "disk"
    return None


def run_command(workdir, command, timeout_s=None, cancelled=None, on_start=lambda proc: None):
    """Returns (text, reason, limit, exit code). reason: EXITED, TIMED_OUT, CANCELLED, RESOURCE_LIMIT."""
    timeout_s = TIMEOUT_S if timeout_s is None else min(timeout_s, TIMEOUT_S)
    cancelled = cancelled or threading.Event()
    started = time.monotonic()
    reason, limit = "EXITED", None
    with tempfile.TemporaryFile() as out:
        proc = subprocess.Popen(sandbox_argv(workdir, command), stdin=subprocess.DEVNULL, stdout=out,
                                stderr=subprocess.STDOUT, preexec_fn=limits(max(1, int(timeout_s + 0.999))),
                                start_new_session=True)
        on_start(proc)
        next_disk = 0.0
        while proc.poll() is None:
            now = time.monotonic()
            if cancelled.is_set():
                reason = "CANCELLED"
            elif now - started >= timeout_s:
                reason = "TIMED_OUT"
            else:
                check_disk = now >= next_disk
                next_disk = now + 0.25 if check_disk else next_disk
                limit = exceeded(proc, workdir, out, check_disk)
                if limit:
                    reason = "RESOURCE_LIMIT"
            if reason != "EXITED":
                try:
                    os.killpg(proc.pid, signal.SIGKILL)  # die-with-parent tears down the PID namespace
                except ProcessLookupError:
                    pass
                proc.wait()
                break
            time.sleep(0.02)
        if reason == "EXITED":
            if cancelled.is_set():
                reason = "CANCELLED"
            else:  # limits that were crossed between two samples, or enforced by the kernel
                limit = {128 + signal.SIGXCPU: "cpu", 128 + signal.SIGXFSZ: "file-size"}.get(proc.returncode)
                limit = limit or exceeded(proc, workdir, out, True)
                if limit:
                    reason = "RESOURCE_LIMIT"
        out.seek(0)
        data = out.read(OUTPUT_CHARS + 1)
    text = data[:OUTPUT_CHARS].decode("utf-8", "replace")
    if len(data) > OUTPUT_CHARS:
        text += "\n[output truncated]"
    status = {"EXITED": f"exit code {proc.returncode}", "TIMED_OUT": f"timed out after {timeout_s:g}s",
              "CANCELLED": "cancelled", "RESOURCE_LIMIT": f"resource limit: {limit}"}[reason]
    text = f"{text.rstrip()}\n[{status}, {time.monotonic() - started:.2f}s]".lstrip()
    return text, reason, limit, proc.returncode if reason == "EXITED" else None


class Sessions:
    def __init__(self):
        self.lock = threading.Lock()
        self.items = {}
        self.seen_runs = collections.OrderedDict()

    def claim_run(self, run_id):
        with self.lock:
            if run_id in self.seen_runs:
                return False
            self.seen_runs[run_id] = True
            while len(self.seen_runs) > 2000:
                self.seen_runs.popitem(last=False)
            return True

    def _drop(self, sid):
        item = self.items.pop(sid, None)
        if item:
            item["cancel"].set()  # closing a session cancels its command
            if item["busy"].acquire(blocking=False):
                shutil.rmtree(item["dir"], ignore_errors=True)
                item["busy"].release()
            # otherwise the running request removes the directory when it ends
        return item is not None

    def create(self):
        with self.lock:
            now = time.monotonic()
            for sid in [s for s, i in self.items.items() if now - i["used"] > IDLE_S and not i["busy"].locked()]:
                self._drop(sid)
            if len(self.items) >= MAX_SESSIONS:
                idle = [s for s, i in self.items.items() if not i["busy"].locked()]
                if not idle:
                    return None
                self._drop(min(idle, key=lambda s: self.items[s]["used"]))
            sid = secrets.token_hex(16)
            self.items[sid] = {"dir": tempfile.mkdtemp(prefix="aiv0-"), "used": now,
                               "busy": threading.Lock(), "cancel": threading.Event()}
            return sid

    def get(self, sid):
        with self.lock:
            item = self.items.get(sid)
            if item:
                item["used"] = time.monotonic()
            return item

    def close(self, sid):
        with self.lock:
            return self._drop(sid)

    def close_all(self):
        with self.lock:
            for sid in list(self.items):
                self._drop(sid)


def check_sandbox():
    if shutil.which("bwrap") is None:
        return "bubblewrap is not installed (sudo apt install bubblewrap)"
    with tempfile.TemporaryDirectory() as d:
        probe = subprocess.run(sandbox_argv(d, "true"), capture_output=True, text=True,
                               preexec_fn=limits(10), timeout=30)
    return None if probe.returncode == 0 else f"bubblewrap cannot create a sandbox here: {probe.stderr.strip()}"


def detect_toolchains():
    """Only what really starts inside the sandbox, under the same limits."""
    found = {}
    with tempfile.TemporaryDirectory() as d:
        for name, probe in (("python", "python3 --version"), ("java", "java -version"),
                            ("kotlinc", "kotlinc -version")):
            try:
                text, reason, _, code = run_command(d, probe + " 2>&1", timeout_s=20)
            except OSError:
                continue
            if reason == "EXITED" and code == 0:
                words = text.splitlines()[0].replace('"', "").split()
                found[name] = next((w for w in words if w[:1].isdigit()), "unknown")
    return found


def policy_digest():
    policy = {"argv": sandbox_argv("$WORK", "$CMD"), "timeout": TIMEOUT_S, "memory": MEMORY_BYTES,
              "rss": TOTAL_RSS_BYTES, "processes": MAX_PROCESSES, "disk": DISK_BYTES, "file": FILE_BYTES,
              "capture": CAPTURE_BYTES}
    return hashlib.sha256(json.dumps(policy, sort_keys=True).encode()).hexdigest()


def load_runner_id(path):
    try:
        with open(path, encoding="ascii") as f:
            value = f.read().strip()
        if value:
            return value
    except FileNotFoundError:
        pass
    value = secrets.token_hex(16)
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w") as f:
        f.write(value)
    return value


def make_server(host, port, token, audit_path=None, runner_id=None):
    sessions = Sessions()
    audit_lock = threading.Lock()
    runner_id = runner_id or secrets.token_hex(16)
    toolchains = detect_toolchains()
    backend_version = subprocess.run(["bwrap", "--version"], capture_output=True, text=True).stdout.split()[-1]

    def describe():
        return {"runnerId": runner_id, "version": VERSION, "protocol": PROTOCOL,
                "backend": {"name": "bubblewrap", "version": backend_version},
                "policyDigest": policy_digest(), "network": "none", "filesystem": "private-per-session",
                "selfTest": check_sandbox() is None, "maxTimeoutMs": TIMEOUT_S * 1000,
                "memoryBytes": TOTAL_RSS_BYTES, "maxProcesses": MAX_PROCESSES, "maxDiskBytes": DISK_BYTES,
                "toolchains": toolchains}

    def audit(record):
        """Ids, hashes and outcomes only: never commands, file names or output."""
        if not audit_path:
            return
        with audit_lock:
            try:
                if os.path.getsize(audit_path) > AUDIT_ROTATE_BYTES:
                    os.replace(audit_path, audit_path + ".1")
            except OSError:
                pass
            with open(audit_path, "a", encoding="utf-8") as log:
                log.write(json.dumps(record) + "\n")

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def reply(self, code, payload=None, sid=None):
            body = b"" if payload is None else json.dumps(payload).encode()
            try:
                self.send_response(code)
                if body:
                    self.send_header("Content-Type", "application/json")
                if sid:
                    self.send_header("Mcp-Session-Id", sid)
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)
            except (BrokenPipeError, ConnectionResetError):
                pass  # the client is gone; the run is over and is never repeated

        def allowed(self):
            if self.headers.get("Origin"):  # browsers only: blocks DNS rebinding
                self.reply(403)
                return False
            given = self.headers.get("Authorization", "").encode("utf-8", "surrogateescape")
            if not hmac.compare_digest(given, f"Bearer {token}".encode()):
                self.reply(401)
                return False
            return True

        def do_GET(self):
            self.reply(405)

        def do_DELETE(self):
            if self.allowed():
                self.reply(200 if sessions.close(self.headers.get("Mcp-Session-Id", "")) else 404)

        def do_POST(self):
            if not self.allowed():
                return
            try:
                length = int(self.headers.get("Content-Length", "0"))
                if not 0 < length <= MAX_REQUEST:
                    return self.reply(413)
                msg = json.loads(self.rfile.read(length))
                method, rid = msg["method"], msg.get("id")
            except (ValueError, KeyError, TypeError, AttributeError):
                return self.reply(400)

            def ok(result, sid=None):
                self.reply(200, {"jsonrpc": "2.0", "id": rid, "result": result}, sid)

            def fail(code, message):
                self.reply(200, {"jsonrpc": "2.0", "id": rid, "error": {"code": code, "message": message}})

            if method == "initialize":
                sid = sessions.create()
                if sid is None:
                    return self.reply(503)
                return ok({"protocolVersion": "2025-03-26", "capabilities": {"tools": {}},
                           "serverInfo": {"name": "ai-v0-sandbox-runner", "version": VERSION}}, sid)
            sid = self.headers.get("Mcp-Session-Id", "")
            session = sessions.get(sid)
            if session is None:
                return self.reply(404)
            if rid is None:  # a notification is never executed
                return self.reply(202)
            if method == "tools/list":
                return ok({"tools": [TOOL]})
            if method == "aiv0/runner.describe":
                return ok(describe())
            if method != "tools/call":
                return fail(-32601, "method not found")
            params = msg.get("params") or {}
            arguments = params.get("arguments") or {}
            command, files = arguments.get("command"), arguments.get("files") or {}
            timeout_ms, run_id = arguments.get("timeout_ms"), arguments.get("run_id")
            if params.get("name") != "run_command" or not isinstance(command, str) or not command.strip() \
                    or "\0" in command or not isinstance(files, dict) \
                    or not (timeout_ms is None or type(timeout_ms) is int and timeout_ms > 0) \
                    or not (run_id is None or isinstance(run_id, str) and 0 < len(run_id) <= 100):
                return fail(-32602, "expected run_command with a non-empty command")
            if run_id is not None and not sessions.claim_run(run_id):
                return fail(-32000, "duplicate run_id: a run is executed once")
            started = time.monotonic()
            with session["busy"]:
                try:
                    if session["cancel"].is_set():
                        return self.reply(404)
                    write_files(session["dir"], files)
                    before = fingerprints(session["dir"])
                    text, reason, limit, exit_code = run_command(
                        session["dir"], command, None if timeout_ms is None else timeout_ms / 1000,
                        session["cancel"])
                    outputs, skipped, deleted = [], [], []
                    if reason == "EXITED":  # partial files of a killed command are not returned
                        outputs, skipped, deleted = collect_outputs(session["dir"], before)
                except (OSError, ValueError, OverflowError) as e:
                    audit({"time": time.time(), "runId": run_id, "reason": "SANDBOX_FAILED"})
                    return ok({"content": [{"type": "text", "text": f"sandbox failed: {e}"}], "isError": True})
                finally:
                    if session["cancel"].is_set():
                        shutil.rmtree(session["dir"], ignore_errors=True)
            audit({"time": time.time(), "runId": run_id,
                   "session": hashlib.sha256(sid.encode()).hexdigest()[:12],
                   "commandSha256": hashlib.sha256(command.encode("utf-8", "replace")).hexdigest(),
                   "files": len(files), "outputs": len(outputs), "reason": reason, "limit": limit,
                   "exit": exit_code, "durationMs": int((time.monotonic() - started) * 1000)})
            ok({"content": [{"type": "text", "text": text}], "isError": False, "structuredContent": {
                "runId": run_id, "reason": reason, "limit": limit, "exitCode": exit_code,
                "outputs": outputs, "skippedOutputs": skipped, "deleted": deleted}})

    server = ThreadingHTTPServer((host, port), Handler)
    server.sessions = sessions
    return server


def main():
    token = os.environ.get("AIV0_RUNNER_TOKEN", "")
    if len(token) < 24:
        sys.exit("Set AIV0_RUNNER_TOKEN to a random value of at least 24 characters.")
    problem = check_sandbox()
    if problem:
        sys.exit(f"Refusing to start: {problem}")
    port = int(os.environ.get("AIV0_RUNNER_PORT", "8765"))
    runner_id = load_runner_id(os.environ.get("AIV0_RUNNER_ID_FILE", os.path.expanduser("~/.aiv0-runner-id")))
    server = make_server("127.0.0.1", port, token, os.environ.get("AIV0_RUNNER_AUDIT", "runner-audit.jsonl"),
                         runner_id)
    print(f"Sandbox runner on http://127.0.0.1:{port}/mcp", flush=True)
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(0))
    try:
        server.serve_forever()
    finally:
        server.sessions.close_all()


if __name__ == "__main__":
    main()
