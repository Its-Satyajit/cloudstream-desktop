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

M3.3a implements a **process-lifecycle skeleton** (separate JVM worker launch/handshake/timeout/shutdown/crash detection) for controlled development/testing only. This is **process separation, not security isolation**. No OS sandbox, no filesystem/network restriction, and no untrusted extension execution is provided by M3.3a. See `docs/M3_3_PLUGIN_WORKER_IMPLEMENTATION.md` and `docs/PLUGIN_WORKER_IPC_PROTOCOL.md`.

## M3.3a status (implemented skeleton)

Implemented (process separation groundwork only):

- Separate JVM worker process launched by host (`ProcessBuilder`, explicit java command, argv args).
- Versioned length-prefixed JSON IPC over stdin/stdout; stderr reserved for diagnostics.
- HELLO/HELLO_OK handshake and protocol version validation.
- Structured `ERROR` responses for unsupported/malformed requests.
- Host-side timeouts, crash/exit detection, bounded stderr capture, and bounded termination escalation.
- Real-process integration tests.

Still missing (required before any untrusted/community execution claim):

- OS sandbox enforcement (Linux bubblewrap/landlock/seccomp, Windows AppContainer/Job restrictions, macOS equivalent where feasible).
- Filesystem/network/environment isolation policy and enforcement.
- Host-mediated capability model for network/storage.
- Minimal worker runtime (no unnecessary secrets/env/home access).
- Signed/verified artifact flow and policy enforcement.
- Real extension/provider execution boundary with strict serializable DTO mapping and cancellation.

Classification:

- **Process separation**: implemented in M3.3a skeleton.
- **Security isolation/sandboxing**: not implemented.

## M3.3b status (controlled execution, still no sandbox)

Implemented (controlled test-fixture execution only):

- Real JVM plugin fixture loaded and executed inside worker process over IPC.
- Host stages fixture to temp dir (canonical/regular/no-symlink/size/SHA-256 checks); worker validates explicit fixture root.
- Structured failures for invalid artifact/path/symlink/init failure/provider failure.
- Worker redirects `System.out` to stderr to keep stdout protocol-only.

Still not security isolation:

- Worker runs as same OS user with normal filesystem/network/environment access unless externally restricted.
- Fixture-root/path checks are input validation, not a sandbox.
- No OS sandbox (bubblewrap/landlock/seccomp/AppContainer/job object).
- No untrusted/community plugin execution path.
- No DEX-in-worker execution.
- No genuine cancellation for in-flight operations (synchronous dispatcher).

## M3.3c status (Linux bubblewrap sandbox, partial)

Implemented/validated on CachyOS Linux 7.3.7 + bubblewrap 0.13.1:
- `LinuxBubblewrapWorkerLauncher` builds bwrap argv (no shell), fail-closed probes.
- Namespaces: user/mount/pid/ipc/uts/net; `--die-with-parent --new-session --disable-userns`.
- Clean env allowlist; no inherited secrets.
- Minimal mounts: /usr ro (+ usr-merge symlinks), /proc, /dev, sandbox tmpfs/home/tmp/work, read-only classpath entries, read-only staged fixture root. No host home/run/user/docker socket mount.
- Network disabled by `--unshare-net`; loopback connect denied in test; IPC stdio still works.
- Secure mode never silently downgrades to unsandboxed.

Not enforced/available:
- Landlock not available here (`/sys/kernel/security/landlock/abi_version` missing).
- Seccomp filter not implemented for JVM.
- No network mediation/proxy (no-network only).
- No cgroup/resource limits, no signed/trusted artifact policy, no DEX conversion isolation.

## M3.3d status (hardening reassessment)

- Landlock: previous file-based detection was incorrect. Syscall probe (`landlock_create_ruleset(..., LANDLOCK_CREATE_RULESET_VERSION)`) reports **ABI 11 supported** on CachyOS Linux 7.3.7. Pre-exec helper prototype added (`scripts/landlock_exec.c`); **not wired/enforced in default runtime**.
- Cgroups v2/systemd: cgroup2 present; user controllers include cpu/io/memory/pids; `systemd-run --user --scope` resource props probe OK. `SystemdResourceLimitedLauncher` added (fail-closed probe). Full exhaustion-enforcement tests still limited.
- Network: deny-all `--unshare-net` remains; loopback isolation verified earlier; broader LAN/external/DNS/IPv6 matrix not fully automated.
- Seccomp: deferred.

## M3.3g1 (Landlock verification)

- Landlock pre-exec enforcement verified by integration tests (bwrap-vs-landlock control, thread inheritance, fd closure).
- Status: LINUX_BUBBLEWRAP_LANDLOCKED = SMOKE_TESTED/partially verified; not hardened.

## M3.3g2 (Cgroup verification)

- `LINUX_BUBBLEWRAP_RESOURCE_LIMITED` verified at integration-test level for configured limits, CPU throttling accounting, and memory.max event evidence.
- Gaps: no OOM-kill event capture, no clean pids.events max capture on crash path, no scope-cleanup verification for all failure modes.

## M3.3g3 (Network verification)

- Netns isolation verified for loopback/LAN/external IPv4 literal, loopback/external IPv6 literal, DNS UDP/TCP literal, and interface/route isolation (lo-only).
- UNVERIFIED: host LAN IPv6 (no host IPv6 address in test env).
