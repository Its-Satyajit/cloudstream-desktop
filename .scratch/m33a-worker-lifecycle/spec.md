# M3.3a — Worker Architecture and Process Lifecycle

Status: ready-for-agent (user-provided spec)

## Goal
Prove CloudStream Desktop can launch, communicate with, monitor and terminate a separate JVM worker process. Process-separation groundwork only; NOT security sandboxing.

## Scope
- Architecture/docs for host-worker split and IPC protocol
- Worker main entry point (stdin/stdout JSON frames, stderr logs only)
- Host WorkerProcessManager (launch, handshake, state, timeout, cleanup)
- Lifecycle/failure integration tests with real separate JVM process

## Out of scope
Bubblewrap/Landlock/seccomp/AppContainer, remote install/auto execution/arbitrary third-party loading, DEX conversion in worker, Android compat shims, WebView backend, full playback integration, UI claiming secure sandboxing.

## Acceptance
- Host launches separate JVM worker
- HELLO handshake + protocol version validation
- Stdout/stderr separated (no banners on stdout)
- Structured errors for unsupported ops / malformed requests
- Crash/timeout/unexpected exit detected; bounded termination escalation
- No orphan processes after tests/host shutdown
- Existing M3.1/M3.2 tests preserved; build passes
