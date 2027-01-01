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
import ssl, struct, subprocess, sys, tarfile, tempfile, threading, time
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
# Syscalls a sandboxed command may never use, BY ARCHITECTURE. The numbers come from the Linux
# kernel sources (tag v6.6): arch/x86/entry/syscalls/syscall_64.tbl for x86_64 and
# include/uapi/asm-generic/unistd.h for aarch64. tools/gen_syscalls.py regenerates
# syscall_numbers.json from those files and test_server.py checks this table against it, and the
# native architecture's numbers LIVE (each denied call must answer EPERM inside the sandbox).
DENIED_SYSCALLS = {
    "x86_64": {
        "unshare": 272, "setns": 308, "mount": 165, "umount2": 166, "pivot_root": 155, "chroot": 161,
        "keyctl": 250, "add_key": 248, "request_key": 249,
        "open_by_handle_at": 304, "name_to_handle_at": 303,
        "ptrace": 101, "process_vm_readv": 310, "process_vm_writev": 311,
        "perf_event_open": 298, "bpf": 321, "userfaultfd": 323,
        "kexec_load": 246, "kexec_file_load": 320,
        "init_module": 175, "finit_module": 313, "delete_module": 176,
        "open_tree": 428, "move_mount": 429, "fsopen": 430, "fsconfig": 431, "fsmount": 432,
        "fspick": 433, "mount_setattr": 442,
    },
    "aarch64": {
        "unshare": 97, "setns": 268, "mount": 40, "umount2": 39, "pivot_root": 41, "chroot": 51,
        "keyctl": 219, "add_key": 217, "request_key": 218,
        "open_by_handle_at": 265, "name_to_handle_at": 264,
        "ptrace": 117, "process_vm_readv": 270, "process_vm_writev": 271,
        "perf_event_open": 241, "bpf": 280, "userfaultfd": 282,
        "kexec_load": 104, "kexec_file_load": 294,
        "init_module": 105, "finit_module": 273, "delete_module": 106,
        "open_tree": 428, "move_mount": 429, "fsopen": 430, "fsconfig": 431, "fsmount": 432,
        "fspick": 433, "mount_setattr": 442,
    },
}
# Refused with ENOSYS so libc keeps to the permitted path (clone() instead of clone3(), no io_uring).
ENOSYS_SYSCALLS = {
    "x86_64": {"clone3": 435, "io_uring_setup": 425, "io_uring_enter": 426, "io_uring_register": 427},
    "aarch64": {"clone3": 435, "io_uring_setup": 425, "io_uring_enter": 426, "io_uring_register": 427},
}
CLONE_SYSCALL = {"x86_64": 56, "aarch64": 220}
# clone() flags that create a namespace (CLONE_NEWNS|CGROUP|UTS|IPC|USER|PID|NET).
CLONE_NEW_MASK = 0x7e020000
# x86_64 only: the x32 ABI presents arch == AUDIT_ARCH_X86_64 with bit 30 set in the number.
X32_BIT = 0x40000000
SUPPORTED_ARCHES = ("x86_64", "aarch64")
AUDIT_ARCH = {"x86_64": 0xc000003e, "aarch64": 0xc00000b7}


def host_arch(machine=None):
    """The kernel ABI of this machine, or None when it is not one this runner knows how to filter."""
    names = {"x86_64": "x86_64", "amd64": "x86_64", "aarch64": "aarch64", "arm64": "aarch64"}
    return names.get((machine or platform.machine()).lower())


# ----------------------------------------------------------------------------------------------
# seccomp: a classic BPF denylist per architecture, loaded by bubblewrap right before execve().
# ----------------------------------------------------------------------------------------------

def seccomp_program(arch):
    """Raw struct sock_filter array for [arch]. Raises for an unsupported architecture: there is
    no less restrictive fallback."""
    if arch not in SUPPORTED_ARCHES:
        raise ValueError(f"unsupported architecture for seccomp: {arch}")
    LD, JEQ, JGE, JSET, RET_K = 0x20, 0x15, 0x35, 0x45, 0x06
    ERRNO = lambda e: 0x00050000 | e   # noqa: E731
    ALLOW, EPERM, ENOSYS = 0x7fff0000, 1, 38

    def f(code, jt, jf, k):
        return struct.pack("<HBBI", code, jt, jf, k)

    denied = sorted(DENIED_SYSCALLS[arch].values())
    enosys = sorted(ENOSYS_SYSCALLS[arch].values())
    prog = [f(LD, 0, 0, 4),                    # A = seccomp_data.arch
            f(JEQ, 1, 0, AUDIT_ARCH[arch]),     # native arch: continue; any other: EPERM
            f(RET_K, 0, 0, ERRNO(EPERM)),
            f(LD, 0, 0, 0)]                     # A = seccomp_data.nr
    if arch == "x86_64":                        # the x32 ABI reuses AUDIT_ARCH_X86_64
        prog += [f(JGE, 0, 1, X32_BIT), f(RET_K, 0, 0, ERRNO(ENOSYS))]
    for nr in enosys:
        prog += [f(JEQ, 0, 1, nr), f(RET_K, 0, 0, ERRNO(ENOSYS))]
    for nr in denied:
        prog += [f(JEQ, 0, 1, nr), f(RET_K, 0, 0, ERRNO(EPERM))]
    prog += [f(JEQ, 0, 1, CLONE_SYSCALL[arch]), f(LD, 0, 0, 16),   # clone(): A = args[0] low dword
             f(JSET, 0, 1, CLONE_NEW_MASK), f(RET_K, 0, 0, ERRNO(EPERM))]
    prog.append(f(RET_K, 0, 0, ALLOW))
    return b"".join(prog)


def seccomp_policy(arch):
    """The filter as data: part of the policy digest, so a changed table needs a new approval."""
    return {"arch": arch, "auditArch": hex(AUDIT_ARCH[arch]), "deny": dict(sorted(DENIED_SYSCALLS[arch].items())),
            "enosys": dict(sorted(ENOSYS_SYSCALLS[arch].items())), "clone": CLONE_SYSCALL[arch],
            "cloneNsMask": hex(CLONE_NEW_MASK), "x32Guard": arch == "x86_64"}


# ----------------------------------------------------------------------------------------------
# cgroup v2: the only mechanism here that bounds the WHOLE process tree. Everything in this
# section is fail-closed: a limit that cannot be created, written and read back blocks the run.
# ----------------------------------------------------------------------------------------------

class CgroupUnavailable(Exception):
    """Why a tree-wide limit could not be created, set or verified (no secret in the message)."""


class RunCgroup:
    """One run's child cgroup with its limits written AND read back from the kernel."""

    def __init__(self, owner, path, limits, swap_limited):
        self.owner, self.path, self.limits, self.swap_limited = owner, path, dict(limits), swap_limited
        self.rel = os.path.relpath(path, owner.mount) if path.startswith(owner.mount + os.sep) else None
        self.rel = "/" + self.rel.replace(os.sep, "/") if self.rel else None

    def attach_self_and_verify(self):
        """In the forked child, BEFORE exec: join the run's cgroup (0 = the writing process) and
        prove it from /proc. Nothing untrusted runs unless this succeeded."""
        self.owner._write(os.path.join(self.path, "cgroup.procs"), "0")
        with open("/proc/self/cgroup", encoding="ascii") as f:
            own = next((line[3:].strip() for line in f if line.startswith("0::")), None)
        if own != self.rel:
            raise OSError(f"process is in cgroup {own!r}, not the run's {self.rel!r}")

    def _file(self, name):
        return os.path.join(self.path, name)

    def procs(self):
        return self.owner._read(self._file("cgroup.procs")).split()

    def counters(self):
        """Kernel counters of this run: CPU time used and limits crossed inside the tree."""
        def events(name, key):
            try:
                return int(dict(line.split() for line in self.owner._read(self._file(name)).splitlines())[key])
            except (KeyError, ValueError):
                return 0
        cpu = self.owner._read(self._file("cpu.stat"))
        usage = next((int(line.split()[1]) for line in cpu.splitlines() if line.startswith("usage_usec")), 0)
        return {"cpuUsageUsec": usage, "oomKills": events("memory.events", "oom_kill"),
                "pidMaxHits": events("pids.events", "max")}

    def limits_hit(self):
        counters = self.counters()
        return [name for name, hit in (("memory", counters["oomKills"]), ("processes", counters["pidMaxHits"])) if hit]

    def destroy(self):
        """Kills whatever is left in the run's cgroup, then removes it. True once it is gone."""
        procs = self._file("cgroup.procs")
        for pid in self.owner._read(procs).split():
            try:
                if int(pid) > 1:   # never signal 0 (the caller's own process group) or init
                    os.kill(int(pid), signal.SIGKILL)
            except (OSError, ValueError):
                pass
        deadline = time.monotonic() + 2.0
        while time.monotonic() < deadline:
            if not self.owner._read(procs) and not os.path.exists(self.path):
                return True
            try:
                os.rmdir(self.path)
            except OSError:
                time.sleep(0.02)
        return not os.path.exists(self.path)


class CgroupV2:
    """A delegated cgroup v2 area, or unavailable. Never pretends: root is None when no writable
    delegated cgroup with the memory, pids and cpu controllers could be found."""

    LIMITS = {"tree_memory": "memory", "processes": "pids", "cpu": "cpu"}

    def __init__(self, override=None):
        self.root, self.controllers, self.detail, self.mount = None, set(), "not probed", None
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
        self.mount = mount.rstrip("/")
        candidates = [override.rstrip("/")] if override else []
        with open("/proc/self/cgroup", encoding="utf-8") as f:
            own = next((line[3:].strip() for line in f if line.startswith("0::")), None)
        if own is not None:
            parts = [p for p in own.split("/") if p]
            candidates += [self.mount + "/" + "/".join(parts[:depth]) for depth in range(len(parts), -1, -1)]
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
            if {"memory", "pids", "cpu"} <= self.controllers:
                self.detail = f"delegated at {root}"
                return
        self.root, self.controllers = None, set()
        self.detail = f"no writable delegated cgroup with memory+pids+cpu controllers under {self.mount}"

    def _enable_controllers(self, base, root):
        wanted = set(self.LIMITS.values())
        have = set(self._read(os.path.join(root, "cgroup.controllers")).split())
        if wanted - have and base != root:
            # Controllers are still disabled at `base`: move ourselves below it first, then enable them there
            # (a cgroup with member processes may not enable domain controllers for its children).
            try:
                holder = os.path.join(root, "runner")
                os.makedirs(holder, exist_ok=True)
                self._write(os.path.join(holder, "cgroup.procs"), "0")   # 0 = the writing process
                self._write(os.path.join(base, "cgroup.subtree_control"), "".join("+" + c for c in sorted(wanted)))
                have |= set(self._read(os.path.join(root, "cgroup.controllers")).split())
            except OSError as e:
                self.detail = f"cannot enable {sorted(wanted - have)} at {base}: {e.strerror}"
        self.controllers = have & wanted

    @property
    def available(self):
        return self.root is not None and set(self.LIMITS.values()) <= self.controllers

    def missing(self):
        return [key for key, controller in self.LIMITS.items() if controller not in self.controllers]

    def prepare(self, run_id):
        """A fresh child cgroup with this run's limits written and READ BACK, or CgroupUnavailable."""
        if not self.root:
            raise CgroupUnavailable("no delegated cgroup v2 root")
        for key in self.missing():
            raise CgroupUnavailable(f"the {self.LIMITS[key]} controller is not delegated ({key})")
        path = os.path.join(self.root, "run-" + run_id)
        try:
            os.mkdir(path)
        except OSError as e:
            raise CgroupUnavailable(f"cannot create the run's cgroup: {e.strerror}")
        limits = {"memory.max": str(TREE_MEMORY_BYTES), "pids.max": str(MAX_PROCESSES),
                  "cpu.max": f"{CPU_QUOTA_PCT * 1000} 100000"}
        try:
            for name, value in limits.items():
                try:
                    self._write(os.path.join(path, name), value)
                except OSError as e:
                    self._remove(path)
                    raise CgroupUnavailable(f"cannot set {name}: {e.strerror}")
            swap = True
            try:
                self._write(os.path.join(path, "memory.swap.max"), "0")
            except OSError:
                swap = False   # swap accounting may be absent on this kernel; RAM is still bounded
            read_back = {name: self._read(os.path.join(path, name)) for name in limits}
        except OSError as e:
            self._remove(path)
            raise CgroupUnavailable(f"cannot read back a tree limit: {e.strerror}")
        for name, value in limits.items():
            if read_back[name] != value:
                self._remove(path)
                raise CgroupUnavailable(f"{name} reads back {read_back[name]!r}, expected {value!r}")
        return RunCgroup(self, path, limits, swap)

    @staticmethod
    def _remove(path):
        try:
            for pid in CgroupV2._read(os.path.join(path, "cgroup.procs")).split():
                if int(pid) > 1:
                    os.kill(int(pid), signal.SIGKILL)
        except (OSError, ValueError):
            pass
        for _ in range(50):
            try:
                os.rmdir(path)
                return
            except OSError:
                time.sleep(0.02)

    def cleanup_stale(self):
        """Run cgroups left by an earlier crash (their processes are long dead)."""
        if self.root:
            for name in os.listdir(self.root):
                if name.startswith("run-"):
                    RunCgroup(self, os.path.join(self.root, name), {}, False).destroy()


# ----------------------------------------------------------------------------------------------
# the sandbox
# ----------------------------------------------------------------------------------------------

# Runs inside the sandbox BEFORE anything untrusted: (1) the GATE proves from the kernel's own
# view (/proc/self/status, /proc/self/limits, /proc/self/cgroup, the namespace ids, the tmpfs
# size) that every mechanism this runner promised is in force for this process; if any is
# missing it exits 126 and the untrusted command is never started. (2) Only then the uploaded
# files (read-only at /upload) become the writable /work copy, the command runs as a child, and
# every regular file of /work is streamed out through fd 8.
WRAPPER = r'''
fail() { echo "AIV0-GATE-FAIL: $1"; exit 126; }
gate() {
  st=$(cat /proc/self/status 2>/dev/null) || fail "no /proc/self/status"
  val() { printf '%s\n' "$st" | sed -n "s/^$1:[[:space:]]*//p" | head -n 1 | tr -d ' \r'; }
  [ "$(val Seccomp)" = "2" ] || fail "the seccomp filter is not active"
  [ "$(val NoNewPrivs)" = "1" ] || fail "no_new_privs is not set"
  [ "$(val CapEff)" = "0000000000000000" ] || fail "capabilities are not all dropped"
  lim=$(cat /proc/self/limits 2>/dev/null) || fail "no /proc/self/limits"
  lv() { printf '%s\n' "$lim" | sed -n "s/^$1[[:space:]]*//p" | head -n 1 | awk '{print $1}'; }
  cg=$(sed -n 's/^0:://p' /proc/self/cgroup 2>/dev/null | head -n 1)
  for kv in $(printf '%s' "$1" | tr ';' ' '); do
    case "$kv" in
      cg=*) [ -n "$cg" ] && [ "$cg" = "${kv#cg=}" ] || fail "not inside the run's cgroup" ;;
      user_ns=*|pid_ns=*|mnt_ns=*|net_ns=*)
        kind=${kv%%=*}; host=${kv#*=}
        mine=$(readlink "/proc/self/ns/${kind%_ns}" 2>/dev/null | sed -n 's/.*\[\(.*\)\]/\1/p')
        [ -n "$mine" ] && [ "$mine" != "$host" ] || fail "still in the host ${kind%_ns} namespace" ;;
      as=*) [ "$(lv 'Max address space')" = "${kv#as=}" ] || fail "address-space limit is $(lv 'Max address space')" ;;
      cpu=*) [ "$(lv 'Max cpu time')" = "${kv#cpu=}" ] || fail "cpu-time limit is $(lv 'Max cpu time')" ;;
      fsize=*) [ "$(lv 'Max file size')" = "${kv#fsize=}" ] || fail "file-size limit is $(lv 'Max file size')" ;;
      nofile=*) [ "$(lv 'Max open files')" = "${kv#nofile=}" ] || fail "open-files limit is $(lv 'Max open files')" ;;
      disk=*) [ "$(df -P -k /work 2>/dev/null | awk 'NR==2 {print $2 * 1024}')" = "${kv#disk=}" ] || fail "workspace is not the bounded tmpfs" ;;
    esac
  done
  echo "AIV0-GATE:ok cg=$cg user_ns=$(readlink /proc/self/ns/user | sed -n 's/.*\[\(.*\)\]/\1/p') pid_ns=$(readlink /proc/self/ns/pid | sed -n 's/.*\[\(.*\)\]/\1/p') mnt_ns=$(readlink /proc/self/ns/mnt | sed -n 's/.*\[\(.*\)\]/\1/p') net_ns=$(readlink /proc/self/ns/net | sed -n 's/.*\[\(.*\)\]/\1/p') as=$(lv 'Max address space') cpu=$(lv 'Max cpu time') fsize=$(lv 'Max file size') nofile=$(lv 'Max open files') disk=$(df -P -k /work 2>/dev/null | awk 'NR==2 {print $2 * 1024}')"
}
gate "$2"
cp -R /upload/. /work/ 2>/dev/null
cd /work || exit 127
sh -c "$1"
rc=$?
cd /work 2>/dev/null && find . -type f -printf '%P\0' 2>/dev/null | LC_ALL=C sort -z | tar --null -T - -cf - 2>/dev/null >&8
exit $rc
'''

EXIT_PREEXEC = 125   # the child could not set its limits or join the run's cgroup before exec
EXIT_GATE = 126      # the gate inside the sandbox found an isolation mechanism missing


def gate_spec(cg, timeout_s):
    """What the gate must find true inside the sandbox (ids and numbers only, never secrets)."""
    host = {kind: os.readlink(f"/proc/self/ns/{kind}").rsplit("[", 1)[1].rstrip("]") for kind in ("user", "pid", "mnt", "net")}
    spec = [f"user_ns={host['user']}", f"pid_ns={host['pid']}", f"mnt_ns={host['mnt']}", f"net_ns={host['net']}",
            f"as={PROCESS_MEMORY_BYTES}", f"cpu={int(timeout_s) + 1}", f"fsize={FILE_BYTES}", f"nofile={NOFILE}",
            f"disk={DISK_BYTES}"]
    if cg is not None:
        spec.insert(0, f"cg={cg.rel}")
    return ";".join(spec)


def sandbox_argv(upload_dir, arch):
    """bubblewrap command line. The seccomp filter is never optional: without it bwrap exits before exec."""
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
             "--remount-ro", "/dev", "--remount-ro", "/",
             "--seccomp", str(FD_SECCOMP)]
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
    """A memfd holding the seccomp filter for [arch]."""
    program = seccomp_program(arch)
    memfd = os.memfd_create("aiv0-seccomp", 0)
    os.write(memfd, program)
    os.lseek(memfd, 0, 0)
    return memfd


def parse_gate(data):
    """The trusted gate's record: the FIRST line of the sandbox output (written before any untrusted
    code runs). ('ok', fields) | ('fail', reason) | ('missing', '')."""
    try:
        first = data.split(b"\n", 1)[0].decode("ascii")
    except (ValueError, UnicodeDecodeError):
        return "missing", {}
    if first.startswith("AIV0-GATE:ok"):
        fields = {}
        for item in first[len("AIV0-GATE:ok"):].split():
            key, _, value = item.partition("=")
            if key and value:
                fields[key] = value
        return "ok", fields
    if first.startswith("AIV0-GATE-FAIL:"):
        return "fail", {"reason": first[len("AIV0-GATE-FAIL:"):].strip()[:200]}
    return "missing", {}


def enforcement_evidence(cg, gate_status, gate, timeout_s, exercised, captured, wall_s, leftover=None):
    """Per-run proof of every limit: requested / configured / verified / unavailable.
    'verified' means trusted code read the value back from the kernel for THIS run (the server's
    read-back of the cgroup files and the gate's /proc view inside the sandbox)."""
    def item(mechanism, requested, configured, verified):
        if configured is None:
            state = "unavailable"
        elif verified is None or str(verified) != str(configured):
            state = "configured"
        else:
            state = "verified"
        return {"mechanism": mechanism, "requested": requested, "configured": configured,
                "verified": verified, "state": state}

    ok = gate_status == "ok"
    fields = gate if ok else {}
    with_cg = cg is not None
    return {
        "tree_memory": item("cgroup-v2:memory.max" if with_cg else "none", TREE_MEMORY_BYTES,
                            int(cg.limits["memory.max"]) if with_cg else None,
                            int(cg.limits["memory.max"]) if with_cg and "cg" in fields else None),
        "processes": item("cgroup-v2:pids.max" if with_cg else "none", MAX_PROCESSES,
                          int(cg.limits["pids.max"]) if with_cg else None,
                          int(cg.limits["pids.max"]) if with_cg and "cg" in fields else None),
        "cpu": item("cgroup-v2:cpu.max (tree quota; rlimit_cpu is only a per-process ceiling)",
                    f"{CPU_QUOTA_PCT * 1000}/100000", cg.limits["cpu.max"] if with_cg else None,
                    cg.limits["cpu.max"] if with_cg and "cg" in fields else None),
        "cpu_time_per_process": item("rlimit_cpu", f"{int(timeout_s) + 1}s", f"{int(timeout_s) + 1}s",
                                     fields.get("cpu", "") + "s" if ok else None),
        "process_memory": item("rlimit_as", PROCESS_MEMORY_BYTES, PROCESS_MEMORY_BYTES,
                               int(fields["as"]) if "as" in fields and fields["as"].isdigit() else None),
        "file_size": item("rlimit_fsize", FILE_BYTES, FILE_BYTES,
                          int(fields["fsize"]) if "fsize" in fields and fields["fsize"].isdigit() else None),
        "open_files": item("rlimit_nofile", NOFILE, NOFILE,
                           int(fields["nofile"]) if "nofile" in fields and fields["nofile"].isdigit() else None),
        "disk": item("tmpfs-size", DISK_BYTES, DISK_BYTES,
                     int(fields["disk"]) if "disk" in fields and fields["disk"].isdigit() else None),
        "seccomp": {"mechanism": "bwrap:seccomp-classic-bpf", "state": "verified" if ok else "unavailable"},
        "network": {"mechanism": "netns", "state": "verified" if "net_ns" in fields else "unavailable"},
        "host_proc": {"mechanism": "pidns+private-procfs", "state": "verified" if "pid_ns" in fields else "unavailable"},
        "filesystem": {"mechanism": "bwrap:ro-system+tmpfs-work", "state": "verified" if "mnt_ns" in fields else "unavailable"},
        "privilege_escalation": {"mechanism": "caps-dropped+no_new_privs+seccomp",
                                 "state": "verified" if ok else "unavailable"},
        # Verified when nothing of the run's cgroup outlived the command (the PID namespace is torn
        # down with its init); the self test exercises the same mechanism with a detached child.
        "process_tree": {"mechanism": "pidns-teardown", "leftoverProcesses": leftover,
                         "state": "verified" if "pid_ns" in fields and leftover in (0, None) else "unavailable"},
        "wall_clock": {"mechanism": "timer+kill-pidns-init", "requestedMs": int(timeout_s * 1000),
                       "configuredMs": int(timeout_s * 1000), "verifiedMs": int(timeout_s * 1000) if exercised else None,
                       "wallMs": int(wall_s * 1000), "state": "verified" if exercised else "configured"},
        "output_capture": {"mechanism": "bounded-pipe", "requestedBytes": CAPTURE_BYTES, "configuredBytes": CAPTURE_BYTES,
                           "verifiedBytes": captured, "state": "verified" if captured <= CAPTURE_BYTES else "unavailable"},
    }


def run_command(command, upload_dir, timeout_s, cgroup, cancelled, on_start=lambda proc: None):
    """One sandboxed command. Returns a dict: text, reason, limit, limitHits, exitCode, workspace, evidence.
    reason: EXITED, TIMED_OUT, CANCELLED, RESOURCE_LIMIT, SANDBOX_FAILED. Nothing untrusted starts
    unless every tree limit was created and read back, the child joined the run's cgroup, and the
    gate inside the sandbox confirmed every mechanism for this very process."""
    timeout_s = TIMEOUT_S if timeout_s is None else min(timeout_s, TIMEOUT_S)
    run_id = os.path.basename(upload_dir).replace("aiv0-run-", "")
    arch = host_arch()

    def refused(detail, limit):
        return {"text": f"sandbox refused to start: {detail}", "reason": "SANDBOX_FAILED", "limit": limit,
                "limitHits": [], "exitCode": None, "workspace": b"", "counters": None, "leftoverProcesses": None,
                "evidence": enforcement_evidence(None, "missing", {}, timeout_s, False, 0, 0.0)}

    if arch is None:
        return refused(f"unsupported architecture {platform.machine()}", "unsupported-architecture")
    cg = None
    if cgroup.available:   # a promised limit that cannot be set blocks the run; nothing degrades to "none"
        try:
            cg = cgroup.prepare(run_id)
        except CgroupUnavailable as e:
            return refused(f"cgroup: {e}", "cgroup-setup")
    slots = fd_slots()
    seccomp = seccomp_fd(arch)
    out_r, out_w = os.pipe()
    res_r, res_w = os.pipe()        # the wrapper writes its workspace tar to the write end
    spec = gate_spec(cg, timeout_s)
    with slots.lock:                # the two fixed fd numbers are occupied by one run at a time (fork included)
        results_fd = slots.put(res_w, FD_RESULTS)
        seccomp_number = slots.put(seccomp, FD_SECCOMP)
        pass_fds = [results_fd, seccomp_number]

        def child():
            try:
                limits(int(timeout_s) + 1)()
                if cg is not None:
                    cg.attach_self_and_verify()
            except BaseException:   # in the forked child: report by exit code, never run anything untrusted
                os._exit(EXIT_PREEXEC)

        started, reason, limit, hits = time.monotonic(), "EXITED", None, []
        proc = None
        try:
            proc = subprocess.Popen(sandbox_argv(upload_dir, arch) + [command, spec],
                                    stdin=subprocess.DEVNULL, stdout=out_w, stderr=subprocess.STDOUT,
                                    pass_fds=pass_fds, preexec_fn=child, start_new_session=True)
        except (OSError, subprocess.SubprocessError) as e:
            if cg is not None:
                cg.destroy()
            for fd in (out_r, out_w, res_r):
                os.close(fd)
            return refused(f"bubblewrap could not start: {e}", "sandbox-start")
        finally:
            slots.release(FD_RESULTS)
            slots.release(FD_SECCOMP)
    os.close(out_w)   # res_w and seccomp were consumed by slots.put()
    captured, workspace = {}, {}
    readers = [threading.Thread(target=lambda: captured.update(v=read_bounded(out_r, CAPTURE_BYTES)), daemon=True),
               threading.Thread(target=lambda: workspace.update(v=read_bounded(res_r, MAX_TAR_BYTES)), daemon=True)]
    for t in readers:
        t.start()
    on_start(proc)
    exercised = False
    while proc.poll() is None:
        if cancelled.is_set():
            reason = "CANCELLED"
        elif time.monotonic() - started >= timeout_s:
            reason = "TIMED_OUT"
        if reason != "EXITED":
            exercised = True
            try:
                os.killpg(proc.pid, signal.SIGKILL)  # bwrap is the PID namespace init: the kernel kills the rest
            except ProcessLookupError:
                pass
            if cg is not None:
                for pid in cg.procs():               # anything that left the PID namespace's reach
                    try:
                        if int(pid) > 1:
                            os.kill(int(pid), signal.SIGKILL)
                    except (OSError, ValueError):
                        pass
            proc.wait()
            break
        time.sleep(0.02)
    counters = cg.counters() if cg is not None else None
    leftover = len(cg.procs()) if cg is not None else None   # anything still alive in the run's cgroup
    for t in readers:
        t.join(10)
    for fd in (out_r, res_r):
        os.close(fd)
    if cg is not None and not cg.destroy():
        reason, limit = "SANDBOX_FAILED", "cgroup-cleanup"
        exercised = False
    data = captured.get("v", b"")
    gate_status, gate = parse_gate(data)
    body = data.split(b"\n", 1)[1] if gate_status != "missing" else data
    if reason == "EXITED":
        if cancelled.is_set():
            reason = "CANCELLED"
        elif proc.returncode == EXIT_PREEXEC:
            reason, limit = "SANDBOX_FAILED", "limits-or-cgroup-attach"
        elif proc.returncode == EXIT_GATE or gate_status != "ok":
            reason, limit = "SANDBOX_FAILED", "sandbox-gate:" + (gate.get("reason", gate_status) if gate_status == "fail" else gate_status)
        else:
            limit = {128 + signal.SIGXCPU: "cpu-time", 128 + signal.SIGXFSZ: "file-size"}.get(proc.returncode)
            hits = cg.limits_hit() if cg is not None else []
            limit = limit or (hits[0] if hits else None)
            if limit:
                reason = "RESOURCE_LIMIT"
    text = body[:OUTPUT_CHARS].decode("utf-8", "replace")
    if len(body) > OUTPUT_CHARS:
        text += "\n[output truncated]"
    wall_s = time.monotonic() - started
    status = {"EXITED": f"exit code {proc.returncode}", "TIMED_OUT": f"timed out after {timeout_s:g}s",
              "CANCELLED": "cancelled", "RESOURCE_LIMIT": f"resource limit: {limit}",
              "SANDBOX_FAILED": "sandbox failed"}[reason]
    text = f"{text.rstrip()}\n[{status}, {wall_s:.2f}s]".lstrip()
    if reason == "SANDBOX_FAILED" and gate_status == "fail":
        text = f"{gate['reason']}\n{text}"
    return {"text": text, "reason": reason, "limit": limit, "limitHits": hits,
            "exitCode": proc.returncode if reason == "EXITED" else None, "workspace": workspace.get("v", b""),
            "evidence": enforcement_evidence(cg, gate_status, gate, timeout_s, exercised, len(body), wall_s, leftover),
            "counters": counters, "leftoverProcesses": leftover}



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


def _passed(out):
    return out["reason"] == "EXITED" and out["exitCode"] == 0


# Each check runs its own sandboxed command and has its own verdict; a passing check never stands
# in for another. A runner that cannot run python3 proves the memory/file limits through the
# gate's read-back of /proc/self/limits only (the limit is configured, its behaviour unexercised).
SECCOMP_PROBE = r"""
import ctypes, sys
libc = ctypes.CDLL(None, use_errno=True)
denied, strict = %r, %r
bad = []
for name, number in denied.items():
    ctypes.set_errno(0)
    result = libc.syscall(*([ctypes.c_long(number)] + [ctypes.c_long(0)] * 6))
    errno = ctypes.get_errno()
    if result != -1 or errno not in (1, 38):
        bad.append((name, result, errno))
    elif name in strict and errno != 1:
        bad.append((name, "not-filtered", errno))
sys.exit(1 if bad else 0)
"""

STRICT_EPERM = ("unshare", "setns", "mount", "umount2", "pivot_root", "chroot", "open_by_handle_at",
                "name_to_handle_at", "ptrace", "process_vm_readv", "process_vm_writev", "userfaultfd")


def self_test_specs(cgroup, arch, python=True):
    """name -> (command, timeout seconds, judge(output) -> None or failure detail)."""
    has_cg = cgroup.available
    specs = {
        "sandbox": ("true", 20, lambda o: None if _passed(o) else f"{o['reason']} {o['text'].strip()[:200]}"),
        "seccomp": ("true", 20, lambda o: None if _passed(o) and o["evidence"]["seccomp"]["state"] == "verified"
                    else f"{o['reason']} {o['text'].strip()[:200]}"),
        "user_namespace": ("command -v unshare >/dev/null && ! unshare -Ur true 2>/dev/null", 20,
                           lambda o: None if _passed(o) else "unshare(CLONE_NEWUSER) is not refused"),
        "mount_namespace": ("command -v unshare >/dev/null && ! unshare -m true 2>/dev/null", 20,
                            lambda o: None if _passed(o) else "unshare(CLONE_NEWNS) is not refused"),
        "mount_capability": ("mkdir -p /tmp/m && ! mount -t tmpfs none /tmp/m 2>/dev/null", 20,
                             lambda o: None if _passed(o) else "mount(2) is not refused"),
        "privilege_escalation": ("[ \"$(id -u)\" != 0 ] && ! chroot / true 2>/dev/null", 20,
                                 lambda o: None if _passed(o) else "the sandbox runs as root or can chroot"),
        "host_proc": ("n=$(ls -d /proc/[0-9]* 2>/dev/null | wc -l); [ \"$n\" -gt 0 ] && [ \"$n\" -le 4 ]", 20,
                      lambda o: None if _passed(o) else "host processes are visible in /proc"),
        "network": ("test \"$(awk -F: 'NR>2 {print $1}' /proc/net/dev | tr -d ' ' | grep -v '^lo$' | wc -l)\" -eq 0", 20,
                    lambda o: None if _passed(o) else "a network interface is reachable"),
        "filesystem": ("! touch /usr/.aiv0 2>/dev/null && ! touch /.aiv0 2>/dev/null && ! cat /upload/../* 2>/dev/null", 20,
                       lambda o: None if _passed(o) else "the system is writable or /upload is escapable"),
        "disk": (f"test \"$(df -P -k /work | awk 'NR==2 {{print $2}}')\" -eq {DISK_BYTES // 1024}", 20,
                 lambda o: None if _passed(o) else "the workspace is not the bounded tmpfs"),
        "wall_clock": ("sleep 30", 1, lambda o: None if o["reason"] == "TIMED_OUT" and o["evidence"]["wall_clock"]["wallMs"] < 4000
                       else f"timeout not enforced: {o['reason']}"),
        "output_capture": (f"head -c {CAPTURE_BYTES * 3} /dev/zero | tr '\\0' x", 20,
                           lambda o: None if _passed(o) and o["evidence"]["output_capture"]["state"] == "verified"
                           and len(o["text"]) <= OUTPUT_CHARS + 64 else "output capture is not bounded"),
        "process_tree": ("setsid sleep 60 & sleep 0.3", 20,
                         lambda o: None if _passed(o) and o["leftoverProcesses"] in (0, None) else "processes outlived the command"),
    }
    if python:
        specs["open_files"] = ("python3 -c 'import os,sys\nn=0\ntry:\n    while True: os.open(\"/dev/null\", os.O_RDONLY); n=n+1\n"
                               "except OSError: pass\nsys.exit(0 if n <= %d else 1)' 2>/dev/null" % (NOFILE + 8), 20,
                               lambda o: None if _passed(o) else "more than RLIMIT_NOFILE descriptors open")
        specs["process_memory"] = ("python3 -c 'import sys\ntry:\n    x = bytearray(%d); sys.exit(1)\n"
                                   "except MemoryError: sys.exit(0)' 2>/dev/null" % (PROCESS_MEMORY_BYTES + 64 * MB), 20,
                                   lambda o: None if _passed(o) else "RLIMIT_AS does not stop an over-large allocation")
        specs["seccomp_denylist"] = ("python3 -c \"%s\" 2>/dev/null" % SECCOMP_PROBE % (DENIED_SYSCALLS[arch], STRICT_EPERM), 20,
                                     lambda o: None if _passed(o) else "a denied syscall is not refused by the filter")
        if has_cg:
            specs["processes"] = ("python3 -c 'import os,sys,time\nfor i in range(%d):\n    try: pid = os.fork()\n"
                                  "    except OSError: sys.exit(0)\n    if pid == 0: time.sleep(5); os._exit(0)\n"
                                  "sys.exit(1)' 2>/dev/null" % (MAX_PROCESSES + 8), 20,
                                  lambda o: None if _passed(o) else "pids.max does not stop a fork flood")
            specs["tree_memory"] = ("python3 -c 'import os,sys,time\nkids=[]\nfor i in range(3):\n    pid=os.fork()\n"
                                    "    if pid==0:\n        time.sleep(0.05*i)\n        x=bytearray(%d)\n        time.sleep(3)\n        os._exit(0)\n"
                                    "    kids.append(pid)\nfor k in kids: os.waitpid(k,0)\nsys.exit(0)' 2>/dev/null" % int(TREE_MEMORY_BYTES * 0.45), 20,
                                    lambda o: None if o["reason"] == "RESOURCE_LIMIT" and o["limit"] == "memory"
                                    else f"memory.max not enforced: {o['reason']} {o['limit']}")
            specs["cpu"] = ("for i in 1 2 3 4; do (while :; do :; done) & done; sleep 2; kill $! 2>/dev/null; exit 0", 20,
                            lambda o: None if _cpu_within_quota(o) else "cpu.max is not enforced on the process tree")
    return specs


def _cpu_within_quota(out):
    """The tree's CPU time over the run must stay within cpu.max (plus a scheduling margin)."""
    if out["reason"] != "EXITED" or not out["counters"]:
        return False
    wall = out["evidence"]["wall_clock"]["wallMs"] / 1000
    quota_s = CPU_QUOTA_PCT / 100 * wall
    used_s = out["counters"]["cpuUsageUsec"] / 1e6
    return used_s <= quota_s * 1.25 + 0.5 and used_s >= min(1.0, quota_s * 0.5)


def check_sandbox(cgroup, arch=None):
    """Start-up self test: {check: why it failed} for every check that did NOT pass (empty = all pass).
    Every check is independent; one success never hides another's failure."""
    arch = arch or host_arch()
    if arch is None:
        return {"architecture": f"unsupported architecture {platform.machine()}"}
    if shutil.which("bwrap") is None:
        return {"bubblewrap": "bubblewrap is not installed (sudo apt install bubblewrap)"}
    problems = {}
    for name, (script, timeout_s, judge) in self_test_specs(cgroup, arch, shutil.which("python3") is not None).items():
        with tempfile.TemporaryDirectory() as d:
            out = run_command(script, d, timeout_s, cgroup, threading.Event())
        if name == "sandbox" and not _passed(out):
            return {"sandbox": f"bubblewrap cannot create a sandbox here: {out['text'].strip()[:300]}"}
        detail = judge(out)
        if detail:
            problems[name] = f"{detail}: {out['reason']} {out['text'].strip()[:200]}".strip(": ")
    return problems


def detect_toolchains(cgroup):
    """Only what really starts inside the sandbox, under the same limits."""
    found = {}
    with tempfile.TemporaryDirectory() as d:
        for name, probe in (("python", "python3 --version"), ("java", "java -version"),
                            ("kotlinc", "kotlinc -version")):
            out = run_in_sandbox(probe + " 2>&1", d, 20, cgroup)
            if out["reason"] == "EXITED" and out["exitCode"] == 0:
                words = out["text"].splitlines()[0].replace("\"", "").split()
                found[name] = next((w for w in words if w[:1].isdigit()), "unknown")
    return found


def enforcement_map(cgroup, arch):
    """The mechanism enforcing each key ("none" when this runner cannot enforce it). cpu.max (a quota
    on the whole tree) and RLIMIT_CPU (a per-process time ceiling) are different mechanisms and
    are never reported as one."""
    def cg(controller, mechanism):
        return f"cgroup-v2:{mechanism}" if controller in cgroup.controllers else "none"
    seccomp_ok = arch in SUPPORTED_ARCHES
    return {
        "network": "netns",
        "filesystem": "bwrap:ro-system+tmpfs-work",
        "host_proc": "pidns+private-procfs",
        "privilege_escalation": "caps-dropped+no_new_privs+seccomp" if seccomp_ok else "none",
        "wall_clock": "timer+kill-pidns-init",
        "process_tree": "pidns-teardown",
        "file_size": "rlimit_fsize",
        "open_files": "rlimit_nofile",
        "process_memory": "rlimit_as",
        "tree_memory": cg("memory", "memory.max"),
        "processes": cg("pids", "pids.max"),
        "cpu": cg("cpu", "cpu.max"),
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
            "argv": sandbox_argv("$UPLOAD", arch), "wrapper": WRAPPER}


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


def make_server(host, port, token, audit_path=None, runner_id=None, cgroup_override=None,
                tls_cert=None, tls_key=None):
    """The runner server. Raises SystemExit on an architecture this runner has no seccomp table for:
    there is no weaker filter to fall back to. With tls_cert/tls_key the listener speaks TLS 1.2+."""
    fd_slots()   # reserve the fixed fd numbers while still single-threaded
    sessions, runs = Sessions(), Runs()
    audit_lock = threading.Lock()
    runner_id = runner_id or secrets.token_hex(16)
    arch = host_arch()
    if arch is None:
        raise SystemExit(f"Refusing to start: unsupported architecture {platform.machine()!r} "
                         "(seccomp tables exist for x86_64 and aarch64 only)")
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
                "cpuQuotaPct": CPU_QUOTA_PCT, "arch": arch,
                "evidenceKeys": sorted(ENFORCEMENT_KEYS),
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
                       "limitHits": [], "exitCode": None, "workspace": b"", "evidence": None, "counters": None,
                       "leftoverProcesses": None}
            shutil.rmtree(upload_dir, ignore_errors=True)
            outputs, skipped, deleted = [], [], []
            if out["reason"] == "EXITED":  # partial files of a killed command are not returned
                outputs, skipped, deleted = parse_outputs(out["workspace"], before)
            run.state = {"EXITED": "COMPLETED" if out["exitCode"] == 0 else "FAILED", "TIMED_OUT": "TIMED_OUT",
                         "CANCELLED": "CANCELLED", "RESOURCE_LIMIT": "FAILED", "SANDBOX_FAILED": "FAILED"}[out["reason"]]
            run.finished = time.time()
            run.result = {"runId": run_id, "state": run.state, "reason": out["reason"], "limit": out["limit"],
                          "limitHits": out["limitHits"], "exitCode": out["exitCode"], "outputs": outputs,
                          "skippedOutputs": skipped, "deleted": deleted, "text": out["text"],
                          "evidence": out.get("evidence"), "counters": out.get("counters"),
                          "leftoverProcesses": out.get("leftoverProcesses")}
            session["runs"].discard(run)
            audit({"time": time.time(), "runId": run_id, "session": hashlib.sha256(sid.encode()).hexdigest()[:12],
                   "commandSha256": run.command_sha, "files": run.file_count, "outputs": len(outputs),
                   "reason": out["reason"], "limit": out["limit"], "exit": out["exitCode"], "state": run.state,
                   "durationMs": int((time.monotonic() - started) * 1000),
                   "cpuUsec": (out.get("counters") or {}).get("cpuUsageUsec"),
                   "leftoverProcesses": out.get("leftoverProcesses"),
                   "limitsVerified": sorted(k for k, v in (out.get("evidence") or {}).items()
                                            if isinstance(v, dict) and v.get("state") == "verified")})
            ok({"content": [{"type": "text", "text": out["text"]}], "isError": False, "structuredContent": run.result})

    server = ThreadingHTTPServer((host, port), Handler)
    if tls_cert:
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        context.minimum_version = ssl.TLSVersion.TLSv1_2
        context.load_cert_chain(tls_cert, tls_key)
        server.socket = context.wrap_socket(server.socket, server_side=True)
    server.sessions, server.runs, server.describe = sessions, runs, describe
    server.cgroup_detail, server.enforcement = cgroup.detail, enforcement
    return server


def main():
    token = os.environ.get("AIV0_RUNNER_TOKEN", "")
    if len(token) < 24:
        sys.exit("Set AIV0_RUNNER_TOKEN to a random value of at least 24 characters.")
    if host_arch() is None:
        sys.exit(f"Refusing to start: unsupported architecture {platform.machine()!r}")
    override = os.environ.get("AIV0_CGROUP_ROOT")
    cgroup = CgroupV2(override)
    if not cgroup.available:
        sys.exit(f"Refusing to start: no delegated cgroup v2 with the memory, pids and cpu controllers "
                 f"({cgroup.detail}); see README.md for the delegation steps")
    problems = check_sandbox(cgroup)
    if problems:
        sys.exit("Refusing to start: " + "; ".join(f"{k} ({v})" for k, v in problems.items()))
    port = int(os.environ.get("AIV0_RUNNER_PORT", "8765"))
    runner_id = load_runner_id(os.environ.get("AIV0_RUNNER_ID_FILE", os.path.expanduser("~/.aiv0-runner-id")))
    server = make_server("127.0.0.1", port, token, os.environ.get("AIV0_RUNNER_AUDIT", "runner-audit.jsonl"),
                         runner_id, override, os.environ.get("AIV0_RUNNER_TLS_CERT"), os.environ.get("AIV0_RUNNER_TLS_KEY"))
    scheme = "https" if os.environ.get("AIV0_RUNNER_TLS_CERT") else "http"
    print(f"Sandbox runner on {scheme}://127.0.0.1:{port}/mcp — cgroup v2: {server.cgroup_detail}", flush=True)
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(0))
    try:
        server.serve_forever()
    finally:
        server.sessions.close_all()


if __name__ == "__main__":
    main()
