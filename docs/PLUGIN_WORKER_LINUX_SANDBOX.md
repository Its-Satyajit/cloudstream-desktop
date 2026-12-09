# Plugin Worker Linux Sandbox (M3.3c)

## Environment (actual, probed 2026-05-07)

- Distro: CachyOS Linux (`/etc/os-release`: ID=cachyos)
- Kernel: `Linux 7.3.7-2-cachyos x86_64 GNU/Linux`
- Bubblewrap: `/usr/bin/bwrap`, `bubblewrap 0.13.1`
- User namespaces: `kernel.unprivileged_userns_clone=1` (present)
- bwrap probe: **PASS** (`bwrap --ro-bind /usr /usr --symlink usr/lib /lib --symlink usr/lib64 /lib64 --proc /proc --dev /dev --unshare-user --unshare-pid --unshare-ipc --unshare-uts --unshare-net --die-with-parent --new-session --chdir / -- /usr/bin/true` => exit 0)
- Seccomp: kernel reports seccomp available (`/proc/self/status` shows Seccomp fields). bwrap supports `--seccomp`/`--add-seccomp-fd`. No JVM-compatible seccomp filter implemented/enforced in M3.3c.
- Landlock: **not available** on this system (`/sys/kernel/security/landlock/abi_version` missing). No Landlock enforcement implemented.
- Container/nesting: not inside Docker (`/.dockerenv` absent, `container=` empty); cgroup `0::/init.scope`.

## Installed bwrap options (relevant)

Supports (confirmed via `bwrap --help`): `--unshare-user/pid/ipc/uts/net/all/cgroup-try`, `--ro-bind/--bind/--dev/--proc/--tmpfs`, `--symlink`, `--clearenv/--setenv`, `--die-with-parent`, `--new-session`, `--disable-userns`, `--seccomp/--add-seccomp-fd`, `--chdir`, `--remount-ro`.

## Sandbox profile (m3.3c-v1, linux-bubblewrap)

- Namespaces: user, mount, pid, ipc, uts, net (`--unshare-*`).
- Session/lifecycle: `--new-session --die-with-parent`; `--disable-userns` when supported.
- Env: `--clearenv` + allowlist only (`HOME`, `TMPDIR`, `LANG=C.UTF-8`, `PATH=/usr/bin:/bin`, `JAVA_HOME` when inferred). No host SSH tokens, API/proxy/cloud credentials inherited.
- Filesystem:
  - `/usr` read-only bind (required for JVM/system libs on this distro).
  - `/lib`, `/lib64`, `/bin`, `/sbin` preserved as symlinks/binds only as needed (Arch-style usr-merge).
  - `/etc/ld.so.cache`, `/etc/ld.so.conf`, `/etc/ld.so.conf.d` read-only binds when present (runtime linker).
  - `/proc` and `/dev` mounted by bwrap.
  - `/tmp` tmpfs (sandbox-local).
  - Dedicated writable binds: `/sandbox-home`, `/sandbox-tmp`, `/sandbox-work` (host-created temp dir, cleaned up).
  - Classpath entries bound read-only at same paths (specific entries only).
  - Staged fixture root bound read-only at same path (specific path only).
  - No host home, no `/run/user`, no Docker socket, no arbitrary host filesystem mounts.
- Network: no host network namespace sharing; `--unshare-net` used. No loopback/host LAN/external access expected.
- Working dir: `/sandbox-work`.

## Capabilities not enforced / unavailable

- Landlock: unavailable on this system (no ABI file). Not enforced.
- Seccomp: not implemented/enforced (JVM-compatible filter not established). Not claimed.
- Network proxy for extensions: not implemented (M3.3c is no-network).

## Fail-closed behavior

- Missing bwrap / version probe failure / namespace probe failure => launcher throws; `WorkerProcessManager` marks FAILED and does not start unsandboxed.
- Secure mode (`LINUX_BUBBLEWRAP_SANDBOXED`) never silently downgrades to unsandboxed.

## M3.3g1 Verification

Landlock mode (`LINUX_BUBBLEWRAP_LANDLOCKED`) verified at smoke+enforcement-test level: denies bwrap-visible paths without Landlock rule, allows approved workspace/tmp, preserves plugin execution, applies to new Java threads, closes inherited fds before exec. Not fully verified: full ABI right matrix, policy minimization, seccomp.

## M3.3g2 Verification

Resource-limited mode applies real cgroup2 limits via systemd transient scope (verified: memory.max/pids.max/cpu.max values). CPU throttling and memory.max events observed. Scope cleaned up after normal shutdown. Not fully verified: OOM-kill path, pids max-event capture, crash/timeout scope cleanup matrix.

## M3.3g3 Verification

Network netns matrix passed except LAN IPv6 (UNVERIFIED: no non-loopback IPv6 on host). Direct connect/send to loopback/LAN/external IPv4/IPv6 literals and DNS UDP/TCP denied; only lo visible.
