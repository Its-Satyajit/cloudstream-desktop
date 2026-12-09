# M3.3j Residual Security Closure (partial)

Branch: `experiment/plugin-worker-m33`
HEAD: see final report (this document written during M3.3j).

## J1 — systemd scope lifecycle (PARTIAL)

Added unique `--unit` naming (`SystemdResourceLimitedLauncher`) and `WorkerProcessManager.scopeUnitName()` for evidence.
Tests (`WorkerScopeLifecycleTest`): invalid java command, handshake timeout, request timeout (manager-side timeout), plugin load failure (bad jar path), bwrap startup failure. All observed scope cleanup (`procs=[]`, inactive/failed/absent).

Not verified: host application shutdown, landlock helper failure, plugin init crash path, full descendant-tree inspection per case, repeated-failure accumulation stress beyond existing tests.

## J2 — inherited descriptor audit (PARTIAL)

Verified (landlocked worker): raw inherited regular file fd and directory fd not usable (`FD:false`, read denied). Unix socketpair fd not present/usable. Dir openat via `/proc/self/fd/<dirfd>/secret.txt` denied.

Not verified: TCP socket descriptor, raw `connect()`/`send()` on inherited socket fd, directory fd identity via fstat/openat syscall-level proof, exhaustive fd scan. IPC stdin/stdout/stderr preserved (worker executed normally).

## J3 — safe cgroup OOM (NOT VERIFIED)

No OOM-kill test executed (host-safety risk). Prior evidence only shows memory pressure (`memory.events max` delta) with no `oom_kill`. `oom/oom_kill` remain unproven.

## J4 — Landlock ABI/policy / IPv6 LAN (PARTIAL/UNVERIFIED)

Landlock ABI 11 audit documented (`docs/M3_3J_LANDLOCK_POLICY_REVIEW.md`): REFER/TRUNCATE/IOCTL_DEV handled; RESOLVE_UNIX and Landlock net rights not explicitly handled; no_new_privs applied via prctl (not RESTRICT_SELF flag). No filesystem minimization applied (risk to JVM startup).
IPv6 LAN: **UNVERIFIED**. Host has no global IPv6; unprivileged veth-pair host-visible topology could not be created (`ip netns add` permission denied; unshare netns isolated). Loopback/external IPv6 deny evidence remains from M3.3g3.

## J5 — Seccomp (FEASIBILITY ONLY)

No enforcing filter. No log prototype executed in M3.3j. Existing feasibility doc remains valid; see `docs/PLUGIN_WORKER_SECCOMP_FEASIBILITY.md`.

## Overall

No profile promoted to fully hardened. No security weakening. No untrusted/community extension execution.
