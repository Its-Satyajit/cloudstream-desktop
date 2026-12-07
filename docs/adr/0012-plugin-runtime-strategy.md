# 12. Plugin Runtime Strategy (.cs3 / Android DEX)

## Status

Accepted (2026-12-07). Gates Phase 3.3/3.7 real-ecosystem claims.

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

Adopt **Option 3 (Hybrid)**:

1. **Now (implemented):** keep `JvmPluginLoader` as a local development/fixture loader for JVM-bytecode `.jar` plugins compiled against the ported `BasePlugin` API. It must fail clearly for `.cs3`/`.zip` Android/DEX packages (implemented).
2. **Real upstream `.cs3` compatibility (future, blocked):** requires a separate Android-compat runtime path (DEX classloading + manifest handling + Android `Context`/`Resources` shims + WebView backend decision). This is not implemented.
3. **Non-goal for now:** claiming upstream ecosystem compatibility from the JVM jar loader alone.

### 2026-12-07 validation addendum

Real official extensions repo artifacts (DailymotionProvider v4) show:
- `.cs3` = `manifest.json` + `classes.dex` (DEX-only, not JVM-loadable).
- companion `.jar` = JVM bytecode, but **no `manifest.json`** (manifest only in `.cs3`).
- After injecting manifest into the jar, DailymotionProvider (BasePlugin, no Android Context) executed on desktop JVM: `getMainPage`/`search`/`load` succeeded; `loadLinks` executed but returned 0 links due to extractor schema drift.

This means a narrow JVM-jar path is viable for some BasePlugin-only extensions if manifest is sourced from `.cs3`/repo metadata; it does **not** provide real `.cs3` DEX compatibility.

Do **not** mark real upstream `.cs3` plugin compatibility complete until the Android-compat runtime exists and is validated against real artifacts.

## Consequences

### Positive
- Unblocks local plugin development/testing with JVM fixtures.
- Makes runtime boundary explicit and prevents false compatibility claims.
- Preserves a path to real `.cs3` support without rewriting the local loader.

### Negative
- Existing upstream `.cs3` ecosystem remains unsupported on desktop until Android-compat runtime is built.
- Android-compat runtime is high-risk/high-effort (DEX, Context, Resources, WebView, Android API surface).

## Gate

Phase 3.3/3.7 real-ecosystem claims remain blocked until:

- Android-compat `.cs3` runtime path is implemented (or an alternative accepted);
- a real `.cs3` fixture/artifact is tested end-to-end;
- required Android/WebView dependencies are either supported or explicitly rejected per plugin.
