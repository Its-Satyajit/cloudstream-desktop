# Developer Guide (Draft)

## Prerequisites

- JDK 21 (project uses JVM toolchain 21; Gradle wrapper 9.6.0).
- Linux/Windows desktop for running Compose Desktop.
- For native playback (future/runtime): libmpv or VLC installed; not required for build/tests.

## Build & test

```bash
./gradlew build
./gradlew :shared:test
./gradlew :desktopApp:test
./gradlew :desktopApp:run   # launches desktop app
```

## Modules

- `library/` — JVM-safe port of upstream CloudStream library API (compile-only subset).
- `shared/` — local shared models/services (watch history, bookmarks, content contracts, plugin manifest models).
- `platform/` — desktop platform adapters (filesystem, notifications, playback contracts/adapters).
- `desktopApp/` — Compose Desktop UI, storage wiring, plugin loader/manager.

## App data

Desktop state is stored under the OS app-data directory (`DesktopPaths`):
- `watch-history.json`
- `bookmarks.json`
- `settings.json`
- `repositories.json`
- `plugins/` (local plugin JARs)
- `logs/app.log`

## Extensions / plugins / repositories (local)

- Extensions screen shows the local plugins directory (`DesktopPaths.pluginsDir()`).
- Place plugin JARs in that directory; each JAR must contain `manifest.json` with `pluginClassName` (see `BasePlugin.Manifest`).
- “Scan & load” loads discovered JARs via isolated URLClassLoader and reports structured failures; “Unload” calls `beforeUnload()` and closes classloaders.
- Repositories are stored locally in `repositories.json`; UI supports add/remove/enable-disable/clear.
- “Import index file” imports a local cs-repos index JSON (`RepositoryIndexEntry` list, e.g. `upstreams/cs-repos-v4.9.1/repos-db.json`) into the local store (offline; no remote download).
- Logs screen reads local `logs/app.log` (append/clear via `AppLogStore`).

## Engineering pipeline

Follow: triage → to-spec → to-tickets → implementation. Keep slices small, verify with build/tests, update `.scratch/engineering-roadmap/atom-task-list.md`.

## Upstream

See `docs/upstream-sync.md` and `upstreams/README.md`.
