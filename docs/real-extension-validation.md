# Real Extension Validation (2026-12-07)

## Scope

Goal: load and execute an actual CloudStream community extension on desktop.

Source: official CloudStream extensions repo
- Repo manifest: `https://raw.githubusercontent.com/recloudstream/extensions/master/repo.json`
- Plugin list: `https://raw.githubusercontent.com/recloudstream/extensions/builds/plugins.json`

## Artifacts obtained (real)

- `DailymotionProvider.cs3` (11472 bytes, sha256 matched manifest)
- `DailymotionProvider.jar` (49791 bytes, sha256 matched manifest)
- Also inspected: `InvidiousProvider.cs3/.jar`

## Structure / bytecode evidence

### `.cs3` (distribution artifact)
- `unzip -l DailymotionProvider.cs3`:
  - `manifest.json` (120 bytes)
  - `classes.dex` (26036 bytes)
- `manifest.json`: `{"requiresResources":false,"version":4,"pluginClassName":"recloudstream.DailymotionPlugin","name":"DailymotionProvider"}`
- Conclusion: real `.cs3` is Android DEX package (not JVM-loadable by URLClassLoader).

### `.jar` (companion artifact published by same build)
- `jar tf DailymotionProvider.jar`: JVM classes (`recloudstream/DailymotionPlugin.class`, `recloudstream/DailymotionProvider*.class`, `META-INF/...kotlin_module`), **no `manifest.json`**.
- `javap`:
  - `DailymotionPlugin extends com.lagradost.cloudstream3.plugins.BasePlugin` (`public void load()`)
  - `DailymotionProvider extends com.lagradost.cloudstream3.MainAPI` (getMainPage/search/load/loadLinks implemented)
- Conclusion: JVM bytecode is present and BasePlugin-compatible for this plugin; no Android Context/resources required.

## Loader compatibility (current desktop)

- `JvmPluginLoader` rejects `.cs3`/`.zip` by design (ADR-0012) because they are DEX/Android packages.
- Published `.jar` lacks `manifest.json` => old loader failed: `Missing pluginClassName in manifest.json`.
- **Fixed:** `JvmPluginLoader` now falls back to sibling sidecar manifest (`<basename>.cs3` archive manifest, or `<basename>.manifest.json`/`.json`). With published `DailymotionProvider.jar` + sibling `DailymotionProvider.cs3` present, loader returned `Success` and provider executed (`search` returned 26 items) without manual jar patching.

## Execution result (desktop JVM, real network)

Loaded with `JvmPluginLoader` on desktop classpath (`desktopApp/build/install/desktopApp/lib/*`):

- Plugin load: **SUCCESS**
  - log: `INFO PluginInstance: Adding Dailymotion (https://api.dailymotion.com) MainAPI`
- `getMainPage(1, Popular)`: **OK** (26 items)
- `search("music", 1)`: **OK** (26 items)
- `load(first.url)`: **OK** (`MovieLoadResponse`, name/url/plot populated)
- `loadLinks(...)`: **executed, returned true**; 0 links/subs produced.

`loadLinks` produced no extracted links because the ported Dailymotion extractor hit API/schema drift (`subtitles.data` expected object/map, API returned array) and returned no links. This is an extractor/library compatibility issue, not plugin classloading/registration failure.

InvidiousProvider also loaded/registered (`Invidious (https://inv.nadeko.net)`), but live search returned 0 (instance/API variability); not used as pass criterion.

## Exit criteria

**Met (with caveats):** At least one real community extension (DailymotionProvider v4) executed provider methods on desktop JVM (`load`/registration + `getMainPage` + `search` + `load` + `loadLinks` invocation).

**Caveats:**
- Real `.cs3` (DEX) cannot be loaded by current JVM URLClassLoader.
- Published companion `.jar` is JVM-loadable but missing `manifest.json`; loader needed manifest injected.
- Link extraction may still fail due to extractor/API drift.

## Incompatibilities (evidence)

| Incompatibility | Evidence | Impact |
|---|---|---|
| `.cs3` is DEX-only | `classes.dex` in `.cs3`, no JVM classes | URLClassLoader cannot execute real `.cs3` |
| `.jar` missing manifest | jar has no `manifest.json`; cs3 does | Current loader rejects published jar unless manifest supplied |
| Android plugin surface unsupported | Upstream `Plugin.load(Context)`, resources; (Dailymotion did not need) | Android-context/resource plugins blocked |
| WebViewResolver JVM stub | `WebViewResolver.jvm.kt` TODO | WebView-dependent extractors/providers fail |
| Extractor API drift | Dailymotion subtitles schema mismatch during link extraction | links may be empty despite plugin execution |
| No remote repo download/update | local only | cannot install real repo artifacts automatically |

## Recommended next tasks

1. Accept companion-JVM-jar loading path: if jar lacks manifest, read sibling `.cs3` manifest or support manifest sidecar / repo-metadata-driven className.
2. Keep `.cs3` DEX rejection explicit until Android-compat runtime exists (ADR-0012).
3. Fix extractor/schema drift issues (Dailymotion) and add JVM integration tests with fixture artifacts.
4. Add remote repo fetch/download with checksum verification.
