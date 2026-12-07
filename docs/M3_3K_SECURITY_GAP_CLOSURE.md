# M3.3k Security Gap Closure (partial)

Branch: `experiment/plugin-worker-m33`
Baseline: `184ac2a` (M3.3j)

## K1 — systemd scope lifecycle (PARTIAL)
Already verified (M3.3i/j): normal shutdown, forced kill -9, repeated launch/shutdown, invalid java command, handshake timeout, request-timeout path, plugin load failure, bwrap startup failure. No orphaned scopes observed in tested cases.
Not verified in M3.3k: host application shutdown, Landlock helper failure, plugin initialization crash, complete descendant-process cleanup evidence per case, repeated failure/recovery stress. Status: **PARTIAL**.

## K2 — inherited TCP/UNIX socket + openat audit (PARTIAL)
Verified (landlocked worker, M3.3i/j/k): inherited regular file fd, directory fd, unix socketpair fd, TCP connected socket fd not present/usable (`FD:false` / not exists). Procfs dirfd path read (`/proc/self/fd/<dirfd>/secret.txt`) denied.
Not verified: raw `openat()`/`openat2()` syscall proof, raw `connect()`/`send()` on inherited socket fd, UNIX datagram/listening socket variants, exhaustive fd scan, host endpoint no-data proof. Status: **PARTIAL**.

## K3 — Landlock ABI 11 policy (PARTIAL/DOCUMENTED)
See `docs/M3_3K_LANDLOCK_ABI11_POLICY.md`. ABI 11 detected. FS rights handled (base+REFER+TRUNCATE+IOCTL_DEV). RESOLVE_UNIX/ABI6+ net/scoping/logging not handled. No filesystem minimization. Status: **PARTIAL**.

## K4 — cgroup OOM validation (NOT VERIFIED)
No OOM-kill executed (host safety). Prior: `memory.events.max` delta under pressure, `oom=0`, `oom_kill=0`. Status: **NOT VERIFIED**.

## K5 — IPv6 LAN isolation (NOT VERIFIED)
No global IPv6 / no privileged host-visible veth+ULA topology in this env. Reproducible harness script added: `scripts/ipv6_lan_isolation_probe.sh` (for disposable privileged VM/CI). Status: **NOT VERIFIED**.

## K6 — Seccomp trace feasibility (NOT IMPLEMENTED / FEASIBILITY ONLY)
No strace/bpftrace in env; no SECCOMP_RET_LOG runtime trace captured. Kernel reports actions_logged includes `log` (observed). No enforcing filter. Status: **FEASIBILITY ONLY**.

## Profile classifications (unchanged)
- LINUX_BUBBLEWRAP_SANDBOXED: strongest validated baseline.
- LINUX_BUBBLEWRAP_LANDLOCKED: partial.
- LINUX_BUBBLEWRAP_RESOURCE_LIMITED: partial.
- LINUX_BUBBLEWRAP_HARDENED: NOT VERIFIED.
