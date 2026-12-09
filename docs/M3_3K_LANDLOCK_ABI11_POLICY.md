# M3.3k Landlock ABI 11 Policy Review

Supersedes/extends: `docs/M3_3J_LANDLOCK_POLICY_REVIEW.md`.

## Runtime
- ABI detection: `landlock_create_ruleset(NULL,0,LANDLOCK_CREATE_RULESET_VERSION)` (observed ABI 11 on CachyOS 7.3.7-2-cachyos).
- Enforcement: ruleset+rules -> `PR_SET_NO_NEW_PRIVS` -> `landlock_restrict_self(fd,0)` -> close fds 3..SC_OPEN_MAX -> `execvp(java)`.

## FS access rights handled
Handled (ABI-gated): READ_FILE, READ_DIR, EXECUTE, WRITE_FILE, REMOVE_DIR, REMOVE_FILE, MAKE_CHAR, MAKE_DIR, MAKE_REG, MAKE_SOCK, MAKE_FIFO, MAKE_BLOCK, MAKE_SYM; REFER (ABI>=2); TRUNCATE (ABI>=3); IOCTL_DEV (ABI>=5).

## Not explicitly handled (by this helper)
- `LANDLOCK_ACCESS_FS_RESOLVE_UNIX` (ABI 9) — **not handled/tested**. Risk: pathname UNIX socket resolution through exposed paths. Mitigation present: bwrap netns isolates network; worker not intended to use UNIX sockets; broad /usr exposure still exists. Status: **UNVERIFIED/DEFERRED**.
- Landlock TCP bind/connect (ABI 4) and UDP bind/connect (ABI 10) — **not handled**. Existing bwrap `--unshare-net` provides deny-all network namespace; Landlock net rules would be defense-in-depth only. Not added (no test matrix). Status: **DEFERRED**.
- Abstract UNIX socket scoping (ABI 6), signal scoping (ABI 6), logging controls (ABI 7), thread sync (ABI 8), `LANDLOCK_RESTRICT_SELF_NO_NEW_PRIVS` flag (ABI 11) — **not used/handled**. prctl no_new_privs already applied.
- Any ABI6+ FS rights beyond those named above: **not explicitly reviewed against UAPI**.

## Filesystem policy (narrowing)
No paths removed in M3.3k. Exposed RO: /usr,/lib,/lib64,/bin,/sbin (when present), ld.so cache/conf, Java realpath, Java home, classpath entries, staged plugin root. RW: /tmp, /sandbox-work. Rationale: narrowing JVM/runtime paths risks startup breakage without validated minimal image; classpath is per-entry. Status: **broader than minimal, documented**.

## Tests
- Existing deny/read/write/thread-inheritance tests pass (M3.3g1/M3.3i).
- No RESOLVE_UNIX-specific test executed.
- No Landlock network-rule test executed.

## M3.3m-A host-safe addendum (2026-12-08)

- Re-probed: Landlock ABI 11 on Linux 7.3.7-2-cachyos.
- No new Landlock restrictions added (no corresponding safe regression test added in this pass).
- RESOLVE_UNIX/abstract-unix-socket scoping: **not implemented/tested** in helper; remains policy gap (needs targeted test + kernel/header review).
- Landlock network TCP/UDP restrictions: **not implemented** (netns is the isolation layer).
- Raw openat/openat2 probes on inherited dir fd were denied in landlocked worker test; fstat returned metadata for one inherited fd (no content leak observed) — treat as partial.
