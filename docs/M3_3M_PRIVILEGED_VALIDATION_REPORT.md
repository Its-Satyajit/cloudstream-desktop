# M3.3m Privileged Validation Report (Host-Safe Portion)

Branch: `experiment/plugin-worker-m33` (experimental, unmerged)
Date: 2026-12-08 (local run)

## Preflight (actual)

- Kernel/arch: Linux `7.3.7-2-cachyos` x86_64
- UID: 1000
- Disposable VM: **no** (desktop host)
- Bubblewrap: `0.13.1`
- Landlock: ABI 11 (`python3 scripts/landlock_probe.py`)
- cgroups: v2 (`cgroup2fs`)
- systemd user: `262 (262.2-1-arch)`
- Userns/netns: unprivileged userns+netns ok; veth inside userns+netns ok
- Global IPv6: none
- seccomp: `actions_avail` includes `log,allow`; `actions_logged` includes `log`; `auditctl` present; `strace` absent
- QEMU: installed (`/usr/bin/qemu-system-x86_64`) but no disposable VM image provisioned

## Host-safe tests executed (this pass)

### Raw filesystem descriptor tests (extended)
`WorkerFdAuditTest` (landlocked worker, raw inheritable fds opened before launch):
- regular file fd: not readable/usable (`FD_READ_DENIED`, no sentinel leak)
- directory fd: not usable (`FD:false`), raw `openat()` denied (`FD_OPENAT_RAW_DENIED:fd=-1`), raw `openat2()` denied (`FD_OPENAT2_DENIED`), procfs path read denied
- `fstat()` on inherited file fd: returned metadata in observed case (fd number existed in process table) — **not proof of content access**; no content leak observed. Classification: metadata access not fully denied by close-only model; treat as **PARTIAL**.
- unix socketpair (stream): fd not present/usable
- unix datagram socketpair: fd not present/usable; raw send failed
- pathname unix socket connect from worker: denied/error (`No such file or directory` in netns/mount context)
- abstract unix socket connect attempt: denied/error
- TCP connected socket fd: not present/usable; raw send failed; host endpoint received no data (`NO_DATA:SocketTimeoutException`)

### Lifecycle (existing verified cases)
`WorkerScopeLifecycleTest` (resource-limited/systemd+bwrap): invalid java command cleanup; handshake timeout cleanup; request timeout cleanup; plugin load failure cleanup; bwrap startup failure cleanup. Prior verified: normal shutdown, forced kill -9, repeated launch/shutdown/double-close.

## Not completed / blocked (VM/privileged)

- Worker-only cgroup OOM-kill (`memory.events oom_kill`) — **NOT RUN** (unsafe on desktop host). Requires disposable VM.
- Privileged IPv6 LAN validation — **NOT RUN** (no global IPv6 / no veth+ULA harness executed). Script exists: `scripts/ipv6_lan_isolation_probe.sh`.
- Seccomp runtime trace (RET_LOG capture) — **NOT RUN** (no strace/bpftrace capture performed).

## Not completed (host-safe but pending)

- TCP listening socket fd inheritance variant (not added).
- UNIX datagram/listening/pathname socket inheritance variants beyond cases above (partial).
- Raw syscall errno matrix (`openat/openat2/fstat`) — partial (openat/openat2 negative fd observed; fstat returned OK on one inherited fd).
- Host application shutdown fixture (dedicated host-process fixture) — not added.
- Landlock helper failure lifecycle case — not added.
- Plugin initialization crash case — not added.
- Descendant-process cleanup proof (explicit child-process fixture) — not added.

## Security conclusion

No fake completion. Host-safe descriptor evidence improved (raw openat/openat2/send checks). VM-dependent OOM/IPv6/seccomp remain environment-blocked. System is **not ready for trusted community extension experimentation**.

## VM OOM-kill validation (M3.3m, disposable QEMU/KVM)

Environment: Ubuntu 26.04.1 LTS VM (kernel 7.0.0-44-generic, x86_64, uid 1000, bwrap 0.11.1, systemd 259, cgroup2fs, Landlock ABI 8, java openjdk 21.0.13.1). QEMU/KVM on host.

Test: `WorkerOomVmTest` (guarded `CS_VM_OOM_TEST=1`) with `LINUX_BUBBLEWRAP_RESOURCE_LIMITED` memory.max=160M, tasks=120, cpu=100%, jvm `-Xmx512m`, background 512MB allocation.

Observed (real kernel evidence):
- `memory.max=167772160` (160M)
- `memory.current` climbed to `167772160`
- `memory.events` delta: `max=41 oom=1 oom_kill=1` (before all zero)
- worker died (`Worker closed stdout (EOF)`) during pressure
- test process/VM survived; suite passed

Classification: **worker-only cgroup OOM-kill VERIFIED (VM, Ubuntu 26.04.1, kernel 7.0.0-44, systemd 259, cgroup2)**.

Not captured in this run: scope ActiveState after kill (scope cleaned before read; earlier lifecycle tests verified scope cleanup in normal/forced cases). Host not OOM-impacted (ran in disposable VM).

Also fixed for Ubuntu VM: landlock helper source lookup (`../scripts/landlock_exec.c`) and bwrap/landlock ro-bind for `/etc/java-*` (JVM security config symlink).
