# ABI / Plugin Compatibility Policy (Draft)

## Scope

Desktop plugin compatibility is based on the ported JVM-safe CloudStream library API in `library/` (upstream v4.9.1 subset). Android/web-only API surfaces are out of scope.

## Current status

- Library JVM-safe source+tests ported and validated (`./gradlew :library:jvmTest`, `./gradlew build`).
- Local JVM plugin loader exists (`JvmPluginLoader`) with isolated URLClassLoader and manifest/class checks.
- **Blocked:** real ABI/runtime validation against real upstream extension JARs (no real artifact validated in this environment).

## Compatibility rules (policy)

- Treat `library/` public API as plugin-facing ABI.
- Avoid breaking changes to `BasePlugin`, `MainAPI`, extractor/provider models, and manifest fields without a major version bump.
- When porting upstream library changes, prefer upstream-first behavior and record deviations in roadmap/ADR.
- Plugin manifests must include `pluginClassName`; loader rejects missing/invalid manifests/classes.

## Validation checklist (when real extension JAR is available)

- [ ] Load plugin JAR with `JvmPluginLoader` (manifest parse, class load, BasePlugin type check).
- [ ] Call plugin lifecycle (`load`, then `beforeUnload`/close).
- [ ] Confirm no missing-class/linkage errors against current `library/` ABI.
- [ ] Record extension name/version, upstream base, and pass/fail in roadmap/issues.
- [ ] Add representative fixture JAR/test case to CI regression matrix.

## CI

- Current CI runs `./gradlew build` on Linux/Windows.
- ABI regression matrix is pending real extension fixtures/artifacts.
