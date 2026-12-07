# M3.3i Landlock Policy Audit

Branch: `experiment/plugin-worker-m33`
Scope: audit only (no speculative filter expansion). Based on code inspection of
`scripts/landlock_exec.c` and `desktopApp/src/main/kotlin/.../LinuxLandlockWorkerLauncher.kt`.

## ABI / enforcement

- ABI detected at runtime via `landlock_create_ruleset(NULL, 0, LANDLOCK_CREATE_RULESET_VERSION)` (syscall). Reported environment ABI: 11.
- Enforcement order in helper: create ruleset + add rules -> `prctl(PR_SET_NO_NEW_PRIVS,1)` -> `landlock_restrict_self()` -> close fds 3..SC_OPEN_MAX -> `execvp(java)`. JVM starts only after successful restrict_self.

## Filesystem rights handled (by code)

Always (ABI >= 1):
- RO: `READ_FILE`, `READ_DIR`, `EXECUTE`
- RW adds: `WRITE_FILE`, `REMOVE_DIR`, `REMOVE_FILE`, `MAKE_CHAR`, `MAKE_DIR`, `MAKE_REG`, `MAKE_SOCK`, `MAKE_FIFO`, `MAKE_BLOCK`, `MAKE_SYM`

ABI-gated:
- `REFER` if ABI >= 2 (`#ifdef LANDLOCK_ACCESS_FS_REFER`)
- `TRUNCATE` if ABI >= 3 (`#ifdef LANDLOCK_ACCESS_FS_TRUNCATE`) added to both RO and RW masks
- `IOCTL_DEV` if ABI >= 5 (`#ifdef LANDLOCK_ACCESS_FS_IOCTL_DEV`) added to both RO and RW masks

## Filesystem rights not handled

- No `LANDLOCK_ACCESS_NET_*` rules (network is handled by bwrap netns, not Landlock).
- No ABI6+ filesystem rights are explicitly handled in this helper (code only guards up to IOCTL_DEV/ABI5). Any access right added by newer Landlock ABIs and not included in `handled_access_fs` is not restricted by this policy. **UNVERIFIED/needs review against kernel 6.10+/ABI6-11 rights.**
- `RESOLVE_UNIX` is not referenced/handled by name in the helper; if present in ABI6+ it is not explicitly added.

## Path policy (from LinuxLandlockWorkerLauncher)

RO rules passed: `/usr`, `/lib`, `/lib64`, `/bin`, `/sbin` (when present), `/etc/ld.so.cache`, `/etc/ld.so.conf`, `/etc/ld.so.conf.d` (when present), each bwrap-visible classpath entry, Java real path, Java home, staged plugin root (when present), extra test binds as configured.
RW rules passed: sandbox work dir (`/sandbox-work`), sandbox tmp (`/tmp`).
Notably absent: no host home, no `/etc` broad RO except ld.so files, no project source.

## Broad allowances / risks

- `/usr` (and symlinked lib/bin trees) are RO-allowed broadly: permits reading/executing system binaries/libraries present there. Necessary for JVM/classpath today; broader than minimal.
- `/tmp` is RW inside sandbox (bwrap tmpfs-backed in practice) — acceptable for JVM temp but writable.
- `/sandbox-work` is RW; required for staged/runtime work.
- Classpath entries are granted RO individually (least privilege within classpath), but classpath may include broad build dirs.
- No per-file distinction beyond file-vs-dir access mask (`file_access_only` strips dir-only bits for non-directories).
- Policy is passed by launcher args; helper trusts argv (runs before JVM but after bwrap setup).

## Verification status

- Enforcement before JVM: VERIFIED (M3.3f/g1).
- Read/execute required paths: VERIFIED (fixture execution).
- Deny write outside allowed RW paths / read protected sentinel: VERIFIED (M3.3g1/M3.3i tests).
- Thread inheritance: VERIFIED (M3.3g1).
- Minimality / complete ABI-right coverage: **NOT VERIFIED / PARTIAL**.

## Recommendation

- Review ABI6-11 access-right additions against target kernel; add explicit handling or document accepted gap.
- Consider narrowing `/usr` to required JVM/lib dirs only (risk: breakage; needs matrix).
- Keep Landlock as defense-in-depth with bwrap mount/ns isolation.
