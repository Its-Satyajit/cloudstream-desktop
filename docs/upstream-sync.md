# Upstream Sync Procedure (Draft)

This repo is an upstream-first downstream desktop port. Upstream is the source of truth for shared logic/plugin API behavior.

## Local upstream snapshots

Vendored snapshots live in `upstreams/` (see `upstreams/README.md`):
- `cloudstream-v4.9.1/` (main upstream; current library port base)
- `cs-repos-v4.9.1/` / `cs-repos-v4.5.4/`
- `testplugins-v4.9.1/` / `testplugins-v4.5.4/`
- `newpipeextractor-v0.26.3/`, `nicehttp-vLatest/`

## Current port status

- Ported: `library/` JVM-safe subset from CloudStream v4.9.1 (`commonMain` + `jvmCommonMain` + `jvmMain`), compile-only.
- Not ported: library `androidMain`/`webMain`, upstream `app/`, upstream `shared/`, full provider/plugin UI parity.
- Desktop app code in `shared/`, `platform/`, `desktopApp/` is local (not an upstream copy).

## Check for upstream changes

```bash
# refresh local snapshot (example)
git -C upstreams/cloudstream-v4.9.1 fetch --tags
git -C upstreams/cloudstream-v4.9.1 log --oneline --decorate -n 20

# compare current port base vs upstream tag/branch
# (manual review: library API, extractor/provider contracts, plugin manifest fields)
```

For cs-repos/plugins, inspect `upstreams/cs-repos-*` and `upstreams/testplugins-*` for manifest/schema changes.

## Sync workflow

1. **Triage**: identify upstream change (API/behavior/build/schema). Record impact in roadmap/ADR.
2. **Spec**: decide adapter vs shared-code update; avoid Android-only imports in shared/library JVM paths.
3. **Tickets**: split into atomic tasks (port, build fix, tests, docs).
4. **Implement**: port minimal JVM-safe subset first; keep patches small and traceable.
5. **Verify**: `./gradlew build` + targeted tests; validate against real extension artifact when available.
6. **Record**: update roadmap + ADR/release notes with upstream commit/tag range.

## Conflict policy

- Prefer upstream behavior for plugin/API semantics.
- Keep desktop-specific code in `platform/`/`desktopApp/` adapters.
- Do not silently diverge shared contracts; document intentional deltas in ADR.
- When upstream breaks ABI, add compatibility note and gate with tests/fixtures before release.
