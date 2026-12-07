# M3.3l Privileged Security Validation (partial)

Branch: `experiment/plugin-worker-m33`
HEAD: 7106954 (this milestone)

## Environment preflight (machine-readable summary)
- kernel=7.3.7-2-cachyos arch=x86_64 uid=1000
- bwrap=bubblewrap 0.13.1
- landlock={"supported":true,"abi":11}
- cgroup=cgroup2fs systemd=systemd 262 (262.2-1-arch)
- userns=ok netns=ok unprivileged veth creation=ok
- ipv6_global=0
- seccomp actions_avail includes log/allow; actions_logged includes log
- auditctl present (/usr/bin/auditctl); strace not present

## Executed in this environment (safe)
- Raw FFM openat() on inherited directory fd inside landlocked worker: did not succeed (`fd_openat_raw` not OK). (added to WorkerFdAuditTest)
- Existing lifecycle/FD/cgroup/network/Landlock regression suites passed.

## Blocked / unsafe / unverified
- Worker-only cgroup OOM-kill: NOT RUN (unsafe on desktop host; no disposable VM). 
- LAN IPv6: NOT VERIFIED (no global IPv6; no host-visible veth/ULA topology validated). Harness script exists: `scripts/ipv6_lan_isolation_probe.sh`.
- Seccomp RET_LOG runtime capture: NOT EXECUTED (no strace/bpftrace; audit capture not configured/proven).
- Raw openat2()/fstat()/errno matrix: incomplete.
- Raw socket connect/send proof on inherited fd: incomplete.
- Landlock RESOLVE_UNIX/abstract-unix-socket/net rights: not implemented/tested.
- Lifecycle cases (host app shutdown, Landlock helper failure, plugin init crash, descendant cleanup proof): not completed.

## Result
Evidence closure incomplete due environment/safety limits. No profile promoted.
