# Release Checklist (Desktop)

Status: draft. No signed/published desktop release has been produced from this repository yet.

## Versioning

- Use semantic versioning: `MAJOR.MINOR.PATCH`.
- Bump `MAJOR` for breaking plugin/API or storage-format incompatibilities.
- Bump `MINOR` for backward-compatible features.
- Bump `PATCH` for fixes.
- Tag releases as `vX.Y.Z` (annotated git tag) from `main` only after CI is green.
- Record the upstream CloudStream version/commit used by the `library/` port in release notes.

## Pre-release checks

- [ ] `./gradlew clean build` passes on Linux and Windows (CI green).
- [ ] No unintended local files committed (`git status` clean except ignored files).
- [ ] Roadmap/ADRs updated for user-visible architectural changes.
- [ ] Plugin ABI/runtime validation run against representative real extension JARs (blocked until artifacts available).
- [ ] Native playback smoke test on Linux (libmpv/VLC) when playback changes.
- [ ] Native playback smoke test on Windows (libmpv/VLC) when playback changes.
- [ ] Watch history/bookmarks/settings migration checked for existing app-data files.
- [ ] License inventory reviewed (`docs/licenses.md`).

## Packaging

- [ ] Linux: produce runnable distribution/AppImage with required native libs documented.
- [ ] Windows: produce MSI/EXE installer with required native libs documented.
- [ ] Verify packaged app starts on a clean machine/VM.
- [ ] Verify plugin directory, app-data paths, and settings persistence in packaged build.
- [ ] Verify playback backend selection/fallback behavior where native libs are present.

## Release

- [ ] Create annotated tag: `git tag -a vX.Y.Z -m "CloudStream Desktop vX.Y.Z"`.
- [ ] Push tag: `git push origin vX.Y.Z`.
- [ ] Create GitHub Release with notes (features, fixes, known limitations, upstream base).
- [ ] Attach build artifacts/installers and checksums.
- [ ] Mark pre-release until native playback + extension ABI validation are proven.

## Post-release

- [ ] Open/track follow-up issues for blockers found during release validation.
- [ ] Update roadmap completion/blocker status.
- [ ] If upstream sync occurred, document upstream commit range and compatibility impact.
