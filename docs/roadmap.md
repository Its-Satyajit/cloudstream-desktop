# Roadmap (desktop)

Primary execution roadmap: `.scratch/engineering-roadmap/atom-task-list.md`.

## Current M3.1 status (experimental, branch `experiment/dex2jvm-spike`)

- **Experimentally proven:** DailymotionProvider and InternetArchiveProvider (official, DEX 035, single-DEX, `requiresResources:false`, no Android API refs) converted with dex2jvm and executed via existing JVM loader with sidecar manifest (`dc743e5` evidence).
- **Implemented but not production-approved:** opt-in experimental adapter (`DexCompatibilityPreflight`, `Dex2JvmToolRunner`, `DexConversionCache`, `ExperimentalDexPluginAdapter`) behind default-disabled config + trusted local roots + explicit warning. No production loader/default behavior change.
- **Not tested:** other official/community extensions, multidex, DEX!=035, resource-bearing plugins, WebView-dependent flows, Android API-dependent plugins, remote/untrusted artifacts.
- **Unsupported:** raw `.cs3` DEX execution in normal path, general `.cs3` compatibility claim, automatic remote install/execution, WebView backend, speculative Android shims.
- **Blocked:** OS-restricted plugin worker sandbox (required before any community extension production execution), Android-compat runtime for real `.cs3`/Context/Resources/WebView, signed release/legal audit.

## M3.2 recommendation

Run gated real-artifact adapter validation in controlled env (Dailymotion/InternetArchive) with converter present; then expand preflight corpus (more official extensions, negative fixtures) and design OS-isolated plugin worker process before any default/remote enablement.

## M3.2 status

- Reproduced M3.1 gated adapter test with real dex2jvm + real official Dailymotion/InternetArchive `.cs3` artifacts: **PASS** (`docs/M3_2_REPRODUCIBILITY_REPORT.md`).
- Compatibility matrix updated with evidence-based classes A-F and sample disclosure (2/5 inspected fully executed; 100% of that small non-representative sample).
- Preflight false positive found/fixed (`dalvik.annotation.*` metadata). Regression covered by existing tests still green.
- Security design investigation documented (`docs/PLUGIN_WORKER_SECURITY_DESIGN.md`).

## M3.3 status (experimental, process separation groundwork)

- M3.3a (commit `281ff6d`): host/worker JVM process lifecycle skeleton implemented.
  - `:plugin-worker`: versioned length-prefixed JSON framing + protocol DTOs + `WorkerMain`/`WorkerApp` entry point/dispatcher.
  - `desktopApp`: host-owned `WorkerProcessManager` (explicit java command, `ProcessBuilder` argv, stdin/stdout IPC, concurrent stderr drain, handshake, state machine, timeouts, termination escalation, cleanup).
- M3.3b (this branch head): controlled JVM plugin execution inside worker.
  - Reused existing `JvmPluginLoader` by moving it to `:plugin-worker` (`worker.runtime`) (no duplication, no desktopApp dependency from worker).
  - Host stages controlled local fixture JAR (canonical/regular/no-symlink/size/SHA-256) and launches worker with explicit `--fixture-root`.
  - Worker loads fixture, registers provider, executes real `SEARCH` in worker PID, returns actual results over IPC; invalid path/symlink/init failures reported; shutdown cleans plugin resources.
  - Stdout protected (System.out redirected to stderr in worker main) so plugin/log output cannot corrupt protocol.
- Proven by real-process tests: separate JVM launch, HELLO/HELLO_OK handshake, protocol version validation, structured errors, crash/timeout detection, graceful shutdown timeout escalation, no leaked process after close, controlled fixture load + provider metadata + real search result crossing IPC + worker-PID execution proof.
- M3.3c (this branch head): Linux Bubblewrap sandbox launcher (experimental, Linux-only).
  - Real bwrap launch (`bubblewrap 0.13.1`) with namespaces user/mount/pid/ipc/uts/net, --die-with-parent, --new-session, --disable-userns, --clearenv allowlist, read-only /usr+classpath+staged artifact mounts, sandbox-only writable dirs, no-network (--unshare-net).
  - Secure mode fail-closed (missing bwrap/probe failure => no unsandboxed fallback).
  - Validated on CachyOS Linux 7.3.7 (unprivileged userns enabled): sandboxed fixture load+search works, host sentinel not created, read-only mount protected, loopback connect denied, IPC works.
- M3.3d (this branch head): hardening reassessment.
  - Landlock corrected: syscall probe shows **ABI 11 available** on test machine (previous `/sys/kernel/security/landlock/abi_version` check was insufficient). Pre-exec helper prototyped, not wired/enforced by default.
  - Cgroups v2 available (`cgroup2fs`, user cpu/io/memory/pids controllers); `systemd-run --user --scope` resource limits probe OK. Added `SystemdResourceLimitedLauncher` (fail-closed).
  - Network remains deny-all via netns; loopback verified; full LAN/external/DNS/IPv6 matrix still incomplete.
- **Classification:** process separation + Linux namespace/mount/network isolation prototype + resource-limit launcher prototype; **not a complete security sandbox**.
- Not implemented/enforced: Landlock runtime enforcement, seccomp JVM filter, full cgroup exhaustion tests, network mediation/proxy, signed/trusted artifact policy, DEX conversion isolation, genuine mid-operation cancellation, Windows/macOS sandboxing, untrusted extension execution.
- Still blocked before untrusted/community execution: Landlock/seccomp hardening where available, host-mediated network capability, artifact trust/verification, DEX conversion isolation, resource limits, broader security review, WebView/Android-resource/multidex cases, production opt-in UX/policy, no remote auto-install.
