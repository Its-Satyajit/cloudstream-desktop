# 12. Plugin Runtime Strategy (.cs3 / Android DEX)

## Status

Proposed (gates Phase 3.3/3.7)

## Context

We investigated how upstream CloudStream extensions are packaged and loaded, because the desktop runtime currently has only a JVM-local plugin loader.

Evidence (vendored upstream v4.9.1 / testplugins):

- Upstream app loader (`app/src/main/java/com/lagradost/cloudstream3/plugins/PluginManager.kt`) accepts `.cs3` or `.zip` files and stores them under `files/Extensions/<repo>/<name>.cs3`.
- It reads `manifest.json` from the archive (`BasePlugin.Manifest`: `name`, `pluginClassName`, `version`, `requiresResources`).
- It loads classes with `dalvik.system.PathClassLoader(filePath, context.classLoader)` and instantiates `manifest.pluginClassName` via no-arg constructor.
- If `requiresResources` is true, it creates an Android `AssetManager`, calls `addAssetPath(file.absolutePath)`, builds Android `Resources`, and assigns it to `Plugin.resources`.
- It calls `Plugin.load(context)` for Android plugins, or `BasePlugin.load()` for plain BasePlugin instances.
- `app` `Plugin` extends library `BasePlugin` and adds Android surface: `load(Context)`, `resources: Resources?`, `openSettings: ((Context) -> Unit)?`, `registerVideoClickAction(...)`.
- `testplugins-v4.9.1` builds with `com.android.library` + `com.lagradost.cloudstream3.gradle` (`com.github.recloudstream:gradle:-SNAPSHOT`), Android compileSdk 35/minSdk 21/JVM 1.8, and can request Android resources/viewBinding/material deps (`requiresResources=true`).
- JVM WebViewResolver actual in this repo is currently a stub (`TODO("Not yet implemented")`), while many extractors/providers may depend on WebView resolution.

## Decision

Do **not** claim real upstream `.cs3` plugin compatibility until an explicit runtime strategy is selected and validated.

Current desktop `JvmPluginLoader` (URLClassLoader, JVM jar, BasePlugin-only) is classified as a **local development/fixture loader**, not upstream ecosystem compatibility.

A follow-up ADR/decision must choose one:

1. **JVM-only desktop plugins (limited):** support only plugins compiled as JVM bytecode against ported library API. Fast, but incompatible with existing Android `.cs3` ecosystem.
2. **Android-compat runtime (high effort):** run DEX/APK `.cs3` packages with Android compatibility shims (classloader, Context/Resources, selected Android APIs). Highest compatibility, highest risk.
3. **Hybrid:** JVM fixtures/local plugins now; Android `.cs3` compatibility behind an explicit adapter/runtime later.

## Consequences

### Positive
- Prevents false "plugin compatible" claims.
- Makes Phase 3.3/3.7 validation criteria explicit.
- Aligns desktop runtime work with actual upstream artifact format.

### Negative
- Real ecosystem plugin support is blocked pending runtime strategy and artifacts.
- May require significant Android-compat infrastructure or a new desktop plugin distribution.

## Gate

Phase 3.3/3.7 must not be marked complete for real upstream extensions until:

- runtime strategy (1/2/3) is accepted;
- a real `.cs3` fixture/artifact is tested;
- required Android/WebView dependencies are either supported or explicitly rejected per plugin.
