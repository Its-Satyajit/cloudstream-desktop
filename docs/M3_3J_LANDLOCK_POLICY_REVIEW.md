# M3.3j Landlock ABI 11 Policy Review

Branch: `experiment/plugin-worker-m33` (HEAD at audit time: `feb937c` baseline for J4)

## Scope

Audit of `scripts/landlock_exec.c` and `LinuxLandlockWorkerLauncher.kt`. No speculative policy expansion.

## ABI/features (by ABI)

- ABI 1: base filesystem rules (`READ_FILE/READ_DIR/EXECUTE/WRITE_FILE/REMOVE_DIR/REMOVE_FILE/MAKE_*`).
- ABI 2: `LANDLOCK_ACCESS_FS_REFER` (file rename/link across dirs). **Handled** when `abi>=2`.
- ABI 3: `LANDLOCK_ACCESS_FS_TRUNCATE`. **Handled** when `abi>=3`.
- ABI 4: TCP bind/connect Landlock network rights (separate `handled_access_net`, not FS rights).
- ABI 5: `LANDLOCK_ACCESS_FS_IOCTL_DEV`. **Handled** when `abi>=5`.
- ABI 6: abstract UNIX socket scoping / signal scoping (not FS path-beneath rights).
- ABI 7: Landlock logging controls.
- ABI 8: thread synchronization control.
- ABI 9: `LANDLOCK_ACCESS_FS_RESOLVE_UNIX` (controls resolving UNIX domain sockets through FS). **NOT explicitly handled** by name in helper.
- ABI 10: UDP network restrictions (separate network domain).
- ABI 11: `LANDLOCK_RESTRICT_SELF_NO_NEW_PRIVS` flag / related restriction self flag.

## Current helper behavior

- Detects ABI via `landlock_create_ruleset(NULL,0,LANDLOCK_CREATE_RULESET_VERSION)` (observed ABI 11 on test host).
- Sets `handled_access_fs` only for rights explicitly coded (base + REFER + TRUNCATE + IOCTL_DEV). No `handled_access_net`.
- Calls `prctl(PR_SET_NO_NEW_PRIVS,1)` then `landlock_restrict_self(ruleset_fd, 0)`.
- Applies path rules from launcher argv (`--ro/--rw`).
- Closes fds 3..SC_OPEN_MAX before exec.

## Gaps / decisions

| Feature | ABI | Needed by worker? | Current handling | Decision |
|---|---:|---|---|---|
| REFER | 2 | possible file moves | handled | keep |
| TRUNCATE | 3 | JVM/file IO may need | handled | keep |
| IOCTL_DEV | 5 | JVM/TTY/dev interactions possible | handled | keep |
| TCP bind/connect (Landlock net) | 4 | network already denied by bwrap netns | NOT handled (no net rules) | **defer**; netns is primary control; adding Landlock net rules needs separate test matrix |
| Abstract UNIX socket scoping | 6 | worker uses stdio pipes, not abstract unix sockets | NOT handled | defer; low value given netns+no abstract socket need |
| Logging controls | 7 | observability only | NOT handled | defer |
| Thread synchronization | 8 | N/A | NOT handled | defer |
| RESOLVE_UNIX | 9 | worker not intended to use UNIX sockets; but FS right exists | **NOT explicitly handled** | **defer (unverified)** - needs header/ABI-guarded test; do not claim restricted |
| UDP network restrictions | 10 | network denied by netns | NOT handled | defer |
| RESTRICT_SELF_NO_NEW_PRIVS flag | 11 | helper already does prctl no_new_privs | not used (flag not passed) | defer; equivalent effect already applied |

## Filesystem minimization

Current RO allowances: `/usr`, `/lib*`, `/bin`, `/sbin` (when present), ld.so cache/conf paths, Java real path, Java home, classpath entries, staged plugin root, extra test binds.
RW: `/tmp`, `/sandbox-work`.

Not removed in M3.3j: `/usr` broad RO and Java home/classpath breadth. Reason: JVM startup dependency set is non-trivial; narrowing without a validated minimal runtime image risks breakage. Classpath entries are already per-entry (not whole disk) but may include broad build dirs.

## Classification

- Landlock enforcement before JVM: **Enforced/Verified** (M3.3f/g1).
- ABI 11 detection: **Verified**.
- REFER/TRUNCATE/IOCTL_DEV handling: **Implemented/partially verified by behavior** (not per-right denied tests).
- RESOLVE_UNIX/ABI6+/net rules: **Not handled / Unverified**.
- Policy minimality: **Partial**.
