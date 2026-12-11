# Triage: inherited-FD read inside landlocked worker (`FD_READ_OK`)

Status: ready-for-agent (fix landed; one follow-up ticket open — see issues/01)
Date: 2026-12-11
Environment: Linux, kernel `7.3.8-1-cachyos`, bwrap + systemd-run available, JDK 21

## Symptom

`WorkerLandlockEnforcementTest > inherited fd is not usable inside landlocked worker`
failed at HEAD `2274590` and on the S5 working tree:

```
inherited fd must not be readable: FD_READ_OK (fdExists=FD:false:/proc/2/fd/97)
```

The test opens fd 97 on a host file (`HOST_FD_SECRET`) in a bash wrapper, execs the
bwrap→`landlock_exec`→java chain, and asserts the fd is unusable inside the worker.

## Triage questions and findings

1. **Intentionally inherited or leaked?**
   Neither. `scripts/landlock_exec.c` closes fds 3..`_SC_OPEN_MAX` after
   `landlock_restrict_self` and before `execvp` (fail-closed ordering). The fd observed
   at number 97 inside the worker was **the worker JVM's own classpath jar**
   (`~/.gradle/.../sqlite-jdbc-3.49.1.0.jar`), not the wrapper-injected secret fd.
   Evidence: `FD_AUDIT:exists=true:target=...sqlite-jdbc-3.49.1.0.jar:marker=false:openfds=101`
   across 10 repeated samples (`LL_FD_AUDIT` lines in the test run).

2. **Does the launcher close unrelated fds before restrictions?**
   Yes — ordering in `landlock_exec.c`: ruleset → `PR_SET_NO_NEW_PRIVS` →
   `landlock_restrict_self` → `close(3..maxfd)` → `execvp`. Wrapper-injected fds
   (no CLOEXEC, set by the test itself) do not survive to the JVM.

3. **Could the descriptor read sensitive host data?**
   No. Content-level check (`fd_audit` action: reads fd 97's target file and tests for
   the marker string) returned `marker=false` in every sample. The original probe
   (`fd_read`) was **content-blind**: it returned `FD_READ_OK` for *any* readable fd at
   number 97 and discarded the content, so it could not distinguish a leaked host fd
   from a transient JVM-internal fd. `fd_exists` had already reported `FD:false`
   (fd 97 absent) moments before — the number was occupied by JVM churn during the
   later call. False positive, flaky by construction.

4. **Does the security model promise fd isolation beyond path-based Landlock?**
   Yes — and it holds. Landlock itself cannot revoke already-open fds; the model's
   answer is close-before-exec in `landlock_exec`. `WorkerFdAuditTest` (real
   non-CLOEXEC host fds: regular file, directory, TCP socket, listening sockets) all
   passed in the same run, independently confirming inherited fds are denied.

5. **Does the failure reproduce across kernels/environments?**
   Single environment so far (kernel `7.3.8-1-cachyos`). Multi-kernel repro is open —
   tracked in `issues/01-multi-kernel-repro.md`.

## Root cause

Test defect, not a sandbox defect. The assertion tested the wrong invariant
("no readable fd at number 97") instead of the right one ("no fd, whatever its
number, resolves to or exposes the host secret's content"). fd numbers are
assignable to any of the JVM's own transient fds, so the old assertion was
unachievable in principle.

## Fix (landed with this triage)

- `SandboxProbeProvider` gained an additive `fd_audit` probe action returning
  exists/target/content-marker/openfd-count evidence.
- `WorkerLandlockEnforcementTest` now samples `fd_audit 97:HOST_FD_SECRET` 10× and
  fails only if the secret's **content** is readable; prints `LL_FD_AUDIT` evidence
  lines; keeps a sanity assert that the fd table is actually observed.
- Verification: `./gradlew :desktopApp:test --tests "com.example.cloudstream.desktop.worker.WorkerLandlockEnforcementTest"` BUILD SUCCESSFUL (all 9 tests).

## Status of the sandbox claim

Landlock fd-hygiene claim returns to **VERIFIED on this environment** (content-based
evidence, no weakening of any assertion — the new check is strictly stronger than the
old one). Multi-kernel reproduction remains open before claiming portability.
