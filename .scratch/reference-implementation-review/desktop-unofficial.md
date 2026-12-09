# Desktop Unofficial (errorcode26/cloudstream-desktop-unofficial) — reference

- Repo: https://github.com/errorcode26/cloudstream-desktop-unofficial
- Inspected revision: `763372ac41038dafb5ac93f57b948664d244073c` (`feat(manga): add SkSL shader presets, adaptive resampling, and 1:1 density scaling`)
- License: GPL-3.0 (`LICENSE`); also has `NOTICE`, `ATTRIBUTIONS.md`, `THIRD_PARTY_LICENSES.md`, `LEGAL.md` (important for reuse).
- Inspection method: source/structure read (no build/run).

## High-level structure

- `engines/cloudstream/plugin-runtime/` — CloudStream plugin loading/runtime (JVM). Depends on `:android-stubs`, `:library`, OkHttp/NiceHttp, coroutines, Jackson, ASM, Rhino, apk-parser, **`de.femtopedia.dex2jar:dex-tools:2.4.38`**.
- `engines/cloudstream/android-stubs/` — large Java/Kotlin Android API stub surface (Context/Resources/SharedPreferences/WebView/View/graphics/net/os/util/...).
- `desktop-app/` — Compose/Desktop app (large feature set: repos, plugins, player, tracking, debrid, backup, UI). Includes MPV/WebView2 native bits.
- `player-abstraction/` — `MediaPlayer` abstraction, VLC impl, local stream proxy (HLS/DASH rewrite, decrypt/prefetch/transfer), `PlayerLinkHandler`.
- `common/` — storage/logging/platform paths/caches/DB.

## DEX-to-JVM / plugin loading

- `engines/cloudstream/plugin-runtime/src/main/kotlin/com/lagradost/runtime/api/PluginRuntime.kt` + `DesktopPluginRuntime.kt`: runtime facade -> `ExtensionLoader.loadJar(file)`.
- `.../loader/ExtensionLoader.kt` (large): orchestrates loading from jar/apk/cs3; reads manifest (`pluginClassName`/name/version/requiresResources); uses `PluginDexTranspiler` for DEX->JAR; verifies/transforms bytecode (`PluginBytecodeTransformer`/`PluginSecurityVerifier`/security policy); loads via controlled classloader (`SafePluginClassLoader`/`CompatPluginClassLoader`); instantiates plugin, sets filename/resources/activity context (`DesktopContextProvider`), calls `load(context)` / `load()`, registers APIs; tracks loaded plugins and temp/cache paths.
- `.../loader/PluginDexTranspiler.kt`: DEX handling/transpilation (uses dex2jar tooling; cache-aware; produces JVM jar/classes; handles manifest/fallback cases). (Key risk area: conversion correctness + dependency on dex2jar behavior.)
- `.../loader/PluginBytecodeTransformer.kt` (ASM): bytecode verification/rewriting. Includes security checks and class/method remapping/stubbing behavior (e.g., handling missing/stubbed Android/API refs, “ghost stub” generation path indicated by code). Also supports compat rewrites for plugin ABI drift.
- `.../loader/SafePluginClassLoader.kt` (+ stubs under `loader/stubs/*`): restricts/redirects dangerous/system calls (Reflection/Runtime/URL/File/Requests stubs) and isolates plugin classloading.
- `.../executor/*`: `PluginDispatcher`, `SafePluginInvoker`, `PluginCircuitBreaker`, coroutine-context classloader element — execution isolation/failure containment (not OS sandbox).
- `.../security/*`: `PluginSecurityPolicy/Verifier`, `RhinoSandbox/RhinoSecurity`.

## Android compatibility

- Real stub module (`android-stubs`) provides many Android classes/methods (Context, SharedPreferences, Resources-ish, Base64, Log, Looper/Handler, Uri/Bundle/Intent, some view/graphics). This is broader than our minimal compat.
- `cloudstream3/plugins/Plugin.kt` mirrors Android plugin shape but includes `$stable` field and `activity` field; `load(context)` default delegates to `load()`.
- `DesktopContextProvider` supplies context for plugin init.

## Player / extractors

- `player-abstraction` is VLC/libVLC-oriented (`VlcPlayer`) with a local proxy pipeline (HLS rewriting, DASH handling, prefetch/transfer, header utils, subtitle flattening, decryptor). This is materially different from our “external mpv process” model.
- Playback integrates extractor outputs via handler/proxy rather than spawning system mpv.

## Worker/isolation

- Isolation is primarily in-process/JVM-level (classloader restrictions, bytecode verifier/transformer, security policy, coroutine dispatcher/circuit breaker, Rhino sandbox). No Linux namespace/seccomp/bwrap/landlock/systemd equivalent observed in plugin runtime. Windows-specific process/isolation not evidenced in inspected runtime core; project targets desktop cross-platform but security model differs from ours.

## Notable strengths / risks (for our comparison)

- Strengths: mature DEX->JVM pipeline with caching+transform+verification, broad Android stub coverage, extractor/playback proxy handling, plugin ABI-compat shims.
- Risks: much larger attack/compat surface (ASM rewrites, ghost stubs, broad Android emulation), heavier deps, GPL+third-party attribution obligations, behavior can diverge from official Android semantics; not a drop-in for our sandboxed worker model.
