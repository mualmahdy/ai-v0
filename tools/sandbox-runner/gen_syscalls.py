#!/usr/bin/env python3
"""Regenerates kernel/syscall_numbers.json from the Linux kernel sources (pinned tag below).

    python3 gen_syscalls.py            # needs network access to raw.githubusercontent.com

test_server.py compares server.py's tables with the committed file, so a typo or a number copied
across architectures cannot pass unnoticed. The provenance (tag, file, sha256) is stored with the data.
"""
import hashlib, json, re, sys, urllib.request

TAG = "v6.6"
SOURCES = {
    "x86_64": "arch/x86/entry/syscalls/syscall_64.tbl",
    "aarch64": "include/uapi/asm-generic/unistd.h",
}
NAMES = ["unshare", "setns", "mount", "umount2", "pivot_root", "chroot", "keyctl", "add_key", "request_key",
         "open_by_handle_at", "name_to_handle_at", "ptrace", "process_vm_readv", "process_vm_writev",
         "perf_event_open", "bpf", "userfaultfd", "kexec_load", "kexec_file_load", "init_module", "finit_module",
         "delete_module", "open_tree", "move_mount", "fsopen", "fsconfig", "fsmount", "fspick", "mount_setattr",
         "clone", "clone3", "io_uring_setup", "io_uring_enter", "io_uring_register", "seccomp"]


def fetch(path):
    url = f"https://raw.githubusercontent.com/torvalds/linux/{TAG}/{path}"
    with urllib.request.urlopen(url, timeout=60) as r:
        return r.read()


def numbers(arch, text):
    found = {}
    if arch == "x86_64":
        for line in text.decode().splitlines():
            parts = line.split("#")[0].split()
            if len(parts) >= 3:
                found.setdefault(parts[2], int(parts[0]))
    else:
        for match in re.finditer(r"#define\s+__NR_(\w+)\s+(\d+)", text.decode()):
            found.setdefault(match.group(1), int(match.group(2)))
    return {name: found[name] for name in NAMES}


def main():
    data = {"tag": TAG, "sources": {}, "numbers": {}}
    for arch, path in SOURCES.items():
        raw = fetch(path)
        data["sources"][arch] = {"path": path, "sha256": hashlib.sha256(raw).hexdigest()}
        data["numbers"][arch] = numbers(arch, raw)
    with open("kernel/syscall_numbers.json", "w", encoding="utf-8") as f:
        json.dump(data, f, indent=1, sort_keys=True)
        f.write("\n")
    print("wrote kernel/syscall_numbers.json for", ", ".join(data["numbers"]))


if __name__ == "__main__":
    sys.exit(main())
