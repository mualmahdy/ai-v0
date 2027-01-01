#!/usr/bin/env python3
"""AI-V0 sandbox runner: an MCP (Streamable HTTP) server exposing run_command.

Every run gets a private bubblewrap sandbox: no network, empty environment,
read-only system, a size-bounded tmpfs as its only writable workspace, a
private /proc, no capabilities, no_new_privs and a seccomp filter that forbids
creating namespaces, mounting and the keyring/ptrace/bpf syscalls. Files are
per RUN, never per session: nothing a previous run left behind is visible.
Limits are enforced by the kernel (namespaces, rlimits, tmpfs size, cgroup v2)
and a run whose required limit cannot be enforced is REFUSED, never relaxed.
Linux / WSL2 only (not Termux: Android does not allow the namespaces needed).
"""
import base64, collections, glob, hashlib, hmac, io, json, os, platform, resource, secrets, shutil, signal, stat
import struct, subprocess, sys, tarfile, tempfile, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

VERSION = "3.0"
PROTOCOL = 2
MB = 1024 * 1024
TIMEOUT_S = min(int(os.environ.get("AIV0_RUNNER_TIMEOUT", "30")), 70)  # ceiling; a request may ask for less
# Per-process address space (rlimit). A JVM needs about 4096.
PROCESS_MEMORY_BYTES = int(os.environ.get("AIV0_RUNNER_MEMORY_MB", "512")) * MB
TREE_MEMORY_BYTES = 1024 * MB   # whole process tree (cgroup v2 memory.max)
MAX_PROCESSES = 64               # whole process tree (cgroup v2 pids.max)
CPU_QUOTA_PCT = 200              # whole process tree (cgroup v2 cpu.max): 200% = two cores
DISK_BYTES = 64 * MB             # the run's writable workspace: a tmpfs of exactly this size
FILE_BYTES = 16 * MB             # one file (rlimit FSIZE)
TMP_BYTES = 32 * MB              # /tmp tmpfs
NOFILE = 256                     # open file descriptors per process (rlimit)
CAPTURE_BYTES = 4 * MB           # stdout + stderr kept; the rest is drained, never stored
OUTPUT_CHARS = 64 * 1024
MAX_IN_FILES, MAX_IN_FILE, MAX_IN_TOTAL = 101, MB, 5 * MB   # 100 files + the inline program
MAX_OUT_FILES, MAX_OUT_FILE, MAX_OUT_TOTAL = 100, MB, 4 * MB
MAX_TAR_BYTES = MAX_IN_TOTAL + MAX_OUT_TOTAL + 2 * MB        # every regular file of the workspace, as tar
MAX_REQUEST = 12 * MB
IDLE_S = 30 * 60
MAX_SESSIONS = 8
CANCEL_WAIT_S = 5.0              # how long a session close waits for the process trees to die
AUDIT_ROTATE_BYTES = 5 * MB
KEPT_RUNS = 500
FD_SECCOMP, FD_RESULTS = 3, 8    # fixed fd numbers inside the sandbox (sh redirects only 0-9)
TOOL = {
    "name": "run_command",
    "description": "Run a shell command once in a private Linux sandbox without network. "
                   "Only the files sent in this call exist there; files it creates are returned, never kept.",
    "inputSchema": {"type": "object", "properties": {
        "command": {"type": "string"},
        "files": {"type": "object", "description": "relative path -> text content, read-only at /work"},
        "timeout_ms": {"type": "integer"},
        "run_id": {"type": "string", "description": "required; a run_id is executed at most once"},
        "required_enforcement": {"type": "array", "items": {"type": "string"},
                                 "description": "limits the caller insists on; refused when any is 'none'"}},
        "required": ["command", "run_id"]},
}
# Every limit a bound sandbox run relies on. The app sends this list; the runner refuses the run
# when any of them is "none" here.
ENFORCEMENT_KEYS = ("network", "filesystem", "host_proc", "privilege_escalation", "wall_clock", "process_tree",
                    "file_size", "open_files", "process_memory", "tree_memory", "processes", "cpu", "disk",
                    "output_capture")
# Syscalls a sandboxed command may never use. These numbers are the same on x86_64 and aarch64.
SYS_common = {"unshare": 272, "setns": 308, "keyctl": 250, "add_key": 248, "request_key": 249,
              "open_by_handle_at": 265, "clone": 56, "clone3": 435, "open_tree": 428, "move_mount": 429,
              "fsopen": 430, "fsconfig": 431, "fsmount": 432, "fspick": 433, "mount_setattr": 442,
              "io_uring_setup": 425, "io_uring_enter": 426, "io_uring_register": 427}
SYS_by_arch = {
    "x86_64": {"mount": 165, "umount2": 166, "pivot_root": 155, "ptrace": 101, "perf_event_open": 298,
               "bpf": 317, "userfaultfd": 323, "kexec_load": 246},
    "aarch64": {"mount": 40, "umount2": 39, "pivot_root": 41, "ptrace": 117, "perf_event_open": 241,
                "bpf": 280, "userfaultfd": 282},
}
AUDIT_ARCH = {"x86_64": 0xc000003e, "aarch64": 0xc00000b7}
# clone() flags that create a namespace (CLONE_NEWNS|CGROUP|UTS|IPC|USER|PID|NET).
CLONE_NEW_MASK = 0x7e020000


# ----------------------------------------------------------------------------------------------
# seccomp: a classic BPF denylist, loaded by bubblewrap right before execve().
# ----------------------------------------------------------------------------------------------

def seccomp_denied(arch):
    """Syscall numbers refused with EPERM on this architecture."""
    return sorted((set(SYS_common.values()) | set(SYS_by_arch.get(arch, {}).values())) -
                  {SYS_common[n] for n in ("clone", "clone3", "io_uring_setup", "io_uring_enter",
                                           "io_uring_register")})


def seccomp_program(arch):
    """Raw struct sock_filter array, or None when the architecture is not supported."""
    if arch not in AUDIT_ARCH:
        return None
    LD, JEQ, JSET, RET_K = 0x20, 0x15, 0x45, 0x06
    ERRNO = lambda e: 0x00050000 | e   # noqa: E731
    ALLOW, EPERM, ENOSYS = 0x7fff0000, 1, 38

    def f(code, jt, jf, k):
        return struct.pack("<HBBI", code, jt, jf, k)

    prog = [f(LD, 0, 0, 4),                    # seccomp_data.arch
            f(JEQ, 1, 0, AUDIT_ARCH[arch]),     # native arch: continue; anything else: EPERM
            f(RET_K, 0, 0, ERRNO(EPERM)),
            f(LD, 0, 0, 0)]                     # seccomp_data.nr
    for nr in seccomp_denied(arch):
        prog += [f(JEQ, 0, 1, nr), f(RET_K, 0, 0, ERRNO(EPERM))]
    for nr in (SYS_common["clone3"], SYS_common["io_uring_setup"], SYS_common["io_uring_enter"],
               SYS_common["io_uring_register"]):
        prog += [f(JEQ, 0, 1, nr), f(RET_K, 0, 0, ERRNO(ENOSYS))]   # ENOSYS: libc falls back to clone()
    prog += [f(JEQ, 0, 1, SYS_common["clone"]), f(LD, 0, 0, 16),    # clone(): args[0] = flags
             f(JSET, 0, 1, CLONE_NEW_MASK), f(RET_K, 0, 0, ERRNO(EPERM))]
    prog.append(f(RET_K, 0, 0, ALLOW))
    return b"".join(prog)


def seccomp_policy(arch):
    return {"arch": arch, "deny": [n for n, v in sorted(SYS_common.items()) if v in seccomp_denied(arch)] +
                                  sorted(SYS_by_arch.get(arch, {})),
            "enosys": ["clone3", "io_uring_setup", "io_uring_enter", "io_uring_register"],
            "cloneNsMask": hex(CLONE_NEW_MASK)}


# ----------------------------------------------------------------------------------------------
# cgroup v2: the only mechanism here that bounds the WHOLE process tree.
# ----------------------------------------------------------------------------------------------

class CgroupV2:
    """A delegated cgroup v2 area, or unavailable. Never pretends: root is None when no writable
    delegated cgroup with the memory and pids controllers could be found."""

    def __init__(self, override=None):
        self.root, self.controllers, self.detail = None, set(), "not probed"
        self._probe(override)

    @staticmethod
    def _read(path):
        try:
            with open(path, encoding="utf-8") as f:
                return f.read().strip()
        except OSError:
            return ""

    @staticmethod
    def _write(path, value):
        with open(path, "w", encoding="utf-8") as f:
            f.write(value)

    @staticmethod
    def _mkdir_writable(base):
        try:
            os.mkdir(os.path.join(base, "aiv0-probe"))
        except OSError:
            return False
        os.rmdir(os.path.join(base, "aiv0-probe"))
        return True

    def _probe(self, override):
        with open("/proc/mounts", encoding="utf-8") as f:
            mount = next((line.split()[1] for line in f if line.split()[2:3] == ["cgroup2"]), None)
        if not mount:
            self.detail = "cgroup v2 is not mounted"
            return
        candidates = [override.rstrip("/")] if override else []
        with open("/proc/self/cgroup", encoding="utf-8") as f:
            own = next((line[3:].strip() for line in f if line.startswith("0::")), None)
        if own is not None:
            parts = [p for p in own.split("/") if p]
            candidates += [mount + "/" + "/".join(parts[:depth]) for depth in range(len(parts), -1, -1)]
        for base in dict.fromkeys(candidates):
            if not self._mkdir_writable(base):
                continue
            # A delegated root of our own with no member processes, so controllers can be enabled for its children.
            root = os.path.join(base, "aiv0")
            try:
                os.makedirs(root, exist_ok=True)
            except OSError:
                continue
            self.root = root
            self._enable_controllers(base, root)
            if {"memory", "pids"} <= self.controllers:
                self.detail = f"delegated at {root}"
                return
        self.root, self.controllers = None, set()
        self.detail = f"no writable delegated cgroup with memory+pids controllers under {mount}"

    def _enable_controllers(self, base, root):
        wanted = {"memory", "pids", "cpu"}
        have = set(self._read(os.path.join(root, "cgroup.controllers")).split())
        if wanted - have and base != root:
            # Controllers are still disabled at `base`: move ourselves below it first, then enable them there
            # (a cgroup with member processes may not enable domain controllers for its children).
            try:
                holder = os.path.join(root, "runner")
                os.makedirs(holder, exist_ok=True)
                self._write(os.path.join(holder, "cgroup.procs"), "self")
                self._write(os.path.join(base, "cgroup.subtree_control"), "".join("+" + c for c in sorted(wanted)))
                have |= set(self._read(os.path.join(root, "cgroup.controllers")).split())
            except OSError:
                pass
        self.controllers = have & wanted

    @property
    def available(self):
        return self.root is not None and {"memory", "pids"} <= self.controllers

    def create(self, run_id):
        """A fresh child cgroup with this run's limits, or None."""
        path = os.path.join(self.root, "run-" + run_id)
        try:
            os.mkdir(path)
            if "memory" in self.controllers:
                self._write(os.path.join(path, "memory.max"), str(TREE_MEMORY_BYTES))
                self._write(os.path.join(path, "memory.swap.max"), "0")
            if "pids" in self.controllers:
                self._write(os.path.join(path, "pids.max"), str(MAX_PROCESSES))
            if "cpu" in self.controllers:
                self._write(os.path.join(path, "cpu.max"), f"{CPU_QUOTA_PCT * 1000} 100000")
            return path
        except OSError:
            self.destroy(path)
            return None

    @classmethod
    def attach_self(cls, path):
        """In the child, before exec: the sandbox and everything it spawns starts in the run's cgroup."""
        cls._write(os.path.join(path, "cgroup.procs"), "self")

    @staticmethod
    def _counter(path, key):
        try:
            return int(dict(line.split() for line in CgroupV2._read(path).splitlines())[key])
        except (KeyError, ValueError):
            return 0

    @classmethod
    def limits_hit(cls, path):
        """Kernel counters of limits crossed inside the run's cgroup."""
        hits = []
        if cls._counter(os.path.join(path, "memory.events"), "oom_kill"):
            hits.append("memory")
        if cls._counter(os.path.join(path, "pids.events"), "max"):
            hits.append("processes")
        return hits

    @classmethod
    def destroy(cls, path):
        """Kills whatever is left in the run's cgroup, then removes it. True once it is gone."""
        if not path:
            return True
        procs = os.path.join(path, "cgroup.procs")
        for pid in cls._read(procs).split():
            try:
                os.kill(int(pid), signal.SIGKILL)
            except (OSError, ValueError):
                pass
        deadline = time.monotonic() + 2.0
        while time.monotonic() < deadline:
            if not cls._read(procs) and not os.path.exists(path):
                return True
            try:
                os.rmdir(path)
            except OSError:
                time.sleep(0.02)
        return not os.path.exists(path)

    def cleanup_stale(self):
        """Run cgroups left by an earlier crash (their processes are long dead)."""
        if self.root:
            for name in os.listdir(self.root):
                if name.startswith("run-"):
                    self.destroy(os.path.join(self.root, name))


# ----------------------------------------------------------------------------------------------
# the sandbox
# ----------------------------------------------------------------------------------------------

# Runs inside the sandbox: the uploaded files (read-only at /upload) become the writable /work
# copy, the command runs as a child, then every regular file of /work is streamed out through fd 8.
WRAPPER = r"""
set -u
cp -R /upload/. /work/ 2>/dev/null
cd /work || exit 127
sh -c "$1"
rc=$?
cd /work 2>/dev/null && find . -type f -printf '%P\0' 2>/dev/null | LC_ALL=C sort -z | tar --null -T - -cf - 2>/dev/null >&8
exit $rc
"""


def sandbox_argv(upload_dir, arch, with_seccomp):
    argv = ["bwrap", "--unshare-all", "--unshare-user", "--disable-userns", "--die-with-parent",
            "--new-session", "--clearenv", "--cap-drop", "ALL",
            "--setenv", "PATH", "/usr/local/bin:/usr/bin:/bin", "--setenv", "HOME", "/work",
            "--setenv", "TMPDIR", "/tmp", "--setenv", "PYTHONDONTWRITEBYTECODE", "1",
            "--ro-bind", "/usr", "/usr", "--ro-bind-try", "/etc/alternatives", "/etc/alternatives",
            "--proc", "/proc", "--dev", "/dev"]
    for name in ("bin", "sbin", "lib", "lib64"):
        path = "/" + name
        if os.path.islink(path):
            argv += ["--symlink", os.readlink(path), path]
        elif os.path.isdir(path):
            argv += ["--ro-bind", path, path]
    for path in sorted(glob.glob("/etc/java*")):  # the JDK keeps its security settings there
        argv += ["--ro-bind", path, path]
    argv += ["--size", str(TMP_BYTES), "--tmpfs", "/tmp",
             "--size", str(DISK_BYTES), "--tmpfs", "/work",
             "--ro-bind", upload_dir, "/upload",
             "--remount-ro", "/dev", "--remount-ro", "/"]
    if with_seccomp:
        argv += ["--seccomp", str(FD_SECCOMP)]
    return argv + ["--chdir", "/work", "/bin/sh", "-c", WRAPPER, "sh"]


def limits(cpu_s):
    def apply():
        resource.setrlimit(resource.RLIMIT_CPU, (cpu_s, cpu_s))
        resource.setrlimit(resource.RLIMIT_AS, (PROCESS_MEMORY_BYTES, PROCESS_MEMORY_BYTES))
        resource.setrlimit(resource.RLIMIT_FSIZE, (FILE_BYTES, FILE_BYTES))
        resource.setrlimit(resource.RLIMIT_NOFILE, (NOFILE, NOFILE))
        resource.setrlimit(resource.RLIMIT_CORE, (0, 0))
    return apply


def safe_name(name):
    """True for an unambiguous relative path."""
    if not isinstance(name, str) or not name or len(name) > 512 or "\0" in name or "\\" in name:
        return False
    if any(ord(c) < 32 or ord(c) == 127 for c in name):
        return False
    return all(p not in ("", ".", "..") and p == p.strip() for p in name.split("/"))


def write_files(upload_dir, files):
    """Writes the run's input files (count, names, sizes checked) into its private upload dir."""
    if not isinstance(files, dict) or len(files) > MAX_IN_FILES:
        raise ValueError("too many files")
    total = 0
    for name, content in files.items():
        if not safe_name(name) or not isinstance(content, str):
            raise ValueError("unsafe file path or content")
        total += len(content.encode("utf-8"))
        if len(content.encode("utf-8")) > MAX_IN_FILE or total > MAX_IN_TOTAL:
            raise ValueError("files exceed the size limit")
    for name, content in files.items():
        path = os.path.join(upload_dir, *name.split("/"))
        os.makedirs(os.path.dirname(path), exist_ok=True)
        fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL | os.O_NOFOLLOW, 0o644)
        with os.fdopen(fd, "w", encoding="utf-8", newline="") as f:
            f.write(content)


def fingerprints(directory):
    """relative path -> sha256 of every regular file below directory (links are never followed)."""
    found = {}
    for root, dirs, names in os.walk(directory, followlinks=False):
        for name in names:
            path = os.path.join(root, name)
            if os.path.islink(path) or not stat.S_ISREG(os.lstat(path).st_mode):
                continue
            digest = hashlib.sha256()
            with open(path, "rb") as f:
                for block in iter(lambda: f.read(MB), b""):
                    digest.update(block)
            found[os.path.relpath(path, directory).replace(os.sep, "/")] = digest.hexdigest()
    return found


def parse_outputs(data, before):
    """(outputs, skipped, deleted): files of the workspace tar stream that are new or changed (bounded; the
    app validates again), files left out for exceeding a limit, and uploaded files no longer present."""
    outputs, skipped, total, present = [], [], 0, set()
    try:
        with tarfile.open(fileobj=io.BytesIO(data), mode="r|") as tar:
            for member in tar:
                if len(outputs) >= MAX_OUT_FILES:
                    skipped.append(member.name)
                    continue
                if not member.isreg() or not safe_name(member.name):
                    continue
                present.add(member.name)
                extracted = tar.extractfile(member)
                content = extracted.read() if extracted else b""
                if len(content) > MAX_OUT_FILE or total + len(content) > MAX_OUT_TOTAL:
                    skipped.append(member.name)
                    continue
                total += len(content)
                digest = hashlib.sha256(content).hexdigest()
                if before.get(member.name) == digest:
                    continue
                outputs.append({"path": member.name, "size": len(content), "sha256": digest,
                                "contentB64": base64.b64encode(content).decode()})
    except (tarfile.TarError, OSError, EOFError, ValueError):
        pass  # a truncated or hostile stream yields only what was parsed before the fault
    return outputs, skipped, sorted(set(before) - present)


def read_bounded(fd, cap):
    """Reads fd to EOF; returns at most cap bytes (the rest is drained so the writer never blocks)."""
    chunks, kept = [], 0
    while True:
        block = os.read(fd, 256 * 1024)
        if not block:
            return b"".join(chunks)
        room = cap - kept
        if room > 0:
            chunks.append(block[:room])
            kept += min(len(block), room)


class FdSlots:
    """Keeps fd numbers FD_SECCOMP and FD_RESULTS reserved in this (threaded) process so that a run
    can place its own fds there with dup2 without ever closing a descriptor another thread owns.
    CPython closes non-inherited fds AFTER preexec_fn, so the numbers must already be right in the parent."""

    def __init__(self):
        self.lock = threading.Lock()   # one run at a time may occupy the two slots (fork included)
        self._keep = os.open(os.devnull, os.O_RDONLY)
        while self._keep in (FD_SECCOMP, FD_RESULTS):   # dup2(fd, fd, inheritable=False) is EINVAL
            self._keep = os.open(os.devnull, os.O_RDONLY)
        for target in (FD_SECCOMP, FD_RESULTS):
            os.dup2(self._keep, target, inheritable=False)

    def put(self, fd, target):
        os.dup2(fd, target, inheritable=True)
        os.close(fd)
        return target

    def release(self, target):
        os.dup2(self._keep, target, inheritable=False)


_slots_lock = threading.Lock()
_slots = None


def fd_slots():
    """The process-wide FdSlots, created before the server starts its threads."""
    global _slots
    with _slots_lock:
        if _slots is None:
            _slots = FdSlots()
        return _slots


def seccomp_fd(arch):
    """A memfd holding the seccomp filter, or None."""
    program = seccomp_program(arch)
    if program is None:
        return None
    memfd = os.memfd_create("aiv0-seccomp", 0)
    os.write(memfd, program)
    os.lseek(memfd, 0, 0)
    return memfd


def run_command(command, upload_dir, timeout_s, cgroup, cancelled, on_start=lambda proc: None):
    """One sandboxed command. Returns a dict: text, reason, limit, limitHits, exitCode, workspace.
    reason: EXITED, TIMED_OUT, CANCELLED, RESOURCE_LIMIT, SANDBOX_FAILED."""
    timeout_s = TIMEOUT_S if timeout_s is None else min(timeout_s, TIMEOUT_S)
    arch = platform.machine()
    slots = fd_slots()
    seccomp = seccomp_fd(arch)
    out_r, out_w = os.pipe()
    res_r, res_w = os.pipe()        # the wrapper writes its workspace tar to the write end
    with slots.lock:                # the two fixed fd numbers are occupied by one run at a time (fork included)
        results_fd = slots.put(res_w, FD_RESULTS)
        seccomp_number = slots.put(seccomp, FD_SECCOMP) if seccomp is not None else None
        pass_fds = [results_fd] + ([seccomp_number] if seccomp_number is not None else [])
        cg = cgroup.create(os.path.basename(upload_dir).replace("aiv0-run-", "")) if cgroup.available else None

        def child():
            limits(int(timeout_s) + 1)()
            if cg:
                CgroupV2.attach_self(cg)

        started, reason, limit, hits = time.monotonic(), "EXITED", None, []
        try:
            proc = subprocess.Popen(sandbox_argv(upload_dir, arch, seccomp is not None) + [command],
                                    stdin=subprocess.DEVNULL, stdout=out_w, stderr=subprocess.STDOUT,
                                    pass_fds=pass_fds, preexec_fn=child, start_new_session=True)
        except OSError as e:
            for fd in (out_r, out_w, res_r):
                os.close(fd)
            if cg:
                cgroup.destroy(cg)
            return {"text": f"sandbox failed to start: {e}", "reason": "SANDBOX_FAILED", "limit": None,
                    "limitHits": [], "exitCode": None, "workspace": b""}
        finally:
            slots.release(FD_RESULTS)
            if seccomp_number is not None:
                slots.release(FD_SECCOMP)
    os.close(out_w)   # res_w and seccomp were consumed by slots.put()
    captured, workspace = {}, {}
    readers = [threading.Thread(target=lambda: captured.update(v=read_bounded(out_r, CAPTURE_BYTES)), daemon=True),
               threading.Thread(target=lambda: workspace.update(v=read_bounded(res_r, MAX_TAR_BYTES)), daemon=True)]
    for t in readers:
        t.start()
    on_start(proc)
    while proc.poll() is None:
        if cancelled.is_set():
            reason = "CANCELLED"
        elif time.monotonic() - started >= timeout_s:
            reason = "TIMED_OUT"
        if reason != "EXITED":
            try:
                os.killpg(proc.pid, signal.SIGKILL)  # bwrap is the PID namespace init: the kernel kills the rest
            except ProcessLookupError:
                pass
            proc.wait()
            break
        time.sleep(0.02)
    if reason == "EXITED":
        if cancelled.is_set():
            reason = "CANCELLED"
        else:  # limits the kernel enforced (signals) or refused (cgroup counters)
            limit = {128 + signal.SIGXCPU: "cpu", 128 + signal.SIGXFSZ: "file-size"}.get(proc.returncode)
            hits = cgroup.limits_hit(cg) if cg else []
            limit = limit or (hits[0] if hits else None)
            if limit:
                reason = "RESOURCE_LIMIT"
    for t in readers:
        t.join(10)
    for fd in (out_r, res_r):
        os.close(fd)
    if cg and not cgroup.destroy(cg):
        reason, limit = "SANDBOX_FAILED", "cgroup-cleanup"
    data = captured.get("v", b"")
    text = data[:OUTPUT_CHARS].decode("utf-8", "replace")
    if len(data) > OUTPUT_CHARS:
        text += "\n[output truncated]"
    status = {"EXITED": f"exit code {proc.returncode}", "TIMED_OUT": f"timed out after {timeout_s:g}s",
              "CANCELLED": "cancelled", "RESOURCE_LIMIT": f"resource limit: {limit}",
              "SANDBOX_FAILED": "sandbox failed"}[reason]
    text = f"{text.rstrip()}\n[{status}, {time.monotonic() - started:.2f}s]".lstrip()
    return {"text": text, "reason": reason, "limit": limit, "limitHits": hits,
            "exitCode": proc.returncode if reason == "EXITED" else None, "workspace": workspace.get("v", b"")}

# ----------------------------------------------------------------------------------------------
# sessions and runs
# ----------------------------------------------------------------------------------------------

class Run:
    def __init__(self, run_id):
        self.id = run_id
        self.state = "SUBMITTED"       # SUBMITTED, RUNNING, CANCEL_REQUESTED, COMPLETED, FAILED, TIMED_OUT, CANCELLED
        self.cancel = threading.Event()
        self.started = time.time()
        self.finished = None
        self.command_sha, self.file_count = None, 0
        self.result = None             # the structuredContent a reconnecting client can fetch
        self.thread = None             # the request thread executing it (joinable by a session close)

    def snapshot(self):
        return {"runId": self.id, "state": self.state, "startedAt": self.started, "finishedAt": self.finished,
                "result": self.result}


class Sessions:
    """MCP transport sessions. A session owns no files; closing it cancels and joins its runs."""

    def __init__(self):
        self.lock = threading.Lock()
        self.items = {}

    def create(self):
        with self.lock:
            now = time.monotonic()
            for sid in [s for s, i in self.items.items() if now - i["used"] > IDLE_S and not i["runs"]]:
                self.items.pop(sid)
            if len(self.items) >= MAX_SESSIONS:
                idle = [s for s, i in self.items.items() if not i["runs"]]
                if not idle:
                    return None
                self.items.pop(min(idle, key=lambda s: self.items[s]["used"]))
            sid = secrets.token_hex(16)
            self.items[sid] = {"used": time.monotonic(), "runs": set()}
            return sid

    def get(self, sid):
        with self.lock:
            item = self.items.get(sid)
            if item:
                item["used"] = time.monotonic()
            return item

    def _cancel(self, item):
        with self.lock:
            runs = [r for r in item["runs"] if r.thread]
        for run in runs:
            run.cancel.set()
        return runs

    def close(self, sid, wait_s):
        """Closes a session: cancels its runs and waits (bounded) for every process tree to be dead."""
        with self.lock:
            item = self.items.pop(sid, None)
        if not item:
            return None
        runs = self._cancel(item)
        deadline = time.monotonic() + wait_s
        for run in runs:
            run.thread.join(max(0.0, deadline - time.monotonic()))
        return all(not run.thread.is_alive() for run in runs)

    def close_all(self):
        with self.lock:
            items = list(self.items.values())
            self.items.clear()
        for item in items:
            runs = self._cancel(item)
            for run in runs:
                run.thread.join(CANCEL_WAIT_S)


class Runs:
    """Server-side run registry: a run_id is executed at most once and its outcome can be fetched
    after a disconnect (bounded LRU)."""

    def __init__(self):
        self.lock = threading.Lock()
        self.items = collections.OrderedDict()

    def claim(self, run_id):
        with self.lock:
            if run_id in self.items:
                return None
            run = Run(run_id)
            self.items[run_id] = run
            while len(self.items) > KEPT_RUNS:
                self.items.popitem(last=False)
            return run

    def get(self, run_id):
        with self.lock:
            return self.items.get(run_id)


# ----------------------------------------------------------------------------------------------
# server
# ----------------------------------------------------------------------------------------------

def run_in_sandbox(command, upload_dir, timeout_s, cgroup):
    """A one-off sandboxed command (self test, toolchain detection)."""
    return run_command(command, upload_dir, timeout_s, cgroup, threading.Event())


def check_sandbox(cgroup, arch=None):
    """Start-up self test: the list of mechanisms that do NOT work here (empty = all work)."""
    arch = arch or platform.machine()
    if shutil.which("bwrap") is None:
        return ["bubblewrap is not installed (sudo apt install bubblewrap)"]
    problems = []
    with tempfile.TemporaryDirectory() as d:
        probe = run_in_sandbox("true", d, 20, cgroup)
    if probe["reason"] != "EXITED" or probe["exitCode"] != 0:
        return [f"bubblewrap cannot create a sandbox here: {probe['text'].strip()[:300]}"]
    checks = {
        "host_proc": "test \"$(ls -d /proc/[0-9]* 2>/dev/null | wc -l)\" -le 4",
        "network": "test \"$(awk -F: 'NR>2 {print $1}' /proc/net/dev | tr -d ' ' | grep -v '^lo$' | wc -l)\" -eq 0",
        "filesystem": "! touch /usr/.aiv0 2>/dev/null && ! touch /.aiv0 2>/dev/null && ! cat /upload/../* 2>/dev/null",
        "privilege_escalation": "! unshare -Ur true 2>/dev/null && ! mkdir -p /tmp/m 2>/dev/null || ! mount -t tmpfs none /tmp/m 2>/dev/null",
        "disk": f"head -c {DISK_BYTES + 1} /dev/zero > /work/big 2>/dev/null; test \"$(stat -c %s /work/big 2>/dev/null || echo 0)\" -le {DISK_BYTES}",
        "output_capture": "echo ok > /work/probe.txt",
        "open_files": "python3 -c 'import os,sys\nfds=[]\ntry:\n    while True: fds.append(os.open(\"/dev/null\", os.O_RDONLY))\nexcept OSError: pass\nsys.exit(0 if len(fds) < 300 else 1)' 2>/dev/null || true",
    }
    if shutil.which("python3"):
        checks["process_memory"] = ("python3 -c 'import sys\ntry:\n    x = bytearray(%d); sys.exit(1)\n"
                                    "except MemoryError: sys.exit(0)' 2>/dev/null" % (PROCESS_MEMORY_BYTES + 64 * MB))
        if cgroup.available:
            checks["processes"] = ("python3 -c 'import os,sys,time\nfor i in range(%d):\n    try: pid = os.fork()\n"
                                   "    except OSError: sys.exit(0)\n    if pid == 0: time.sleep(5); os._exit(0)\n"
                                   "sys.exit(1)' 2>/dev/null" % (MAX_PROCESSES + 8))
    for name, script in checks.items():
        with tempfile.TemporaryDirectory() as d:
            out = run_in_sandbox(script, d, 20, cgroup)
        if out["reason"] != "EXITED" or out["exitCode"] != 0:
            problems.append(f"{name}: {out['reason']} {out['text'].strip()[:200]}")
    return problems


def detect_toolchains(cgroup):
    """Only what really starts inside the sandbox, under the same limits."""
    found = {}
    with tempfile.TemporaryDirectory() as d:
        for name, probe in (("python", "python3 --version"), ("java", "java -version"),
                            ("kotlinc", "kotlinc -version")):
            out = run_in_sandbox(probe + " 2>&1", d, 20, cgroup)
            if out["reason"] == "EXITED" and out["exitCode"] == 0:
                words = out["text"].splitlines()[0].replace('"', "").split()
                found[name] = next((w for w in words if w[:1].isdigit()), "unknown")
    return found


def enforcement_map(cgroup, arch):
    seccomp_ok = seccomp_program(arch) is not None
    return {
        "network": "netns",
        "filesystem": "bwrap:ro-system+tmpfs-work",
        "host_proc": "pidns+private-procfs",
        "privilege_escalation": "caps-dropped+no_new_privs+seccomp" if seccomp_ok else "caps-dropped+no_new_privs",
        "wall_clock": "timer+kill-pidns-init",
        "process_tree": "pidns-teardown",
        "file_size": "rlimit_fsize",
        "open_files": "rlimit_nofile",
        "process_memory": "rlimit_as",
        "tree_memory": "cgroup-v2:memory.max" if cgroup.available else "none",
        "processes": "cgroup-v2:pids.max" if cgroup.available else "none",
        "cpu": "cgroup-v2:cpu.max+rlimit_cpu" if cgroup.available else "rlimit_cpu",
        "disk": "tmpfs-size",
        "output_capture": "bounded-pipe",
    }


def policy_document(enforcement, arch):
    """Every limit AND the mechanism enforcing it. The app recomputes the digest from this document."""
    return {"version": VERSION, "protocol": PROTOCOL, "enforcement": enforcement, "seccomp": seccomp_policy(arch),
            "limits": {"timeout": TIMEOUT_S, "processMemory": PROCESS_MEMORY_BYTES, "treeMemory": TREE_MEMORY_BYTES,
                       "processes": MAX_PROCESSES, "cpuQuotaPct": CPU_QUOTA_PCT, "disk": DISK_BYTES,
                       "file": FILE_BYTES, "tmp": TMP_BYTES, "nofile": NOFILE, "capture": CAPTURE_BYTES,
                       "inFiles": [MAX_IN_FILES, MAX_IN_FILE, MAX_IN_TOTAL],
                       "outFiles": [MAX_OUT_FILES, MAX_OUT_FILE, MAX_OUT_TOTAL]},
            "argv": sandbox_argv("$UPLOAD", arch, True), "wrapper": WRAPPER}


def canonical_json(value):
    """Sorted keys, no whitespace, ASCII escapes — the same text the app hashes on its side."""
    return json.dumps(value, sort_keys=True, separators=(",", ":"), ensure_ascii=True)


def policy_digest(enforcement, arch):
    return hashlib.sha256(canonical_json(policy_document(enforcement, arch)).encode()).hexdigest()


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


def make_server(host, port, token, audit_path=None, runner_id=None, cgroup_override=None):
    fd_slots()   # reserve the fixed fd numbers while still single-threaded
    sessions, runs = Sessions(), Runs()
    audit_lock = threading.Lock()
    runner_id = runner_id or secrets.token_hex(16)
    arch = platform.machine()
    cgroup = CgroupV2(cgroup_override)
    cgroup.cleanup_stale()
    enforcement = enforcement_map(cgroup, arch)
    toolchains = detect_toolchains(cgroup)
    backend_version = subprocess.run(["bwrap", "--version"], capture_output=True, text=True).stdout.split()[-1]
    problems = check_sandbox(cgroup, arch)

    def describe():
        return {"runnerId": runner_id, "version": VERSION, "protocol": PROTOCOL,
                "backend": {"name": "bubblewrap", "version": backend_version},
                "policyDigest": policy_digest(enforcement, arch), "policy": policy_document(enforcement, arch),
                "network": "none", "enforcement": enforcement, "selfTest": not problems, "selfTestProblems": problems,
                "cgroupDetail": cgroup.detail, "maxTimeoutMs": TIMEOUT_S * 1000,
                "processMemoryBytes": PROCESS_MEMORY_BYTES, "memoryBytes": TREE_MEMORY_BYTES,
                "maxProcesses": MAX_PROCESSES, "maxDiskBytes": DISK_BYTES, "maxFileBytes": FILE_BYTES,
                "cpuQuotaPct": CPU_QUOTA_PCT,
                "toolchains": toolchains,
                "capabilities": {"runStatus": True, "perRunWorkspace": True, "probe": True}}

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
            """Closes a session: its runs are cancelled; 200 ONLY once every process tree is dead."""
            if not self.allowed():
                return
            closed = sessions.close(self.headers.get("Mcp-Session-Id", ""), CANCEL_WAIT_S)
            self.reply(404 if closed is None else 200 if closed else 409)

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
            params = msg.get("params") or {}
            if method == "aiv0/runner.probe":
                return ok({"problems": check_sandbox(cgroup, arch), "enforcement": enforcement,
                           "policyDigest": policy_digest(enforcement, arch)})
            if method == "aiv0/run.status":
                run = runs.get(str(params.get("run_id", "")))
                return ok(run.snapshot() if run else {"runId": params.get("run_id"), "state": "UNKNOWN"})
            if method != "tools/call":
                return fail(-32601, "method not found")
            arguments = params.get("arguments") or {}
            command, files = arguments.get("command"), arguments.get("files") or {}
            timeout_ms, run_id = arguments.get("timeout_ms"), arguments.get("run_id")
            required = arguments.get("required_enforcement")
            if params.get("name") != "run_command" or not isinstance(command, str) or not command.strip() \
                    or "\0" in command or not isinstance(files, dict) \
                    or not (timeout_ms is None or type(timeout_ms) is int and timeout_ms > 0) \
                    or not (isinstance(run_id, str) and 0 < len(run_id) <= 100 and run_id.replace("-", "").replace("_", "").isalnum()) \
                    or not (required is None or isinstance(required, list) and all(isinstance(r, str) for r in required)):
                return fail(-32602, "expected run_command with a non-empty command and a run_id")
            unenforced = [k for k in (required or []) if enforcement.get(k) in (None, "none")]
            if unenforced:
                audit({"time": time.time(), "runId": run_id, "reason": "REFUSED_ENFORCEMENT", "limits": unenforced})
                return fail(-32001, "this runner cannot enforce: " + ", ".join(unenforced))
            run = runs.claim(run_id)
            if run is None:
                return fail(-32000, "duplicate run_id: a run is executed once")
            run.thread = threading.current_thread()
            run.command_sha = hashlib.sha256(command.encode("utf-8", "replace")).hexdigest()
            run.file_count = len(files)
            session["runs"].add(run)
            started = time.monotonic()
            upload_dir = tempfile.mkdtemp(prefix="aiv0-run-")
            try:
                write_files(upload_dir, files)
            except (OSError, ValueError) as e:
                run.state, run.finished = "FAILED", time.time()
                session["runs"].discard(run)
                shutil.rmtree(upload_dir, ignore_errors=True)
                audit({"time": time.time(), "runId": run_id, "reason": "REFUSED_INPUT", "detail": type(e).__name__})
                return ok({"content": [{"type": "text", "text": f"sandbox failed: {e}"}], "isError": True})
            before = fingerprints(upload_dir)
            if run.cancel.is_set():
                run.state = "CANCELLED"
            else:
                run.state = "RUNNING"

            def on_start(proc):
                if run.cancel.is_set():
                    run.state = "CANCEL_REQUESTED"

            try:
                out = run_command(command, upload_dir, None if timeout_ms is None else timeout_ms / 1000, cgroup,
                                  run.cancel, on_start)
            except Exception as e:  # a fault in the runner is reported, never hidden behind a dropped connection
                out = {"text": f"sandbox failed: {type(e).__name__}", "reason": "SANDBOX_FAILED", "limit": None,
                       "limitHits": [], "exitCode": None, "workspace": b""}
            shutil.rmtree(upload_dir, ignore_errors=True)
            outputs, skipped, deleted = [], [], []
            if out["reason"] == "EXITED":  # partial files of a killed command are not returned
                outputs, skipped, deleted = parse_outputs(out["workspace"], before)
            run.state = {"EXITED": "COMPLETED" if out["exitCode"] == 0 else "FAILED", "TIMED_OUT": "TIMED_OUT",
                         "CANCELLED": "CANCELLED", "RESOURCE_LIMIT": "FAILED", "SANDBOX_FAILED": "FAILED"}[out["reason"]]
            run.finished = time.time()
            run.result = {"runId": run_id, "state": run.state, "reason": out["reason"], "limit": out["limit"],
                          "limitHits": out["limitHits"], "exitCode": out["exitCode"], "outputs": outputs,
                          "skippedOutputs": skipped, "deleted": deleted, "text": out["text"]}
            session["runs"].discard(run)
            audit({"time": time.time(), "runId": run_id, "session": hashlib.sha256(sid.encode()).hexdigest()[:12],
                   "commandSha256": run.command_sha, "files": run.file_count, "outputs": len(outputs),
                   "reason": out["reason"], "limit": out["limit"], "exit": out["exitCode"], "state": run.state,
                   "durationMs": int((time.monotonic() - started) * 1000)})
            ok({"content": [{"type": "text", "text": out["text"]}], "isError": False, "structuredContent": run.result})

    server = ThreadingHTTPServer((host, port), Handler)
    server.sessions, server.runs, server.describe = sessions, runs, describe
    server.cgroup_detail, server.enforcement = cgroup.detail, enforcement
    return server


def main():
    token = os.environ.get("AIV0_RUNNER_TOKEN", "")
    if len(token) < 24:
        sys.exit("Set AIV0_RUNNER_TOKEN to a random value of at least 24 characters.")
    override = os.environ.get("AIV0_CGROUP_ROOT")
    problems = check_sandbox(CgroupV2(override))
    if problems:
        sys.exit("Refusing to start: " + "; ".join(problems))
    port = int(os.environ.get("AIV0_RUNNER_PORT", "8765"))
    runner_id = load_runner_id(os.environ.get("AIV0_RUNNER_ID_FILE", os.path.expanduser("~/.aiv0-runner-id")))
    server = make_server("127.0.0.1", port, token, os.environ.get("AIV0_RUNNER_AUDIT", "runner-audit.jsonl"),
                         runner_id, override)
    print(f"Sandbox runner on http://127.0.0.1:{port}/mcp — cgroup v2: {server.cgroup_detail}", flush=True)
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(0))
    try:
        server.serve_forever()
    finally:
        server.sessions.close_all()


if __name__ == "__main__":
    main()
