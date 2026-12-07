# Troubleshooting

## Build fails with Java/Gradle mismatch

- Use JDK 21. The project sets Kotlin JVM toolchain 21.
- Use the wrapper: `./gradlew --version` (Gradle 9.6.0).
- Stop stale daemons if a wrong JDK is cached: `./gradlew --stop`.

## `compileKotlin` shows NO-SOURCE for platform/desktopApp

- Sources live under `src/jvmMain/kotlin` (intentional). Build files configure explicit source dirs.
- Verify with `./gradlew :platform:compileKotlin :desktopApp:compileKotlin`.

## Tests fail in sandbox / restricted environments

- Some Gradle/kotlin-daemon runs may need broader process permissions.
- Run with normal local permissions: `./gradlew build`.

## Plugin JAR does not load

- Check Extensions screen for structured error.
- Ensure JAR contains `manifest.json` with `pluginClassName`.
- Ensure class implements/extends `BasePlugin` from the ported library.
- Confirm plugin targets the JVM-safe API subset; Android-only plugins are unsupported.
- Check `logs/app.log` (Logs screen).

## Playback does nothing

- Native playback is scaffold-level. `Open source` currently selects backend and reports launch contract result; real playback requires libmpv/VLC native libs and runtime validation.
- DRM-marked streams select VLC backend by policy, but DRM playback is not verified.

## App data/reset

State files are in OS app-data dir (see Logs/Extensions screens for paths). To reset local state, close app and remove specific JSON files (`watch-history.json`, `bookmarks.json`, `settings.json`, `repositories.json`) or `logs/app.log`.
