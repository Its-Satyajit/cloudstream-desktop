# Plugin Worker Security Design (Investigation)

Status: design investigation (M3.2). Not implemented.

## Problem

Converted/loaded extension code runs in-process via `URLClassLoader`. This provides classloading isolation only, **not a security sandbox**. Extension code can access filesystem, network, environment, process APIs, reflection, and host JVM state subject to normal Java permissions.

M3.1 preflight is a compatibility filter, not a safety proof. It cannot detect malicious logic, obfuscated/runtime-computed API use, or data exfiltration.

## Requirements for future production execution

- Execute untrusted/community plugin code in a separate OS-restricted worker process.
- Host controls lifecycle, timeouts, and crash recovery.
- Narrow IPC surface (structured requests/responses only; no arbitrary object graph).
- Deny-by-default filesystem/network/environment access; grant minimal explicit capabilities.
- No `URLClassLoader`-only trust boundary.
- No Java `SecurityManager` dependency (deprecated/removed direction).

## Recommended architecture

### 1. Host/worker split

- **Host (trusted):** UI, settings, repository metadata, download verification, preflight/conversion cache, policy decisions.
- **Worker (untrusted):** loads converted/approved plugin artifact and executes provider operations.
- One worker process per plugin load session (or small pool) with restart on crash/hang.

### 2. IPC

- Transport: stdin/stdout pipes or localhost Unix domain socket/named pipe; no public network listener.
- Protocol: framed JSON (or protobuf) request/response with request id, timeout, and max message size.
- Operations exposed: `init`, `getMainPage`, `search`, `load`, `loadLinks`, `health`, `shutdown`.
- Host validates all inputs/outputs and enforces per-call timeout.
- No shared classpath/object references between host and worker.

### 3. Artifact handling

- Host performs download checksum verification, preflight, conversion, and cache validation.
- Worker receives only an approved artifact path and minimal config.
- Worker never fetches remote extensions by itself in production mode.

### 4. OS restrictions (cross-platform)

| Control | Linux | Windows | Notes |
|---|---|---|---|
| Process isolation | separate process + seccomp/landlock/bwrap/nsjail where available | separate Job Object/AppContainer/Low IL where practical | Must degrade safely (disable feature) if required isolation unavailable |
| Filesystem | mount namespace/chroot or landlock allowlist; read-only artifact dir | restricted token + ACL-limited working dir | No home/env/profile access |
| Network | deny by default; optional host-mediated proxy for allowed domains | firewall rule/job restrictions / host-mediated proxy | Prefer host-mediated HTTP for plugin requests |
| Env vars | minimal allowlist | minimal allowlist | No tokens/secrets |
| CPU/memory/time | cgroups/rlimits + wall-clock timeout | Job Object limits + timeout | Kill on exceed |
| Crash isolation | worker exit => host marks plugin failed | same | Host remains alive |

Practical first step: separate JVM process with strict timeouts, minimal env, no inherited secrets, dedicated working dir, host-mediated network policy hooks, and crash isolation. Then add OS-specific hardening (Linux landlock/seccomp/bwrap profile; Windows Job Object/AppContainer) behind capability checks.

### 5. Lifecycle

- Start worker on demand.
- Health check before first request.
- Per-request deadline; kill/restart on timeout.
- Structured error taxonomy: preflight rejected / conversion failed / worker start failed / timeout / crash / protocol error / provider error.
- Audit log: plugin id/hash, converter id/version, decision, exit reason.

## What not to do

- Do not use URLClassLoader as a security boundary.
- Do not use Java SecurityManager.
- Do not claim preflight makes code safe.
- Do not auto-run downloaded/untrusted extensions.
- Do not expose host filesystem/network credentials to worker.

## M3.2 decision

No worker process implemented in M3.2. This document captures required design for any future production/community execution path.
