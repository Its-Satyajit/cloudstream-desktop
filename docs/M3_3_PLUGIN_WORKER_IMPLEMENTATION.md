# M3.3 Plugin Worker Implementation (Process Lifecycle)

## Status

Experimental M3.3a slice on branch `experiment/plugin-worker-m33`.

This document describes the **host/worker process lifecycle skeleton** implemented for M3.3a. It proves a separate JVM worker process can be launched, handshaked, monitored, and terminated.

It does **not** claim security sandboxing.

## Current Implementation (M3.3a)

Implemented:

- `:plugin-worker` shared protocol DTOs and versioned framing (`WorkerProtocol.kt`, `WorkerFraming.kt`).
- Length-prefixed JSON IPC over stdin/stdout with 4 MiB frame cap.
- Worker entry point (`WorkerMain.kt`) and in-process dispatch (`WorkerApp`).
- Host process manager (`desktopApp/.../worker/WorkerProcessManager.kt`).
- Real-process lifecycle/failure integration tests (`WorkerProcessManagerTest`).

Not implemented in M3.3a:

- Loading real extensions inside worker.
- DEX conversion inside worker.
- Provider invocation over IPC (search/details/links/main page return `NOT_IMPLEMENTED`).
- Any OS sandbox (Bubblewrap/Landlock/seccomp/AppContainer).
- Desktop UI wiring.

## Host/Worker Responsibilities

### Host (desktop app)

`WorkerProcessManager` (desktop host-owned) is responsible for:

- Resolving the Java executable explicitly (`WorkerLaunchConfig.javaCommand`, default from current JVM command / `java.home`).
- Launching worker with `ProcessBuilder` using **separate argv arguments** (no shell string interpolation).
- Owning stdin/stdout/stderr pipes.
- Draining stderr concurrently (bounded buffer) to prevent deadlocks.
- Performing HELLO handshake and validating protocol version.
- Tracking lifecycle state and worker identity (pid/version).
- Sending requests and correlating request IDs.
- Enforcing handshake/request/shutdown timeouts.
- Detecting unexpected process exit / malformed responses.
- Terminating unresponsive processes (graceful shutdown request, wait, destroy, destroyForcibly as needed).
- Cleaning up streams/process handles.

### Worker (`:plugin-worker`)

`WorkerMain` / `WorkerApp` is responsible for:

- Reading framed requests from stdin.
- Writing framed responses to stdout only.
- Writing diagnostics/logs to stderr only.
- Validating HELLO as first frame and responding with `HELLO_OK`.
- Handling `SHUTDOWN` with `SHUTDOWN_OK` and clean exit.
- Returning structured `ERROR` for unsupported operations (`NOT_IMPLEMENTED`, non-fatal).
- Returning structured `ERROR` for malformed/invalid requests.
- Maintaining simple lifecycle state (`NOT_STARTED`, `STARTING`, `RUNNING`, `STOPPING`, `TERMINATED`, `FAILED`).

## Module / Dependency Structure

- `:plugin-worker`
  - Depends on `:library`, `:shared`, kotlinx-serialization-json, coroutines-core.
  - Contains protocol + framing + worker main/dispatcher.
  - Does **not** depend on Compose/Desktop UI.
- `:desktopApp`
  - Depends on `:plugin-worker` for protocol/host-manager shared types.
  - Owns `WorkerProcessManager` (host process lifecycle).
  - Does not expose a UI claim of sandboxing.

Dependency direction is intentional: host may depend on worker protocol; worker must not depend on Compose desktop host.

## Existing Plugin Architecture (Inspection Summary)

Current desktop plugin loading is in-process:

- `desktopApp/.../plugins/JvmPluginLoader.kt`
  - Discovers `.jar/.cs3/.zip` plugin packages.
  - Reads `manifest.json` (or sidecar manifest for published jars).
  - Rejects `.cs3/.zip` DEX packages with ADR-0012 message.
  - Loads JVM jar with `URLClassLoader(parent = BasePlugin.classloader)`.
  - Instantiates `BasePlugin`, sets `filename`, calls `load()`.
- `desktopApp/.../plugins/PluginManager.kt`
  - Small wrapper that keeps `PluginLoadResult`s and closes loaded plugins.
- `library` CloudStream API
  - `BasePlugin.registerMainAPI()` registers providers into global `APIHolder` registries.
  - Provider execution and models (`MainAPI`, `SearchResponse`, `LoadResponse`, `ExtractorLink`, etc.) are rich object graphs and are not directly IPC-serializable.
  - Networking/logging/cancellation are currently tied to in-process runtime assumptions.

Implication for M3.3+: worker integration must introduce explicit serializable DTOs/mappers and a request/response execution boundary; it cannot safely pass live provider objects across process boundaries.

## Process Launch Strategy

`WorkerProcessManager` builds a command like:

```text
<javaCommand> <jvmArgs...> -cp <classpath...> <mainClass> <programArgs...>
```

Properties:

- Java executable is explicit/configurable (no shell lookup string).
- Arguments are passed as `ProcessBuilder` argv entries.
- Classpath is passed as explicit entries joined by the host.
- stdout is reserved for protocol frames; stderr is drained separately.

Current prototype test/runtime uses the host test/runtime classpath and `com.example.cloudstream.worker.WorkerMainKt`.

## Worker Lifecycle

States:

- `NOT_STARTED` -> `STARTING` -> `RUNNING` -> `STOPPING` -> `TERMINATED`
- Any fatal launch/handshake/protocol/runtime failure transitions to `FAILED`.

Handshake:

1. Host starts process.
2. Host sends `HELLO`.
3. Worker validates and returns `HELLO_OK` with worker pid/version.
4. Host validates protocol version and marks worker `RUNNING`.

Shutdown:

1. Host sends `SHUTDOWN` (best effort).
2. Worker responds `SHUTDOWN_OK` and exits.
3. Host waits for bounded timeout.
4. If timeout expires: `destroy()`, wait briefly, then `destroyForcibly()` if still alive.
5. Host closes streams and clears process references.

## Error Handling

Worker-side:

- Unsupported operations: `ERROR` (`NOT_IMPLEMENTED`, `fatal=false`).
- Invalid request type/sequence: `ERROR` (`PROTOCOL_ERROR`/`INVALID_REQUEST`).
- Framing/decode/read errors: logs to stderr, best-effort fatal `ERROR`, exits non-zero.

Host-side:

- Launch failure (bad java command/classpath): `FAILED` + exception.
- Handshake timeout / EOF / malformed / incompatible version: `FAILED` + terminate/cleanup.
- Request timeout: `FAILED` + terminate/cleanup.
- Unexpected exit: surfaced as communication failure; manager marks `FAILED`.

## Security Limitations (M3.3a)

- Separate JVM process is **not** a security sandbox.
- No filesystem isolation is enforced by this code.
- No network isolation is enforced by this code.
- No seccomp/Landlock/AppContainer/Win32 sandbox is applied.
- `URLClassLoader` remains unsuitable as a security boundary.
- This milestone does not permit untrusted extension execution.

## Deferred Integration Work

- Define/implement real extension-load request path in worker (controlled, test-only first).
- Map CloudStream provider models to serializable IPC DTOs.
- Add request cancellation semantics beyond protocol placeholder.
- Add worker health/heartbeat and structured diagnostics events.
- Integrate DEX conversion execution into worker only after controlled pipeline is proven.
- Add Linux sandbox launcher (bubblewrap) around worker process.
- Add crash containment/restart policy and UI status reporting.

## M3.3b update (controlled JVM plugin execution)

Implemented on top of M3.3a:

- Moved reusable JVM loader classes (`JvmPluginLoader`, `LoadedPlugin`, `PluginLoadResult`, `PluginManager`) to `:plugin-worker` (`com.example.cloudstream.worker.runtime`) to avoid duplication and keep worker independent of `:desktopApp`.
- `WorkerMain` accepts explicit `--fixture-root` (test harness only) and redirects `System.out` to stderr to protect protocol stdout.
- `WorkerApp` supports controlled `LOAD_EXTENSION` (fixture-root validated), `LIST_PROVIDERS`, and `SEARCH` (real provider execution in worker process). `GET_MAIN_PAGE`/`LOAD_DETAILS`/`LOAD_LINKS` remain `NOT_IMPLEMENTED`; `CANCEL` returns `NOT_IMPLEMENTED` in synchronous model.
- Host adds typed `loadExtension`/`listProviders`/`search` methods and `WorkerArtifactStager` (canonical/regular/no-symlink/size/SHA-256 staging + cleanup).
- Real-process tests prove fixture load, provider metadata, actual search results, worker-PID execution, invalid path/symlink rejection, init failure reporting, crash detection, shutdown cleanup, and temp cleanup.

Still not implemented:

- OS sandbox / security isolation.
- Genuine mid-operation cancellation.
- DEX conversion in worker.
- Untrusted/community extension loading.

## M3.3c update (Linux bubblewrap sandbox)

- Added `WorkerExecutionMode` (`UNSANDBOXED_DEVELOPMENT_TEST`, `LINUX_BUBBLEWRAP_SANDBOXED`) and `WorkerSandboxLauncher`.
- `LinuxBubblewrapWorkerLauncher` (Linux) constructs bwrap command with explicit argv, fail-closed bwrap/version/namespace probes, clear env, namespace isolation, read-only runtime/classpath/staged-artifact mounts, sandbox-only writable dirs.
- `WorkerProcessManager` can launch via launcher and records `sandboxProfile`; secure mode fails closed.
- Real Linux tests verify sandboxed launch+handshake+fixture load+search, host sentinel not created, read-only mount write denied, staged artifact read-only, loopback network denied, IPC works, missing bwrap / probe failure fail closed.
- Landlock/Seccomp not enforced in this milestone (Landlock ABI unavailable on test system; seccomp JVM filter deferred).
