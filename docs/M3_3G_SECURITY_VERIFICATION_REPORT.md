# M3.3g Security Verification Report (experimental)

Branch: `experiment/plugin-worker-m33`  
Baseline: `7029a94` (M3.3f smoke validation)  
Status: in progress (g1 complete, g2/g3 pending)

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

`WorkerLandlockEnforcementTest` (JUnit 5, Linux/bwrap/cc gated):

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

Regression suites also passing after g1 (see Commands).

### g1 Assessment

- Landlock-specific denial proven by bwrap-vs-landlock control (same bind mounted by bwrap, no Landlock rule => denied).
- New Java threads inherit restrictions (pre-exec Landlock; verified by thread tests).
- fd 3+ closed by helper before exec; injected inherited fd 97 not usable inside worker.
- Existing JVM fixture load/search still works under landlocked mode.

### g1 Gaps / not fully verified

- No proof for every ABI 11 access right individually; only exercised rights were tested.
- No TOCTOU/mount-race hardening beyond bwrap+Landlock model.
- No verification of Landlock network rules (not used; network handled by netns).
- JVM-internal thread creation beyond Java Thread API not specially tested (expected inherited).
- Landlock allows `/tmp`/`/sandbox-*` broadly as configured; policy minimization not audited.
- No seccomp.

## M3.3g2 — Cgroup resource enforcement

PENDING.

## M3.3g3 — Network isolation

PENDING.

## Commands run (g1)

- `python3 scripts/landlock_probe.py` => `{"supported": true, "abi": 11}`
- `./gradlew :desktopApp:test --tests WorkerLandlockEnforcementTest` => BUILD SUCCESSFUL
- `./gradlew :plugin-worker:test :desktopApp:test --tests WorkerProcessManagerTest --tests WorkerPluginExecutionTest --tests WorkerSandboxLinuxTest --tests WorkerSecurityValidationTest --tests WorkerLandlockEnforcementTest --tests DexCompatibilityAdapterTest` => BUILD SUCCESSFUL
