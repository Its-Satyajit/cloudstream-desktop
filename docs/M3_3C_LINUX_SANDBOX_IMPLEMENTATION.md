# M3.3c Linux Sandbox Implementation

## Summary

Implemented a real Linux Bubblewrap launcher (`LinuxBubblewrapWorkerLauncher`) and wired it into `WorkerProcessManager` via explicit execution mode (`LINUX_BUBBLEWRAP_SANDBOXED` vs `UNSANDBOXED_DEVELOPMENT_TEST`). Secure mode is fail-closed.

## Components

- `WorkerSandboxLauncher` / `UnsandboxedWorkerLauncher` / `LinuxBubblewrapWorkerLauncher` (desktopApp worker package)
- `WorkerProcessManager` execution mode + sandbox profile + sandbox cleanup
- `WorkerSandboxLinuxTest` (real bwrap integration tests)
- `SandboxProbePlugin` fixture (attempts read/write/connect inside worker)

## Enforced (validated on this machine)

- Bubblewrap launches real JVM worker.
- Namespaces: user, mount, pid, ipc, uts, net.
- Clean env allowlist.
- Staged fixture readable; staged fixture not writable.
- Host sentinel file not created by worker write attempt.
- Read-only mounted area (`/usr/bin`) not writable.
- Host loopback TCP connect denied (network namespace isolation).
- IPC handshake/load/search still works in sandbox.
- Missing bwrap => fail closed (FAILED, no worker).
- bwrap namespace probe failure => fail closed.

## Designed but not enforced/available

- Landlock: not available on this system (no `/sys/kernel/security/landlock/abi_version`).
- Seccomp JVM filter: not implemented.
- DEX conversion isolation: not implemented.

## Not ready for untrusted community extensions

Missing: strong policy enforcement beyond mount/ns basics, Landlock/seccomp where available, network mediation/proxy policy, resource limits/cgroups, signed artifact trust, DEX conversion isolation, UI/product hardening, broader security review.
