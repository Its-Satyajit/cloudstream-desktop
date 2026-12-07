# M3.3g Security Verification Report (experimental)

Branch: `experiment/plugin-worker-m33`  
Baseline: `7029a94` (M3.3f smoke validation)  
Status: g1+g2 complete, g3 pending

## Environment (re-probed)

- OS/kernel: CachyOS Linux, `7.3.7-2-cachyos`
- Bubblewrap: `bubblewrap 0.13.1` (`/usr/bin/bwrap`)
- Landlock: `scripts/landlock_probe.py` => `{"supported": true, "abi": 11}`
- cgroups: `cgroup2fs`
- systemd: `systemd 262 (262.2-1-arch)`, user scope available

## M3.3g1 — Landlock enforcement

### Implementation inspection (confirmed)

- `LinuxLandlockWorkerLauncher` compiles `scripts/landlock_exec.c` (fail-closed), places helper in sandbox work bind, and replaces the Java argv tail with `landlock_exec --ro/--rw ... -- <java ...>`.
- Helper order: parse args -> `landlock_create_ruleset()` -> add path rules -> `prctl(PR_SET_NO_NEW_PRIVS)` -> `landlock_restrict_self()` -> close fds `3..SC_OPEN_MAX` -> `execvp(java)`.
- JVM cannot start before successful restrict_self/exec path; on any failure helper exits non-zero and worker startup fails.

### Tests (actual)

`WorkerLandlockEnforcementTest` (JUnit 5, Linux/bwrap/cc gated): **8 tests, all PASS**.

| Test | Result | Evidence |
|---|---|---|
| bwrap control: extra bind visible without Landlock | PASS | read/write succeeded in `LINUX_BUBBLEWRAP_SANDBOXED` with extra bind |
| Landlock denies read of bwrap-visible sentinel | PASS | `READ_DENIED:AccessDeniedException:*` for sentinel bind-mounted by bwrap but not granted Landlock rule |
| Landlock denies write/create/delete in bwrap-writable bind without Landlock rw rule | PASS | write/create/delete denied; host files unchanged |
| Landlock allows approved reads and workspace writes | PASS | staged jar read OK; `/tmp` and `/sandbox-work` writes OK; worker responded (`PID:*`) |
| Landlock denies modification of staged plugin artifact | PASS | write/delete denied; host jar unchanged |
| Landlock restrictions apply to new Java threads and concurrent threads | PASS | main/dispatcher denied; new Java thread denied; 4 concurrent threads all denied |
| Landlock denies plugin-thread write to protected writable bind | PASS | thread write denied; host file unchanged |
| inherited fd not usable inside landlocked worker | PASS | wrapper injected host fd 97 before bwrap; worker reported `FD:false:null` / `FD_READ_DENIED:*` (fd closed/not host secret) |

### g1 Assessment

- Landlock-specific denial proven by bwrap-vs-landlock control.
- New Java threads inherit restrictions (pre-exec Landlock; verified by thread tests).
- fd 3+ closed by helper before exec; injected inherited fd 97 not usable inside worker.
- Existing JVM fixture load/search still works under landlocked mode.

### g1 Gaps / not fully verified

- No proof for every ABI 11 access right individually; only exercised rights were tested.
- No TOCTOU/mount-race hardening beyond bwrap+Landlock model.
- No verification of Landlock network rules (not used; network handled by netns).
- Landlock allows `/tmp`/`/sandbox-*` broadly as configured; policy minimization not audited.
- No seccomp.

## M3.3g2 — Cgroup resource enforcement

### Implementation inspection

- `SystemdResourceLimitedLauncher` wraps bwrap command in `systemd-run --user --scope --quiet --collect -p MemoryMax=... -p TasksMax=... -p CPUQuota=... -- <bwrap cmd>`.
- Fail-closed probe runs `systemd-run --user --scope -p MemoryMax=64M -p TasksMax=20 /usr/bin/true`.
- No silent fallback.

### Tests (actual)

`WorkerCgroupResourceTest` (JUnit 5, Linux/bwrap/systemd/cgroup2 gated): **5 tests, all PASS**.

| Test | Result | Evidence |
|---|---|---|
| resource-limited worker runs in cgroup with configured limits | PASS | worker host PID mapped to transient scope cgroup; `memory.max=268435456` (~256M), `pids.max=120`, `cpu.max=50000 100000` (~50%) |
| memory limit produces cgroup evidence | PASS | cgroup `memory.max=167772160` (160M); background allocation (512M requested, Xmx512m so JVM heap not limiting) produced `memory.events max` delta +1168, `oom=0 oomKill=0`, worker stayed alive; kernel memory.max enforcement observed via `max` events |
| cpu quota is configured and cpu stat is accounted | PASS | `cpu.max=50000 100000`; `usage_usec` delta +1,810,406; `throttled_usec` delta +5,456,673; `nr_throttled` delta +36 |
| tasks limit is configured and thread creation is bounded | PASS (bounded, partial evidence) | `pids.max=80` configured; baseline pids.current=21; spawning 150 threads caused worker failure (`WorkerProcessException: Worker communication failed`); pids.events after unavailable because scope/cgroup was gone after crash. Confirms limit configured + bounded behavior; does NOT provide clean `pids.events max` increment evidence |
| systemd scope is cleaned up after normal shutdown | PASS | transient scope cgroup existed during run and was absent after normal shutdown |

### g2 Assessment

- cgroup v2 limits are actually applied (memory.max/cpu.max/pids.max observed in worker scope).
- CPU throttling demonstrated by `cpu.stat` throttled_usec/nr_throttled deltas.
- Memory kernel enforcement demonstrated by `memory.events max` counter increase.
- Normal scope cleanup demonstrated.

### g2 Gaps / not fully verified

- Memory test proved cgroup `max` events, not an OOM-kill event (`oom_kill` remained 0). Strong enforcement evidence but not kill-path evidence.
- Tasks/pids limit produced bounded failure but not a clean captured `pids.events max` increment (scope disappeared after worker crash).
- No scope-cleanup verification for crash/handshake-timeout/request-timeout/host-shutdown/forceful termination/repeated create-shutdown.
- No CPU measurement under sustained contention beyond one 1.5s burn sample.
- No proof of exact JVM vs native memory accounting split.

## M3.3g3 — Network isolation

PENDING.

## Commands run

- `python3 scripts/landlock_probe.py` => `{"supported": true, "abi": 11}`
- `./gradlew :desktopApp:test --tests WorkerLandlockEnforcementTest` => BUILD SUCCESSFUL
- `./gradlew :plugin-worker:test :desktopApp:test --tests WorkerProcessManagerTest --tests WorkerPluginExecutionTest --tests WorkerSandboxLinuxTest --tests WorkerSecurityValidationTest --tests WorkerLandlockEnforcementTest --tests DexCompatibilityAdapterTest` => BUILD SUCCESSFUL (g1 regression)
- `./gradlew :desktopApp:test --tests WorkerCgroupResourceTest` => BUILD SUCCESSFUL
