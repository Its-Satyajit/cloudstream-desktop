# M3.3I Residual Security Hardening (Experimental)

Status: experimental, evidence-based. No merge to main. No community/untrusted extension execution.

## Environment (re-probed)

- Linux `7.3.7-2-cachyos` x86_64
- bubblewrap `0.13.1`
- Landlock ABI `{"supported":true,"abi":11}` (syscall probe)
- cgroup2fs
- systemd user `262 (262.2-1-arch)`
- uid 1000
- no global IPv6 address observed

## Workstream A — IPC corruption under thread pressure (FIXED)

### Root cause

Under thread pressure, HotSpot emitted JVM unified-logging warnings to fd 1 (stdout), e.g.
`[1.052s][warning][os,thread] Failed to start thread ... pthread_create failed (EAGAIN) ...`.
The worker reserved stdout for length-prefixed IPC frames (`WorkerFraming`), but JVM/native
fd1 writes bypassed Java `System.setOut` redirection. The host read the UL timestamp bytes
(`[1.0` / `[1.1`) as a 4-byte frame length (e.g. `1529949744`) and threw
`Invalid frame size`.

Evidence: worker stderr (after routing UL to stderr) showed the EAGAIN warning while host
still saw corrupted frame length until fd1 was isolated.

### Fix

- `WorkerProcessManager`: pass `-Xlog:all=warning:stderr` and
  `--enable-native-access=ALL-UNNAMED` to worker JVM when not already configured.
- `WorkerMain.installProtocolStdout()`: open `/proc/self/fd/1` for protocol output, then
  `dup2(stderr, stdout)` via FFM so JVM/native fd1 writes go to stderr; framed protocol uses
  the saved stdout pipe.

### Regression evidence

`WorkerCgroupResourceTest.tasks limit is configured and thread creation is bounded` now
returns a valid framed response under thread pressure:
`OK:THREADS:67:FAILED:21:TOTAL:67:ERR:OutOfMemoryError:unable to create native thread...`
(no `Invalid frame size`).

## Workstream B — cgroup task-limit enforcement (VERIFIED for tested case)

Same controlled run (`pids.max=90`, `-Xmx128m -Xss512k`, 220 threads requested):

- `pids.max=90` (configured)
- `pids.current` observed up to `90` (maxObservedCurrent=90, peak=90)
- `pids.events max` increased from `0` to `84` (kernel task-limit hit evidence)
- thread creation failed with bounded count (`THREADS:67 FAILED:21`)
- worker remained alive enough to return valid framed response and then shut down cleanly

Classification: task-limit enforcement **VERIFIED** for this controlled Linux/systemd/cgroup v2 case.
Not a claim about all failure modes.

## Remaining workstreams

C-G not completed in this commit. See final report / subsequent commits.

## Workstream C — systemd scope lifecycle (PARTIAL)

Verified (tests pass):
- normal shutdown: transient scope cgroup removed
- forced worker kill (-9) then manager shutdown: scope cgroup removed
- repeated launch/shutdown (3 iterations) + repeated close calls: no leftover scope cgroups
- abrupt worker crash (-9): scope cgroup removed after manager cleanup

Not verified / not safely reproduced in this run:
- handshake timeout cleanup
- request timeout cleanup
- plugin initialization failure cleanup
- host application shutdown cleanup
- failed worker startup (bad command) scope cleanup

Classification: **PARTIAL**. No orphaned scopes observed in tested scenarios.

## Workstream D — inherited FD audit (PARTIAL)

Test: `WorkerFdAuditTest` (landlocked mode). Host process opened raw file and directory fds
without CLOEXEC before launching worker (inherited across bwrap/landlock_exec/java).

Observed:
- regular file fd (136): `FD:false:/proc/2/fd/136`, read `FD_READ_DENIED:... No such file or directory`
- directory fd (137): `FD:false:/proc/2/fd/137`

Classification: **PARTIAL**. Regular file + directory inherited fds not usable in tested case.
Not verified: socket fd identity/access, openat-based directory bypass attempt, exhaustive fd scan.

## Workstream E — Landlock policy audit (PARTIAL)

See `docs/M3_3I_LANDLOCK_POLICY_AUDIT.md`.
- ABI 11 detected (syscall). Rights handled: base FS + REFER(>=2) + TRUNCATE(>=3) + IOCTL_DEV(>=5).
- Not explicitly handled: ABI6+ fs rights / RESOLVE_UNIX naming; no Landlock network rules.
- Broad RO: /usr, classpath entries, Java home. RW: /tmp, /sandbox-work.
- Status: **PARTIAL** (enforced/deny-proven; not minimal/complete ABI coverage).

## Workstream F — safe cgroup OOM validation (NOT VERIFIED)

Not executed. M3.3g observed `memory.events max` delta under pressure but `oom=0, oomKill=0` and worker survived (JVM allocation failure path). A safe, isolated OOM-kill proof was not run to avoid host impact. Status: **NOT VERIFIED**.

## Workstream G — seccomp feasibility (NOT IMPLEMENTED)

No enforcing filter added. See `docs/PLUGIN_WORKER_SECCOMP_FEASIBILITY.md` (M3.3h). M3.3i confirms worker needs execve (Java/JVM), futex/clone/threading, mprotect/mmap/brk, open/read/write/close/stat/fcntl, pipe/epoll/eventfd, socketpair/unix only for host IPC model? (actual IPC is stdio pipes; no network sockets needed). A denylist would be weak; allowlist requires per-JDK/arch tracing and high breakage risk. Status: **FEASIBILITY ONLY / NOT IMPLEMENTED**.
