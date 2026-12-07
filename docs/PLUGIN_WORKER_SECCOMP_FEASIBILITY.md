# Plugin Worker Seccomp Feasibility (M3.3h assessment)

Status: **assessment only, NOT implemented, NOT enforced**.

## Goal
Assess whether the Linux JVM plugin worker can run under a practical seccomp filter without breaking JVM startup/execution.

## Why not implemented now
Seccomp is high-risk for JVM: wrong filter breaks startup/JIT/GC/signal/threading in hard-to-debug ways. M3.3h requires feasibility evidence, not speculative enforcement.

## JVM/worker syscall surface (expected/needs confirmation by tracing)
- Process/thread: `clone3/clone`, `futex`, `set_robust_list`, `rseq`, `sched_*`, `gettid`, `tgkill`, `exit`, `exit_group`
- Memory: `mmap`, `mprotect`, `munmap`, `madvise`, `brk`, `mlock/munlock` (rare)
- Files/FD: `openat/openat2`, `read`, `write`, `close`, `fstat/newfstatat/statx`, `lseek`, `pread64/pwrite64`, `dup*`, `pipe2`, `eventfd2`, `epoll_*`, `poll/ppoll`, `fcntl`, `ioctl` (limited), `getdents64`, `access/faccessat*`
- Exec/startup: `execve`, `arch_prctl`, `set_tid_address`, `prctl` (incl. no_new_privs), `getrandom`, `sysinfo`, `uname`
- Signals: `rt_sigaction`, `rt_sigprocmask`, `rt_sigreturn`, `sigaltstack`
- Network: should be absent/denied by netns already (`socket/connect/sendto/recvfrom` etc.) - seccomp could defense-in-depth deny them.
- JIT/runtime: `mprotect` (RWX toggles / W^X depending JVM), `membarrier`

## Recommendation
- **Do not** use broad denylist as primary security; JVM needs many syscalls.
- Prefer **defense-in-depth allowlist only after tracing** (`strace -f`/seccomp-bpf log mode) on the exact JVM+worker+fixture path.
- Install filter in Landlock helper **after** landlock/no_new_privs and **before execve** (or very early in JVM via known-safe launcher) - but only with a tested allowlist.
- Start with `SECCOMP_RET_LOG`/audit mode in an isolated test, not kill mode.
- Deny obvious unneeded high-risk syscalls (mount, ptrace, bpf, userfaultfd, perf_event_open, kexec_load, keyctl, add_key, unshare/setns where not needed) only if confirmed unused.

## How to test (future M3.3i)
1. Capture baseline syscalls: `strace -ff -o /tmp/worker.strace -- <worker launch>`.
2. Derive minimal allowlist for this JDK/arch.
3. Run with log/kill mode in CI-like integration test.
4. Verify: worker starts, loads fixture, executes search, shuts down; no regressions.

## Verdict
**Feasible with careful allowlist+tracing, but not safe to enable speculatively now.** Current security relies on bwrap+netns+Landlock+cgroups; seccomp remains unimplemented.
