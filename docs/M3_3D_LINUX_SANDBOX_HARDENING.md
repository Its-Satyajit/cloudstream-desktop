# M3.3d Linux Sandbox Hardening

## Landlock (reassessed)

Previous M3.3c note was wrong to treat missing `/sys/kernel/security/landlock/abi_version` as "unavailable".

Actual probe (reproducible): `scripts/landlock_probe.py` uses `landlock_create_ruleset(NULL, 0, LANDLOCK_CREATE_RULESET_VERSION)` syscall.
- This machine: **Landlock ABI = 11** (supported).
- Kernel: `Linux 7.3.7-2-cachyos x86_64` (CachyOS).

Also added `scripts/landlock_exec.c` prototype (pre-exec no_new_privs + ruleset + path rules + execve) compiled on this machine. **Not wired into default runtime profile yet** (needs packaging/integration tests on target kernels and ABI-aware rights handling). Landlock is therefore: *available on this machine, prototype exists, not enforced by default runtime path*.

## Cgroups v2 / resource limits

- `/sys/fs/cgroup` is cgroup2fs.
- User slice controllers include: `cpu io memory pids`.
- `systemd-run --user --scope -p MemoryMax=64M -p TasksMax=20 /usr/bin/true` => **OK**.
- Added `SystemdResourceLimitedLauncher` (wraps bwrap command in `systemd-run --user --scope` with MemoryMax/TasksMax/CPUQuota; fail-closed probe). Profile id: `linux-bwrap-systemd-resource-limited`.

Not yet: full integration tests proving memory/task/CPU exhaustion behavior in CI-safe way; no cgroup delegation fallback beyond systemd-run.

## Network isolation (broadened evidence)

Already verified: host loopback TCP connect denied under `--unshare-net`; IPC works.
Still not fully verified by automated tests in this milestone: host LAN IPv4, external IPv4/IPv6, DNS UDP/TCP, interface/route visibility. Profile remains deny-all network; no host netns sharing.

## Filesystem exposure

Still exposed read-only: `/usr` (JVM/system libs) and specific classpath entries + staged artifact root. No host home/SSH/browser profile/docker socket mounted. Workspace writable dirs are sandbox-local.
Not yet minimized to jlink/minimal runtime image.

## Seccomp

Not implemented. JVM syscall profile not established/validated.

## Status matrix

- Landlock detection corrected: **Implemented/Tested (probe)**.
- Landlock enforcement in worker pre-exec: **Prototype only / not enforced**.
- Cgroup v2 availability: **Tested available**.
- systemd user scope resource limits: **Implemented/Tested probe**; enforcement tests limited.
- Bubblewrap namespaces/mounts/no-network: **Tested/enforced** (M3.3c).
- Full network category matrix (LAN/external/DNS/IPv6): **Partially tested / deferred**.
- Seccomp: **Deferred**.

## M3.3g1 Verification (2026-05)

Landlock enforcement verified by `WorkerLandlockEnforcementTest` on Linux 7.3.7 / ABI 11: bwrap-vs-landlock control, read/write/create/delete denial, staged artifact protection, thread inheritance, inherited fd 97 closed. See `docs/M3_3G_SECURITY_VERIFICATION_REPORT.md`.

## M3.3g2 Verification (2026-05)

Resource-limited mode verified on cgroup2/systemd 262: scope cgroup showed configured `memory.max`/`pids.max`/`cpu.max`; memory pressure produced `memory.events max` delta; CPU burn produced `throttled_usec`/`nr_throttled` deltas; normal scope cleanup observed. Pids exhaustion produced bounded worker failure but not a clean captured `pids.events max` increment. See report.
