# M3.3b — Controlled JVM Plugin Execution Inside Worker

## Status

Experimental M3.3b slice on branch `experiment/plugin-worker-m33` (on top of M3.3a `281ff6d`).

This milestone proves **actual JVM plugin execution across the host/worker IPC boundary** using a controlled local test fixture.

It does **not** implement OS sandboxing and does **not** authorize untrusted/community extension execution.

## What was proven

- Host launches a separate JVM worker process (real PID, not host PID).
- Worker performs HELLO/HELLO_OK handshake.
- Host stages a controlled local JVM plugin fixture JAR into a dedicated temp directory (canonical path, regular file, no symlink, size limit, SHA-256 recorded).
- Host sends `LOAD_EXTENSION` for the staged fixture path.
- Worker validates artifact path against an explicit fixture root (test-harness-enabled only), loads plugin via existing `JvmPluginLoader`, initializes plugin, and returns real provider metadata.
- `LIST_PROVIDERS` returns real registered provider metadata from worker.
- `SEARCH` executes inside the worker process and returns actual provider results over IPC.
- Test proves execution happened in worker PID (result includes worker PID; differs from host PID).
- Invalid paths / outside-root paths / symlink escapes are rejected.
- Invalid fixture / plugin init failure is reported as structured error.
- Worker crash during operation is detected by host.
- Worker shutdown releases loaded plugin resources (classloader close/beforeUnload) and cleans provider registrations.
- Temporary staged artifacts are cleaned up by host stager.

## Architecture decisions

### Reuse of existing loader (no duplication)

- Moved `JvmPluginLoader`, `LoadedPlugin`, `PluginLoadResult`, `PluginManager` from `desktopApp` package to `:plugin-worker` (`com.example.cloudstream.worker.runtime`).
- `desktopApp` now imports these classes from `plugin-worker` (desktopApp already depends on plugin-worker).
- `:plugin-worker` does **not** depend on `:desktopApp`.
- No circular Gradle dependency introduced.
- Existing in-process JVM plugin loading path preserved (same loader code, moved module/package).

### Controlled artifact handoff

- Host stager (`WorkerArtifactStager`) stages only `.jar` fixtures into a dedicated temp root.
- Validates: exists, regular file, no symlink, absolute/canonical normalized path, size bound (32 MiB), SHA-256 recorded.
- Worker enforces fixture-root boundary again (`--fixture-root` must be explicitly configured by test harness/process launcher).
- Worker rejects non-absolute paths, outside-root paths, symlinks, non-jar, missing/oversized files.
- These are **input validation controls only**, not OS isolation.

### Worker execution model

- WorkerApp remains synchronous (one request at a time).
- `LOAD_EXTENSION` loads fixture and registers providers in worker process.
- `LIST_PROVIDERS` returns registered provider descriptors.
- `SEARCH` executes provider search (`runBlocking`) and maps `SearchResponse` to serializable DTOs.
- `GET_MAIN_PAGE` / `LOAD_DETAILS` / `LOAD_LINKS` remain `NOT_IMPLEMENTED`.
- `CANCEL` is not genuinely supported in the synchronous model (returns structured `NOT_IMPLEMENTED`).

### Stdout/stderr hygiene

- Worker reserves real stdout for protocol frames.
- `System.out` is redirected to stderr in `WorkerMain` to prevent library/plugin `println`/Log output from corrupting IPC.
- Diagnostics remain on stderr.

## Module dependency changes

- `desktopApp/build.gradle.kts`: already depended on `:plugin-worker` (M3.3a); no new module added.
- `:plugin-worker`: still depends on `:library`, `:shared`, serialization, coroutines. No Compose/Desktop dependency.

## Supported operations (M3.3b)

- `HELLO` / `HELLO_OK`
- `LOAD_EXTENSION` (controlled fixture root only)
- `LIST_PROVIDERS`
- `SEARCH`
- `SHUTDOWN` / `SHUTDOWN_OK`
- Structured `ERROR` for invalid/unsupported/failure cases

Unsupported (explicit):

- `GET_MAIN_PAGE`, `LOAD_DETAILS`, `LOAD_LINKS`
- Real cancellation of in-flight operation
- DEX conversion/loading in worker
- Remote/community extension loading
- Sandbox/OS isolation

## Known limitations

- No OS sandbox: worker runs under same OS user with normal filesystem/network/environment access.
- No genuine mid-operation cancellation (synchronous dispatcher; cannot read CANCEL while blocked).
- Provider model mapping is minimal (search results only).
- No DEX adapter integration in worker.
- No production UI wiring / no default enablement.
- No signature verification/trust policy for artifacts.
- Global `APIHolder` registration is process-local and cleaned best-effort on shutdown.

## Recommendation for M3.3c

Implement Linux OS-level isolation for the worker process (bubblewrap minimum viable profile): isolated temp/work dirs, read-only system/runtime mounts as needed, no home access, no inherited secrets, restricted network policy, bounded resource limits, and explicit mount only for staged approved artifact/cache dirs. Keep extension loading disabled by default and limited to controlled fixtures until policy is proven. Also move to an async dispatcher only if true cancellation is required.