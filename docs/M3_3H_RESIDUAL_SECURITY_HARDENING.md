# M3.3h — Residual Linux Sandbox Security Hardening (experimental)

Branch: `experiment/plugin-worker-m33` (not merged). Baseline: M3.3g `67833d8`.

## Scope
Close M3.3g evidence gaps: cgroup memory/task evidence, scope cleanup, FD audit, Landlock policy audit, IPv6 LAN, Seccomp feasibility. No new sandbox features, no proxy mode, no DEX/WebView, no community extension execution.

## Environment (re-probed)
- Linux `7.3.7-2-cachyos` x86_64, CachyOS
- bubblewrap `0.13.1`
- Landlock ABI probe: `{"supported": true, "abi": 11}` (`scripts/landlock_probe.py`)
- cgroup2fs, systemd user `262 (262.2-1-arch)`, uid 1000
- unprivileged user namespaces enabled (prior probe)
- IPv6 global address on host: none observed (`ip -6 addr show scope global` empty)

## Workstream A — Cgroup memory enforcement
**Evidence (M3.3g, retained):** systemd scope with `MemoryMax=160M` (test), JVM `-Xmx512m`, background 512M allocation (`alloc_mb_bg`). `memory.events` `max` counter delta +1168 observed; `oom=0`, `oom_kill=0`; worker stayed alive. Proves kernel memory.max pressure/limit accounting was hit.
**Not verified:** actual `oom` / `oom_kill` cgroup event, worker termination by cgroup OOM killer, host survival during OOM-kill path. A controlled OOM-kill test is disruptive/risky in this environment and was not executed (no safe gated harness added in this pass). Java heap OOM is not used as cgroup evidence.

## Workstream B — Process/task-limit enforcement
**What was understood:** M3.3g/M3.3h test showed worker IPC corruption under thread pressure (`Invalid frame size: 1529949...`), not a clean pids.max denial response. Sampling (M3.3h) observed pids.current climbing (21→82/112) under configured `pids.max` (90/120), but **`pids.events max` did NOT increment** before failure and cgroup disappeared after worker broke. Therefore kernel pids.max-hit is **NOT proven**; failure is consistent with JVM/native thread-creation/resource pressure causing worker/protocol corruption, not a demonstrated cgroup `pids.max` event.
**Fixes made:** probe `spawn_threads_hold` now ramps slowly, holds threads, reports failures; test polls `pids.current`/`pids.events` while workload runs and records samples. Test asserts observed pressure/evidence honestly and prints NOTE when max event is absent or IPC corrupts.
**Not verified:** `pids.events max` increment, clean bounded thread-creation denial handled by worker protocol, scope survival for post-failure counter read.

## Workstream C — systemd scope lifecycle
**Verified:** normal shutdown cleans transient scope (cgroup absent after shutdown). Forced worker kill (`kill -9` host pid) + manager shutdown cleans scope (M3.3h test).
**Not verified:** handshake timeout, request timeout, worker init failure, host shutdown, repeated worker launches/shutdown accumulation, all descendant kill on every failure path. `--collect` is not treated as proof.

## Workstream D — Inherited file descriptors
**Verified (partial):** injected host fd 97 (regular file) was not usable inside landlocked worker (`FD:false:null` / `FD_READ_DENIED`), while stdin/stdout/stderr IPC remained functional (M3.3g test).
**Not verified:** directory fd, socket fd, identity-based audit across exec chain, exhaustive descriptor inventory. No native injector added in this pass.

## Workstream E — Landlock policy audit (ABI 11)
Source: `scripts/landlock_exec.c` (pre-exec helper). Probe: ABI 11.

| Right | Handled | Policy |
|---|---:|---|
| READ_FILE/READ_DIR/EXECUTE | yes | allowed on RO/RW paths |
| WRITE_FILE | yes | RW paths only |
| REMOVE_DIR/REMOVE_FILE | yes | RW paths only |
| MAKE_CHAR/DIR/REG/SOCK/FIFO/BLOCK/SYM | yes | RW paths only |
| REFER | yes (ABI>=2) | RW paths only |
| TRUNCATE | yes (ABI>=3) | RW paths only |
| IOCTL_DEV | yes (ABI>=5) | RW paths only |
| RESOLVE_UNIX | no (not in helper) | not explicitly handled |

**Notes:** helper applies no_new_privs then `landlock_restrict_self()`, closes fds 3..SC_OPEN_MAX, then execs Java. Rules are path-based allows; non-allowed handled rights are denied by default. Policy is not minimal: `/usr` read/exec, `/tmp`, `/sandbox-home`, `/sandbox-work` writable; classpath/java-home real paths allowed; extra test binds intentionally not given Landlock rules. Network access rights are not Landlock-managed here (netns used). No per-right denial tests beyond matrix.

## Workstream F — IPv6 LAN isolation
**Environment:** no non-loopback global IPv6 address observed; veth/ULA test topology not created (would require privileged net setup not performed).
**Status:** UNVERIFIED. External IPv6 literal and loopback IPv6 were denied by netns (M3.3g).

## Workstream G — Seccomp feasibility
See `docs/PLUGIN_WORKER_SECCOMP_FEASIBILITY.md`. Assessment only; no filter installed.

## Profile status (evidence-based)
- `LINUX_BUBBLEWRAP_SANDBOXED`: verified baseline (M3.3c/g).
- `LINUX_BUBBLEWRAP_LANDLOCKED`: partially verified (fs deny/thread/fd-97/injected proof; not minimal/audited/exhaustive).
- `LINUX_BUBBLEWRAP_RESOURCE_LIMITED`: partially verified (memory.max pressure+CPU throttling+scope normal/forced-kill cleanup; OOM-kill and pids.max event not proven).
- `LINUX_BUBBLEWRAP_HARDENED`: **NOT VERIFIED**.

## Remaining gaps
- OOM-kill (`oom`,`oom_kill`) not demonstrated.
- pids.max event not demonstrated; worker IPC corruption under thread pressure unresolved.
- Scope cleanup for timeout/init-failure/host-shutdown/repeated cycles not verified.
- FD audit incomplete (dir/socket/identity/exhaustive).
- Landlock policy not minimized; RESOLVE_UNIX/other ABI rights not evaluated; no seccomp.
- IPv6 LAN not verified.
