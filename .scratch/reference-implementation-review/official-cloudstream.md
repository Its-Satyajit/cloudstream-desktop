# Official CloudStream (reference)

- Repo: https://github.com/recloudstream/cloudstream
- Inspected revision: `4e4ab0848b455853c198e533392cbc7e491de469` (`Added auto skip intro/outro (#2618)`)
- License: GPL-3.0 (`LICENSE`)
- Inspection method: source read (no build/run)

## Plugin ABI (actual)

- `library/src/commonMain/kotlin/com/lagradost/cloudstream3/MainAPI.kt`
  - `abstract class MainAPI` is the provider contract. Key overridable suspend methods: `getMainPage(page, request)`, `search(query, page)` (default delegates to `search(query)`), `search(query)`, `quickSearch(query)`, `load(url)`, `loadLinks(data, isCasting, subtitleCallback, callback)`, `extractorVerifierJob(extractorData)`, `getLoadUrl(name,id)`.
  - Holds provider metadata/capabilities (`name`, `mainUrl`, `lang`, `supportedTypes`, `hasMainPage`, etc.) and helper constructors for Search/Load responses.
- `library/src/commonMain/kotlin/com/lagradost/cloudstream3/plugins/BasePlugin.kt`
  - Cross-platform plugin base. `registerMainAPI(element)` sets `element.sourcePlugin = this.filename`, adds to `APIHolder.allProviders` / plugin mapping. `registerExtractorAPI(element)` adds to `extractorApis`. Lifecycle: `load()` / `beforeUnload()`. Manifest model: `name`, `pluginClassName`, `version`, `requiresResources`.
- `app/src/main/java/com/lagradost/cloudstream3/plugins/Plugin.kt` (Android)
  - `abstract class Plugin : BasePlugin()` adds `load(context: Context)` (default delegates to `load()`), `resources: Resources?`, `openSettings`, `registerVideoClickAction(...)`. Android/UI-coupled.
- `app/src/main/java/com/lagradost/cloudstream3/plugins/PluginManager.kt`
  - Android runtime manager. Loads `.cs3`/zip via `PathClassLoader` (dalvik), reads manifest, sets `filename/resources`, instantiates `pluginClassName`, calls `load(activity)` for `Plugin` or `load()` for `BasePlugin`; tracks loaded plugins/classloaders, unloads, online/local update+hot-reload, oat cleanup. Uses Android `Context/Resources/PackageManager` for resource-backed plugins.

## Extractors / loading

- `library/src/commonMain/kotlin/com/lagradost/cloudstream3/utils/ExtractorApi.kt`
  - `ExtractorApi` base (`name`, `mainUrl`, `requiresReferer`, `getUrl(...)`). `loadExtractor(url, referer?, subtitleCallback, callback)` normalizes/unshortens URL and iterates `extractorApis` (reverse order, newest priority), matching by mainUrl/schema-stripped prefix; catches per-extractor errors, rethrows `CancellationException`.
- Built-in extractors live under `library/src/commonMain/kotlin/com/lagradost/cloudstream3/extractors/` (e.g. `Dailymotion.kt`).
- Stream/subtitle models: `ExtractorLink`/`newExtractorLink`, `SubtitleFile`/`newSubtitleFile`, qualities/types defined in extractor/utils models.

## Network / platform

- `app` / common networking uses OkHttp/NiceHttp (`com.lagradost.cloudstream3.network`); WebView resolver is expect/actual (`WebViewResolver.kt` expect, platform actuals). User-agent/headers are carried through request/extractor/link models.
- `base64Decode/Encode` helpers in `MainAPI.kt` (used by providers).

## Android-specific vs provider-essential

- Provider-essential (desktop/JVM-relevant): `BasePlugin` + `MainAPI` + extractor API + request/response models + `loadExtractor` + HTTP client.
- Android/UI/optional: `Plugin.load(Context)`, `Resources`, `openSettings`, `VideoClickAction` registration, `PackageManager` resource loading, activity/service/media-session/notifications, WebView-based flows (only some providers/extractors), download/OAT/update UX in `PluginManager`.

## Failure handling (observed)

- Plugin load: guarded with logging/toasts; failed plugin does not block others (manager iterates and catches).
- Extractor: per-extractor try/catch, continues/fails soft; cancellation rethrown.
- Provider methods: callers generally handle null/exception per API call.

## Implication for our port

- The stable provider ABI to target is `BasePlugin/MainAPI/ExtractorApi` + response/link models. Android `Plugin(Context/Resources)` is compatibility surface, not required for many real providers (matches our M4.5 findings).
