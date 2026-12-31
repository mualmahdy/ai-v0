#!/usr/bin/env python3
"""AI-V0 sandbox runner: an MCP (Streamable HTTP) server exposing run_command.

Every command runs under bubblewrap: no network, empty environment, read-only
system, one private directory per MCP session. There is NO unsandboxed fallback.
Linux / WSL2 only (not Termux: Android does not allow the namespaces needed).
"""
import hmac, json, os, resource, secrets, shutil, signal, subprocess, sys, tempfile, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

TIMEOUT_S = int(os.environ.get("AIV0_RUNNER_TIMEOUT", "30"))
MEMORY_BYTES = 512 * 1024 * 1024
FILE_BYTES = 50 * 1024 * 1024
OUTPUT_CHARS = 64 * 1024
IDLE_S = 30 * 60
MAX_SESSIONS = 8
TOOL = {
    "name": "run_command",
    "description": "Run a shell command in an isolated Linux sandbox without network. Files persist per session.",
    "inputSchema": {"type": "object", "properties": {"command": {"type": "string"},
                    "files": {"type": "object", "description": "relative path -> text content, written before the command"}},
                    "required": ["command"]},
}


def sandbox_argv(workdir, command):
    argv = ["bwrap", "--unshare-all", "--die-with-parent", "--new-session", "--clearenv",
            "--setenv", "PATH", "/usr/local/bin:/usr/bin:/bin", "--setenv", "HOME", "/work",
            "--ro-bind", "/usr", "/usr", "--ro-bind-try", "/etc/alternatives", "/etc/alternatives",
            "--proc", "/proc", "--dev", "/dev", "--tmpfs", "/tmp"]
    for name in ("bin", "sbin", "lib", "lib64"):
        path = "/" + name
        if os.path.islink(path):
            argv += ["--symlink", os.readlink(path), path]
        elif os.path.isdir(path):
            argv += ["--ro-bind", path, path]
    return argv + ["--bind", workdir, "/work", "--chdir", "/work", "/bin/sh", "-c", command]


def limits():
    resource.setrlimit(resource.RLIMIT_CPU, (TIMEOUT_S, TIMEOUT_S))
    resource.setrlimit(resource.RLIMIT_AS, (MEMORY_BYTES, MEMORY_BYTES))
    resource.setrlimit(resource.RLIMIT_FSIZE, (FILE_BYTES, FILE_BYTES))
    resource.setrlimit(resource.RLIMIT_CORE, (0, 0))


def write_files(workdir, files):
    """Writes files without following anything a previous command may have planted
    (symlinks, hard links, FIFOs): every component is opened with O_NOFOLLOW."""
    for name, content in files.items():
        parts = name.split("/")
        if not isinstance(content, str) or "\0" in name or any(p in ("", ".", "..") for p in parts):
            raise ValueError(f"unsafe file path: {name!r}")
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


def run_command(workdir, command, on_start=lambda proc: None):
    started = time.monotonic()
    with tempfile.TemporaryFile() as out:
        proc = subprocess.Popen(sandbox_argv(workdir, command), stdin=subprocess.DEVNULL, stdout=out,
                                stderr=subprocess.STDOUT, preexec_fn=limits, start_new_session=True)
        on_start(proc)
        timed_out = False
        try:
            proc.wait(timeout=TIMEOUT_S)
        except subprocess.TimeoutExpired:
            timed_out = True
            os.killpg(proc.pid, signal.SIGKILL)  # die-with-parent tears down the PID namespace
            proc.wait()
        out.seek(0)
        data = out.read(OUTPUT_CHARS + 1)
    text = data[:OUTPUT_CHARS].decode("utf-8", "replace")
    if len(data) > OUTPUT_CHARS:
        text += "\n[output truncated]"
    status = f"timed out after {TIMEOUT_S}s" if timed_out else f"exit code {proc.returncode}"
    return f"{text.rstrip()}\n[{status}, {time.monotonic() - started:.2f}s]".lstrip(), timed_out, proc.returncode


class Sessions:
    def __init__(self):
        self.lock = threading.Lock()
        self.items = {}

    def _drop(self, sid):
        item = self.items.pop(sid, None)
        if item:
            proc = item.get("proc")
            if proc and proc.poll() is None:  # closing a session cancels its command
                try:
                    os.killpg(proc.pid, signal.SIGKILL)
                except ProcessLookupError:
                    pass
            shutil.rmtree(item["dir"], ignore_errors=True)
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
            self.items[sid] = {"dir": tempfile.mkdtemp(prefix="aiv0-"), "used": now, "busy": threading.Lock()}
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


def make_server(host, port, token, audit_path=None):
    sessions = Sessions()

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def reply(self, code, payload=None, sid=None):
            body = b"" if payload is None else json.dumps(payload).encode()
            self.send_response(code)
            if body:
                self.send_header("Content-Type", "application/json")
            if sid:
                self.send_header("Mcp-Session-Id", sid)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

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
                if not 0 < length <= 8_000_000:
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
                           "serverInfo": {"name": "ai-v0-sandbox-runner", "version": "1.0"}}, sid)
            sid = self.headers.get("Mcp-Session-Id", "")
            session = sessions.get(sid)
            if session is None:
                return self.reply(404)
            if rid is None:
                return self.reply(202)
            if method == "tools/list":
                return ok({"tools": [TOOL]})
            if method != "tools/call":
                return fail(-32601, "method not found")
            params = msg.get("params") or {}
            arguments = params.get("arguments") or {}
            command, files = arguments.get("command"), arguments.get("files") or {}
            if params.get("name") != "run_command" or not isinstance(command, str) or not command.strip() or "\0" in command or not isinstance(files, dict):
                return fail(-32602, "expected run_command with a non-empty command")
            with session["busy"]:
                try:
                    write_files(session["dir"], files)
                    text, timed_out, exit_code = run_command(
                        session["dir"], command, lambda proc: session.__setitem__("proc", proc))
                except (OSError, ValueError) as e:
                    return ok({"content": [{"type": "text", "text": f"sandbox failed: {e}"}], "isError": True})
            if audit_path:
                with open(audit_path, "a", encoding="utf-8") as log:
                    log.write(json.dumps({"time": time.time(), "session": sid[:8], "command": command,
                                          "exit": exit_code, "timedOut": timed_out}) + "\n")
            ok({"content": [{"type": "text", "text": text}], "isError": False})

    server = ThreadingHTTPServer((host, port), Handler)
    server.sessions = sessions
    return server


def check_sandbox():
    if shutil.which("bwrap") is None:
        return "bubblewrap is not installed (sudo apt install bubblewrap)"
    with tempfile.TemporaryDirectory() as d:
        probe = subprocess.run(sandbox_argv(d, "true"), capture_output=True, text=True, preexec_fn=limits)
    return None if probe.returncode == 0 else f"bubblewrap cannot create a sandbox here: {probe.stderr.strip()}"


def main():
    token = os.environ.get("AIV0_RUNNER_TOKEN", "")
    if len(token) < 24:
        sys.exit("Set AIV0_RUNNER_TOKEN to a random value of at least 24 characters.")
    problem = check_sandbox()
    if problem:
        sys.exit(f"Refusing to start: {problem}")
    port = int(os.environ.get("AIV0_RUNNER_PORT", "8765"))
    server = make_server("127.0.0.1", port, token, os.environ.get("AIV0_RUNNER_AUDIT", "runner-audit.jsonl"))
    print(f"Sandbox runner on http://127.0.0.1:{port}/mcp", flush=True)
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(0))
    try:
        server.serve_forever()
    finally:
        server.sessions.close_all()


if __name__ == "__main__":
    main()
