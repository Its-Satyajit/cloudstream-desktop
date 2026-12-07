# Android Compatibility Investigation (official extensions)

Date: 2026-12-07

## Scope

Investigated real CloudStream community extensions from the official repo (`https://raw.githubusercontent.com/recloudstream/extensions/master/repo.json` / `builds/plugins.json`) to determine Android compatibility APIs required on desktop.

## Extensions inspected

Downloaded and inspected companion `.jar` (JVM bytecode) and `.cs3` (DEX package) for:

- DailymotionProvider v4
- InternetArchiveProvider v1
- InvidiousProvider v9
- TwitchProvider v2
- YoutubeProvider v1

## Evidence

### Manifest / packaging
- All 5 manifests: `requiresResources: false`.
- All 5 `.cs3` files contain only `manifest.json` + `classes.dex` (no Android resources).
- All 5 plugin classes extend `com.lagradost.cloudstream3.plugins.BasePlugin` (`load()` no Context), not app `Plugin` (`load(Context)`).

### Bytecode scan
- Scanned JVM `.jar` class constant pools and `.dex` strings for `android*`, `androidx*`, `Context`, `SharedPreferences`, `WebView`, `getSystemService`.
- Result: **no Android API references** found in any of the 5 official extensions. (Only DEX compiler annotation `com/android/tools/r8/annotations/SynthesizedClassV2`.)

### Runtime validation (desktop JVM)
- DailymotionProvider: loaded via `JvmPluginLoader` (jar + sibling `.cs3` manifest sidecar), registered, `getMainPage`/`search`/`load` executed successfully; `loadLinks` executed (returned true, 0 links due extractor schema drift, not Android/runtime missing).
- InternetArchiveProvider: loaded via `JvmPluginLoader` (jar + sibling `.cs3` manifest sidecar), registered, `search("night of the living dead",1)` returned 26 items.

## Required Android compatibility APIs

**None required for the inspected official extensions.**

APIs that would be required for *other* real extensions (not observed in these 5):
- Android `Plugin.load(Context)` + `Context` shim (only if plugin extends app `Plugin`)
- `Resources`/`AssetManager` (only if `requiresResources=true`)
- `SharedPreferences`-backed settings (app-layer; plugin API uses settings abstractions)
- WebView/Chromium backend for `WebViewResolver` (provider/extractor dependency; JVM actual is currently `TODO("Not yet implemented")` / passthrough)
- Notifications/media session/service APIs (app-layer, not plugin runtime)

## WebViewResolver status

- Common API: `WebViewResolver` expect/actual interceptor with `resolveUsingWebView(...)`.
- JVM actual (`library/src/jvmMain/.../WebViewResolver.jvm.kt`): `intercept()` passthrough; `resolveUsingWebView(...)` throws `TODO("Not yet implemented")`.
- None of the 5 inspected official extensions required WebViewResolver for the tested flows. Dailymotion/InternetArchive worked without it.
- Desktop WebView backend remains a separate decision (JCEF/JavaFX WebView/Playwright-class); keep explicit failure (no fake success).

## Exit criteria

**Met for selected real extension (DailymotionProvider):** executes provider methods on desktop JVM without requiring Android. InternetArchiveProvider also validated.
