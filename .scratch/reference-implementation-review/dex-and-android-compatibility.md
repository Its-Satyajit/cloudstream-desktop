# DEX and Android compatibility

## Our current state (evidence)

- DEX path: `DexCompatibilityPreflight` (accepts DEX 035, rejects forbidden android/dalvik refs except explicit allowlist like `android.content.Context`), `Dex2JvmToolRunner` (external `dex2jvm` cmd, timeout, validates output jar has classes, hashes source/output), `DexConversionCache` (keyed by source sha256 + converter id/version/command), worker opt-in `--dex-enabled --dex-converter-cmd --dex-converter-version --dex-work-dir`.
- Sandbox: conversion/load runs in worker under Bubblewrap+resource limits; restricted proxy only when enabled; no `--unshare-net` removal.
- Proven: ArchiveOrg/InternetArchive DEX path previously; this session verified DailymotionProvider v4 preflight+conversion+load+register+search+details in restricted sandbox.
- Limitation: Dailymotion links failed due extractor schema drift (not DEX/Android).

## Official CloudStream (what plugins expect)

- ABI: `BasePlugin.load()` / `Plugin.load(Context)`; `registerMainAPI`/`registerExtractorAPI`; `MainAPI.search/load/loadLinks/getMainPage`; extractor `loadExtractor` / `ExtractorApi.getUrl`.
- Common real-provider needs (observed across our inspected official plugins): Kotlin stdlib/coroutines, CloudStream models/utils, OkHttp/NiceHttp, Jackson/Kotlinx serialization, no Android resources. Android `Context/Resources/WebView` appear in some plugins, but many official providers do not need them.

## Desktop Unofficial approach

- Uses `dex2jar` (`de.femtopedia.dex2jar:dex-tools:2.4.38`) to transpile DEX, then ASM `PluginBytecodeTransformer` to verify/rewrite bytecode and generate “ghost stubs” for missing refs; loads via `SafePluginClassLoader` with stubbed system/reflection/URL/file behaviors.
- Ships broad `android-stubs` (Context, SharedPreferences, Resources, Base64, Log, Handler/Looper, Bundle/Intent/Uri, view/graphics/webkit-ish classes etc.) and desktop `DesktopContextProvider`.
- Caches converted artifacts; has security verifier/policy and execution circuit breaker.

### Comparison

| Topic | Unofficial | Ours | Verdict |
|---|---|---|---|
| Converter | dex2jar in-process library | external `dex2jvm` CLI (pinned commit) | Keep dex2jvm; in-process dex2jar is a supply-chain/sandbox-surface change. |
| Missing refs | ASM rewrites + ghost stubs | fail-closed preflight (allowlist) | Ours safer. Add targeted compat only with evidence. |
| Android API coverage | broad stubs | minimal (`Context` placeholder) | Selectively adapt only needed methods/classes. |
| Verification | security verifier + transform | preflight + output jar class check + hashes | Worth adding: post-convert class/path sanity & structured reason codes (already partly). |
| Caching | present | present (`DexConversionCache`) | Already implemented. |
| Resources (`requiresResources=true`) | some support/stubs | not supported | Not applicable until a real needed provider requires it. |

## Android APIs actually needed (evidence-based)

- **Needed now (proven):** `BasePlugin.load()`, provider registration, no-op/placeholder `android.content.Context` type compatibility for some artifacts; CloudStream API models/utils.
- **Maybe needed later (only when a real provider requires):** limited `Context` methods, `android.util.Base64/Log`, `SharedPreferences`-like settings surface, simple `Uri/Bundle` value holders. Must be fail-clear/no-fake-success.
- **Not to emulate speculatively:** full Activity/Fragment/View/WebView runtime, Resources/AssetManager, PackageManager, Services/Notifications/media-session, dynamic classloading hacks. WebView is a separate milestone.

## Failure seen in this milestone

- DailymotionProvider v4: DEX/Android compat **not** the blocker. Conversion/load/registration succeeded. Failure was extractor JSON schema drift (subtitles.data array). This confirms “don’t add Android stubs” for this case.

## Adoption candidates (DEX/Android)

1. **Worth adapting:** normalize/expand preflight diagnostics (list offending refs + suggested category) — low risk.
2. **Worth investigating:** dex2jar-vs-dex2jvm parity corpus test (offline, fixtures) to measure conversion quality; keep converter pluggable but default to pinned dex2jvm.
3. **Not now / unsafe:** ghost-stub generation, broad Android stubs, auto-rewriting provider bytecode to fake missing APIs.
