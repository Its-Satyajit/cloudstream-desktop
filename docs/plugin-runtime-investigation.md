# Plugin Runtime Investigation (v4.9.1)

Date: 2026-12-07  
Status: investigation record; informs ADR-0012.

## Questions investigated

### 1. What is the actual `.cs3` format?

Evidence:
- `upstreams/cloudstream-v4.9.1/app/src/main/java/com/lagradost/cloudstream3/plugins/PluginManager.kt`
  - accepts `.cs3` or `.zip`
  - stores as `files/Extensions/<repo>/<name>.cs3`
  - reads `manifest.json` from archive (`getResourceAsStream("manifest.json")`)
  - when `requiresResources` is true, uses `AssetManager.addAssetPath(file.absolutePath)` and builds Android `Resources`
- `upstreams/testplugins-v4.9.1/build.gradle.kts` / `ExampleProvider/build.gradle.kts`
  - Android library plugin build (`com.android.library`, `com.lagradost.cloudstream3.gradle`)
  - Android compileSdk 35/minSdk 21/JVM 1.8
  - can include Android resources/viewBinding/material

Conclusion: `.cs3` is an Android-produced plugin package (APK/zip-like archive) containing code + `manifest.json` + optional Android resources. It is not a plain desktop JVM jar.

### 2. Are extensions DEX-based or JVM bytecode?

Evidence:
- `PluginManager.kt` uses `dalvik.system.PathClassLoader(filePath, context.classLoader)`.

Conclusion: real upstream extensions are DEX/Android-runtime artifacts. Desktop `URLClassLoader` jar loading is only a local fixture path.

### 3. Which Android APIs do real plugins use?

Evidence:
- `Plugin.kt` (app): `load(context: Context)`, `resources: Resources?`, `openSettings`, `registerVideoClickAction`.
- `PluginManager.kt`: passes Android `Context`, constructs Android `Resources`, uses notifications/filesDir.
- testplugins sample: Android material/recyclerview/viewBinding/resources.

Conclusion: plugin surface is Android-capable. Some plugins may be BasePlugin-only, but ecosystem compatibility cannot assume no Android dependencies.

### 4. Which upstream interfaces must be implemented?

Minimum observed:
- `manifest.json` -> `BasePlugin.Manifest` (`name`, `pluginClassName`, `version`, `requiresResources`)
- `BasePlugin` (`load`, `beforeUnload`, `registerMainAPI`, `registerExtractorAPI`, filename)
- `Plugin` (Android) for context/resources/settings/video click actions
- Registered API contracts: `MainAPI`, `ExtractorApi`

### 5. Do extensions depend on Android Context?

Yes, for Android `Plugin` path and resource-bearing plugins. `PluginManager` chooses `load(context)` for `Plugin`, else `load()` for `BasePlugin`.

### 6. Does WebViewResolver require Chromium?

Current ported JVM actual (`library/src/jvmMain/.../WebViewResolver.jvm.kt`) is a stub (`TODO("Not yet implemented")`, intercept passthrough). Common API expects request interception/resolution through a WebView-like engine. A real desktop implementation needs an embedded browser/WebView backend (JCEF/JavaFX WebView/Playwright-class solution) and request interception policy.

## Roadmap impact

- Gate Phase 3.3/3.7 on explicit plugin-runtime strategy (ADR-0012).
- Treat current JVM jar loader as fixture/dev support only.
- Do not mark real `.cs3` ecosystem compatibility complete without real artifact + runtime strategy validation.
