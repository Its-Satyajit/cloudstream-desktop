# M4.6.1 — Unofficial Runtime Deep Dive (evidence-based)

Date: 2026-12-09
Scope: investigation only (no app/runtime/dependency changes). Compared against M4.6 representative failures.

## 1) Exact revisions inspected

| Repo | URL | Branch | HEAD (exact) | Notes |
|---|---|---|---|---|
| cloudstream-desktop (ours) | https://github.com/Its-Satyajit/cloudstream-desktop | `experiment/m4-first-provider` | `6c713fc0858f2d844bcc9da4244406dfbfacab10` ("M4.5.3.2: document proxy hardening and isolation matrix evidence") | Working tree already dirty before this milestone (see git state below); no changes made. |
| cloudstream (official) | https://github.com/recloudstream/cloudstream.git | `master` | `4e4ab0848b455853c198e533392cbc7e491de469` ("Added auto skip intro/outro (#2618)") | local clone: `/tmp/opencode/refcheck/cloudstream` |
| cloudstream-desktop-unofficial | https://github.com/errorcode26/cloudstream-desktop-unofficial.git | `main` | `763372ac41038dafb5ac93f57b948664d244073c` ("feat(manga): add SkSL shader presets, adaptive resampling, and 1:1 density scaling") | local clone: `/tmp/opencode/refcheck/cloudstream-desktop-unofficial` |

Earlier pinned unofficial revision referenced by prior notes: `763372a...` is the same current HEAD (no drift observed).

## 2) License / attribution

- Unofficial: `LICENSE` = GNU GPL v3.0 (`Version 3, 29 June 2007`). Any code adoption must preserve GPL-compatible obligations and attribution; do not copy code without honoring license/notice requirements.
- Official: GPL-3.0 (per prior review; not re-audited deeply here).
- Our repo license unchanged by this investigation.

## 3) Our current architecture (evidence)

Key files:
- `plugin-worker/src/main/kotlin/com/example/cloudstream/desktop/plugins/dex/Dex2JvmConverter.kt` — external `dex2jvm` command runner (pinned converter id/version passed by request); no Gradle/build dep; timeout; validates output jar has `.class` entries; caches by output path/sha flow handled by caller/cache layer.
- `plugin-worker/src/main/kotlin/com/example/cloudstream/desktop/plugins/dex/DexCompatibilityPreflight.kt` — fail-closed preflight: rejects `requiresResources=true`; rejects forbidden Android/framework refs except allowlist `{android.content.Context, android.webkit.WebView, android.content.SharedPreferences, android.content/res/Resources, android.content/res/AssetManager, android.content/ContentResolver}`; detects native/JNI load refs; reports reasons (`requires_resources`, `android_api_refs`, `native_refs`).
- `plugin-worker/src/main/kotlin/com/example/cloudstream/worker/runtime/JvmPluginLoader.kt` — loads JVM-bytecode `.jar` plugins via isolated `URLClassLoader` (parent BasePlugin loader); reads `manifest.json` / sidecar; rejects `.cs3/.zip` DEX packages with ADR-0012 message (DEX path is handled by worker DEX load path, not this JVM loader); instantiates `BasePlugin`, sets filename, calls `load(Context())` for `Plugin`.
- `plugin-worker/src/main/kotlin/com/example/cloudstream/worker/WorkerMain.kt` — worker entry; no NewPipe initialization observed.
- `library/build.gradle.kts` — includes `com.github.teamnewpipe:NewPipeExtractor:v0.26.3` in `jvmCommonMain` (and JVM target uses it). 
- `library/src/jvmCommonMain/kotlin/com/lagradost/cloudstream3/extractors/YoutubeExtractor.jvmCommon.kt` — uses `org.schabi.newpipe.extractor.stream.StreamInfo.getInfo(watchUrl)` directly; no NewPipe downloader init.
- Desktop runtime path (prior milestones): worker process isolation + Bubblewrap + Landlock + systemd/cgroup resource limits + restricted public proxy over Unix-domain socket + `--unshare-net`; fail-closed preflight; explicit plugin activation.

M4.6 evidence (existing): `.scratch/plugin-compat-test/report.md|m46-compatibility-matrix.md|m46-root-cause-and-decision.md`.

## 4) Unofficial runtime — actual implementation (current source)

### 4.1 Plugin loading / DEX conversion
- `engines/cloudstream/plugin-runtime/src/main/kotlin/com/lagradost/runtime/api/DesktopPluginRuntime.kt` — thin wrapper: `loadPlugin(file)` delegates to `ExtensionLoader.loadJar(file)`.
- `engines/cloudstream/plugin-runtime/src/main/kotlin/com/lagradost/runtime/loader/ExtensionLoader.kt` — central loader. Key behaviors (by inspection):
  - `loadJar(...)` refuses direct in-process load when sandbox isolation is active (`sandboxLoadInterceptor` set) -> throws `SecurityException` ("permanently forbidden when sandbox isolation is active"). Supports sandbox interceptor path; otherwise loads in-process.
  - Uses `PluginDexTranspiler.transpileOrVerify(...)` to obtain JVM jar + metadata.
  - Runs `PluginSecurityVerifier.verifyJar(...)` before classloading.
  - Classloading: `SafePluginClassLoader` (parent gate) + `CompatPluginClassLoader` (URLClassLoader over jar). Scans class entries, applies `PluginBytecodeTransformer`/compat behaviors (see below), tracks classloader->jar mappings.
  - Instantiates plugin (`getDeclaredConstructor().newInstance()` as `BasePlugin`), sets runtime fields, calls `initializePlugin`.
  - `initializePlugin(...)`: if `Plugin`, creates desktop plugin context (`DesktopContextProvider.createPluginContext`) and calls `pluginInstance.load(pluginContext)`; else `load()`. Syncs network clients (`PluginDiscoveryScanner.synchronizePluginNetworkClients`) and resets circuit breaker.
- `engines/cloudstream/plugin-runtime/src/main/kotlin/com/lagradost/runtime/loader/PluginDexTranspiler.kt` — transpile/verify + cache:
  - Cache layout under plugin cache/prepared-updates (`runtimeCacheDirectory` / `preparedUpdateCache`, SHA-256 keyed). Tracks `.d2j_failed` markers and clears them.
  - Reads `manifest.json` from archive (pluginClassName/internalName/name). Supports cached secure/jvm jar reuse; validates transformer version stamp (`META-INF/shadowui.version` == `PluginBytecodeTransformer.CACHE_VERSION`) and class presence.
  - On miss/stale: converts DEX->JVM jar via `com.lagradost.runtime.dex.DexConverter` (Java, `engines/cloudstream/plugin-runtime/src/main/java/com/lagradost/runtime/dex/DexConverter.java` exists; not fully read here) then applies `PluginBytecodeTransformer.transform(...)` as needed; writes failure markers on failure.
  - Returns `TranspiledPluginInfo` and then security-verifies jar.
- `engines/cloudstream/plugin-runtime/src/main/kotlin/com/lagradost/runtime/loader/PluginBytecodeTransformer.kt` — ASM bytecode transformer (large, ~622 lines). Header/comments indicate: single-pass verify+rewrite+stamp; fixes mangled names/method resolution issues; rewrites/normalizes some calls; handles Android-framework class references defensively (e.g. `isAndroidFrameworkClass` helper present). Also used to make cache compatible with transformer version. (Detailed per-rule audit not completed line-by-line.)
- `engines/cloudstream/plugin-runtime/src/main/java/com/lagradost/runtime/dex/DexConverter.java` — DEX converter implementation exists (Java). Exact tool/library used inside (d8/dex2jar/etc.) not fully inspected in this pass; must be confirmed before adoption.

### 4.2 Classloading / stubs / security
- `CompatPluginClassLoader` (present) — compat classloader; README-claims not trusted, but code exists. Purpose per name: compatibility/loading for transformed plugin jars.
- `SafePluginClassLoader` (present) — gates/blocks dangerous/unwhitelisted loads (inspected partially via context search; contains ghost-cache/security behavior).
- `engines/cloudstream/plugin-runtime/src/main/kotlin/com/lagradost/runtime/loader/stubs/RequestsStub.kt` — attaches global `app.baseClient` to plugin `Requests` instances when missing CF killer/interceptors; keeps weak set `syncedClients` and can resync all. This is a concrete runtime wiring for HTTP clients used by plugins.
- `engines/cloudstream/plugin-runtime/src/main/kotlin/com/lagradost/runtime/loader/stubs/*` also includes `PluginFileSecurityStub`, `ReflectionStub`, `RuntimeStub`, `SystemStub`, `URLStub` (names only; behavior not fully audited).
- `PluginSecurityVerifier.kt` — verifies jars (trusted/untrusted modes); called by transpiler.
- `PluginSecurityPolicy.kt` / executor / circuit breaker present (`SafePluginInvoker`, `PluginCircuitBreaker`, `PluginDispatcher`).

### 4.3 Android stubs (actual files)
`engines/cloudstream/android-stubs/src/main/java/android/...` contains 102 Java/Kotlin stub files (counted). Relevant to M4.6 blocked refs (files exist):
- `android/app/Activity.java`, `android/app/Dialog.java`, `android/app/AlertDialog.java`
- `android/animation/*` (`Animator`, `AnimatorListenerAdapter`, `ValueAnimator`, `TimeInterpolator`, `TypeEvaluator`) and `android/view/animation/*`
- `android/content/Intent.java`, `android/content/SharedPreferences.java`, `android/content/DialogInterface.java`
- `android/content/res/Resources.java`, `AndroidXmlResourceParser.kt`, `XmlResourceParser.java`
- `android/graphics/Typeface.java`, `android/graphics/drawable/*` (`Drawable`, `ColorDrawable`, `GradientDrawable`, `RippleDrawable`)
- `android/os/Bundle.java`

**Important:** file existence != functional Android compatibility. No behavioral audit was performed for these stubs. They may be minimal/no-op desktop shims.

### 4.4 Network / NewPipe / downloader initialization (critical)
- `desktop-app/src/main/kotlin/com/lagradost/cloudstream3/desktop/init/NetworkInit.kt`:
  - initializes cookie vault + global NiceHttp clients (`NetworkConfig.updateGlobalNetworkClients()`), restores cookies.
  - **initializes NewPipe globally**: `org.schabi.newpipe.extractor.NewPipe.init(com.lagradost.cloudstream3.desktop.network.NewPipeDownloader.getInstance())` (line ~33). This happens during desktop network init.
  - also patches Jackson mapper / WebView/Cookie handlers.
- `desktop-app/src/main/kotlin/com/lagradost/cloudstream3/desktop/network/NewPipeDownloader.kt`:
  - implements `org.schabi.newpipe.extractor.downloader.Downloader` using OkHttp.
  - sets UA, forwards headers/method/body, maps HTTP 429 to `ReCaptchaException`.
  - singleton `init/getInstance`.
- `desktop-app/src/main/kotlin/com/lagradost/cloudstream3/desktop/sandbox/worker/PluginWorkerMain.kt`:
  - also initializes network and NewPipe in worker process: `NetworkConfig.updateGlobalNetworkClients()` then `NewPipe.init(NewPipeDownloader.getInstance())` (line ~100). Also sets `onPersistKeyOverride` bridges and WebView handler.

Dependency evidence:
- `desktop-app/build.gradle.kts` includes `implementation(libs.newpipeextractor)` and OkHttp.
- `gradle/libs.versions.toml`: `newpipeextractor = "v0.26.3"`, module `com.github.teamnewpipe:NewPipeExtractor`.

### 4.5 Official CloudStream reference (same concern)
- `app/src/main/java/com/lagradost/cloudstream3/DownloaderTestImpl.kt` — NewPipe `Downloader` impl over OkHttp (same pattern, UA differs slightly).
- `app/src/main/java/com/lagradost/cloudstream3/CommonActivity.kt` calls `NewPipe.init(DownloaderTestImpl.getInstance())` (line ~254).
- Official library also contains YouTube extractor code paths using NewPipe (`library/src/commonMain/.../extractors/YoutubeExtractor.kt` / platform variants present in repo).

## 5) M4.6 problem analysis (mapped to evidence)

### 5.1 YouTubeProvider v1 — `Search failed: downloader is null` (highest priority)
Observed (our M4.6): loads/registers; search fails `WorkerCallException: Search failed: downloader is null`.

Our evidence:
- Our library bundles NewPipeExtractor (`library/build.gradle.kts`, jvmCommonMain) and `YoutubeExtractor.jvmCommon.kt` calls `StreamInfo.getInfo()` which depends on NewPipe being initialized.
- Our worker (`plugin-worker/src/main/kotlin/com/example/cloudstream/worker/WorkerMain.kt`) has **no NewPipe initialization**. No `NewPipe.init` / downloader anywhere in `plugin-worker/src/main` or `library/src`.
- Official initializes NewPipe globally (`CommonActivity` -> `NewPipe.init(DownloaderTestImpl.getInstance())`).
- Unofficial initializes NewPipe in both desktop init and sandbox worker (`NetworkInit.kt`, `PluginWorkerMain.kt`) with `NewPipeDownloader`.

What is *exactly* null (best evidence, not bytecode-proven):
- The thrown message is `"downloader is null"`. NewPipe's `Downloader`/service access pattern commonly throws this when `NewPipe.init(...)` was not called (global singleton not set). This matches exactly the missing-init gap. I did **not** decompile YouTubeProvider v1 bytecode in this pass, and `rg` did not find the literal in checked repos, so the exact throw site inside NewPipe/plugin remains **not bytecode-proven**.

Root-cause classification:
- **Most likely root cause (high confidence):** missing NewPipe downloader initialization in our worker/runtime before plugin search uses NewPipe-based extraction/provider path.
- **Not supported by evidence:** missing dependency alone (we already depend on NewPipeExtractor in library), fake downloader need, or Android UI dependency.

Security/licensing implications:
- NewPipeExtractor is already a project dependency in our library and in unofficial; version alignment needed (we use v0.26.3 in library; unofficial also v0.26.3).
- Downloader uses OkHttp and must respect our restricted networking model. In our architecture, plugin network must remain mediated by worker restricted proxy / existing network controls; do not give unrestricted network.
- No Android Context/UI required for downloader itself.

Smallest plausible fix direction (for later milestone, not implemented): initialize NewPipe with a desktop/worker-safe `Downloader` backed by our controlled HTTP client in worker startup (and/or shared runtime init) before provider execution; keep it generic. Must be validated against worker network isolation (`--unshare-net` + proxy) and not bypass policy.

### 5.2 TwitchProvider v2 — details fail `Could not load page, please try again.`
Observed (our M4.6): load/register/search(38) PASS; details fail with generic `WorkerCallException: Load details failed: Could not load page, please try again.` No stack captured.

Evidence gathered now:
- No matching implementation/string traced in our codebase; message likely originates from provider/plugin remote/page logic.
- Unofficial has no Twitch-specific runtime fix identified by name/path scan; it does provide richer HTTP/client stubs (`RequestsStub` attaches global baseClient) and WebView/cookie handling, but no proof this fixes Twitch.
- Our worker uses restricted public proxy + `--unshare-net`; Twitch may require specific headers/cookies/region/endpoint behavior or may fail on page fetch/parse.

Root cause: **inconclusive**.
Next evidence needed (safe): reproduce with full exception chain/stack capture in worker (including cause type, URL class only/redacted), compare request path/headers behavior against official expectations; confirm whether page fetch returned blocked/challenge/empty.

### 5.3 InvidiousProvider v9 — zero results (inconclusive)
Observed: load/register/search returned 0 results, no crash.
Likely causes: instance selection/query/API variability/rate-limit; not a proven runtime incompatibility. Needs known-good instance/query reproduction with captured response metadata.

### 5.4 Android/resource-blocked plugins (CineStream, AniChan, AnimeWorld)
Our preflight (evidence): blocks `requiresResources=true` and Android/framework refs outside tiny allowlist; detects native refs. This matches M4.6 blocks.

Unofficial difference:
- Has broad Android stub package (102 files) including Activity/Dialog/AlertDialog/animation/SharedPreferences/Resources/Typeface/Drawable/Intent/Bundle/XmlResourceParser/Theme etc., plus bytecode transformer and security/runtime stubs.
- This can *reduce class-resolution failures* for some plugins, but functional correctness is unknown. Many stubs are likely no-op; UI/resource semantics cannot be genuinely reproduced on desktop.

Classification for M4.6 refs:

| Ref/class area | Unofficial | Functional desktop equivalent? | Classification | Our status |
|---|---|---|---|---|
| android.app.Activity / Dialog / AlertDialog | stub files exist | No (real UI) | Android UI-only / unsafe to fake | blocked (correct) |
| android.animation/* / view.animation/* | stubs exist | Partial/no-op possible | UI/animation-only; low value | blocked |
| android.content.SharedPreferences | stub exists | Possible limited desktop mapping, but semantics/security/storage differ | risky limited stub (needs careful design) | blocked |
| android.content.res.Resources/Theme/XmlResourceParser | stubs exist | No for real Android resources; `requiresResources=true` especially unsafe | Android resource-dependent / unsupported | blocked |
| android.graphics.Typeface/Drawable/Ripple/Gradient/ColorDrawable | stubs exist | Visual-only/no-op | UI-only | blocked |
| android.content.Intent / Bundle | stubs exist | Partial for data containers (Bundle) possible; Intent navigation is Android-only | mixed: Bundle maybe safe-limited, Intent UI/system | blocked |
| android.webkit.WebView | our allowlist already includes type ref; unofficial also has WebView stubs/handlers | only via explicit desktop integration | desktop-compatible only with explicit controlled impl | currently allowlisted as ref but not a full browser runtime |
| android.content.Context | allowed in our preflight; loader passes `Context()` | can be a minimal host context | safe limited stub only if minimal and audited | allowed/minimal |

## 6) DEX transformation / conversion comparison

| Area | Ours | Unofficial | Evidence |
|---|---|---|---|
| Converter | external `dex2jvm` cmd (`Dex2JvmToolRunner`), pinned version/id, timeout, jar sanity check | `DexConverter.java` + `PluginDexTranspiler.kt` orchestrates conversion and caching | ours: `Dex2JvmConverter.kt`; unofficial: `PluginDexTranspiler.kt`, `DexConverter.java` |
| Caching | conversion cache/result model (`DexConversionCache` exists) + output sha/source sha | prepared-updates SHA-256 dir, `.d2j_failed` markers, transformer version stamp, class presence checks | both have cache; unofficial more elaborate |
| Bytecode rewrite | none in our worker preflight/converter path (converter external) | ASM `PluginBytecodeTransformer` (mangled names, compat rewrites, security-aware visitors) | unofficial may fix some dex2jar/loader quirks; also increases attack/maintenance surface |
| Verification | preflight structural/ref checks + jar sanity; fail-closed | `PluginSecurityVerifier.verifyJar` + transformer + trusted/untrusted modes | unofficial richer but more complex |
| Class loading | URLClassLoader parent BasePlugin loader (JVM jar path) / DEX path separate | Safe+Compat classloaders, stubbed/rewritten graph, optional sandbox interceptor | unofficial broader compat; ours simpler/fail-closed |

## 7) Runtime/service initialization comparison

| Service | Ours | Unofficial | M4.6 impact |
|---|---|---|---|
| NewPipe downloader | not initialized in worker | initialized in desktop init and sandbox worker | **Directly explains YouTube failure mode** (high confidence) |
| HTTP client wiring | restricted proxy/worker-managed; no RequestsStub equivalent observed | `RequestsStub.attachGlobalBaseClient` + global NiceHttp clients | may affect plugins expecting app base client; needs careful mapping to restricted proxy model |
| Cookie/WebView handlers | not in this path (desktop has playback/UI; worker isolated) | desktop init sets WebView/Cookie handlers; worker also sets WebView handler | possibly relevant for CF/challenge flows; risky to import blindly |
| Plugin context | `Plugin.load(Context())` with minimal `android.content.Context` | `DesktopContextProvider.createPluginContext(...)` + sets resources/activity | richer compat; increases Android-surface area |

## 8) Security analysis

- Unofficial improves compatibility by *expanding* reachable surface: more stubs, ASM rewriting, runtime hooks, WebView handlers, NewPipe/network initialization. This is acceptable only if each addition is bounded and preserves isolation.
- Our non-negotiables (must keep): out-of-process plugin execution, Bubblewrap, Landlock, systemd/cgroup limits, restricted proxy, `--unshare-net`, fail-closed preflight, explicit plugin activation.
- **Do not import** unofficial's Windows-specific AppContainer assumptions into Linux runtime.
- **Do not weaken** `--unshare-net`/proxy/preflight to make plugins pass.
- NewPipe downloader init is compatible with our model only if its HTTP stack is routed through/consistent with worker-restricted networking policy (or uses existing controlled client). A direct unrestricted OkHttp path would be a boundary violation.
- Broad Android stubs (Activity/Dialog/Resources/WebView/etc.) create silent partial behavior; prefer explicit unsupported over fake-success.

## 9) Unknowns / needed evidence

1. Bytecode-proven throw site for YouTubeProvider v1 `downloader is null` (decompile `.cs3` classes.dex / converted jar; locate exact call).
2. Whether failing path is NewPipeExtractor init missing vs plugin-local downloader field.
3. Twitch details full stack trace and failing request class (host/path category, status) under our restricted proxy.
4. Which unofficial DexConverter backend is used and its security posture.
5. Which Android stubs are behaviorally sufficient vs no-op for real plugins (would require targeted fixtures).

## 10) Evidence-backed adoption recommendations (summary)

Adopt (small, generic, security-preserving):
- Add NewPipe downloader initialization in worker/runtime bootstrap using a controlled client compatible with restricted proxy policy; gate behind existing runtime path; add test/assertion for initialized state. (addresses M4.6 YouTube failure mode).
- Improve worker exception reporting to include exception class + cause chain (redacted) for plugin call failures (needed for Twitch diagnosis).

Consider (only with bounded scope):
- Minimal Requests/app-client wiring equivalent *if* proven required and routed through restricted proxy.
- Transformer/cache hardening ideas (version stamp/failure markers) only where they solve a demonstrated failure without broadening accepted API surface.

Do NOT adopt now:
- Broad Android stub pack as compatibility default.
- Treating class existence as support.
- Bytecode rewrites that silently emulate Android UI/resources.
- Any sandbox/proxy/`--unshare-net` weakening.
- Windows AppContainer-specific runtime code paths.

## Sources inspected (primary)

Our:
- `.scratch/plugin-compat-test/report.md`
- `.scratch/plugin-compat-test/m46-compatibility-matrix.md`
- `.scratch/plugin-compat-test/m46-root-cause-and-decision.md`
- `plugin-worker/src/main/kotlin/com/example/cloudstream/desktop/plugins/dex/Dex2JvmConverter.kt`
- `plugin-worker/src/main/kotlin/com/example/cloudstream/desktop/plugins/dex/DexCompatibilityPreflight.kt`
- `plugin-worker/src/main/kotlin/com/example/cloudstream/worker/runtime/JvmPluginLoader.kt`
- `plugin-worker/src/main/kotlin/com/example/cloudstream/worker/WorkerMain.kt`
- `library/src/jvmCommonMain/kotlin/com/lagradost/cloudstream3/extractors/YoutubeExtractor.jvmCommon.kt`
- `library/build.gradle.kts`

Official (`/tmp/opencode/refcheck/cloudstream`, 4e4ab08):
- `app/src/main/java/com/lagradost/cloudstream3/DownloaderTestImpl.kt`
- `app/src/main/java/com/lagradost/cloudstream3/CommonActivity.kt` (NewPipe.init call)

Unofficial (`/tmp/opencode/refcheck/cloudstream-desktop-unofficial`, 763372a):
- `desktop-app/src/main/kotlin/com/lagradost/cloudstream3/desktop/init/NetworkInit.kt`
- `desktop-app/src/main/kotlin/com/lagradost/cloudstream3/desktop/network/NewPipeDownloader.kt`
- `desktop-app/src/main/kotlin/com/lagradost/cloudstream3/desktop/sandbox/worker/PluginWorkerMain.kt`
- `engines/cloudstream/plugin-runtime/src/main/kotlin/com/lagradost/runtime/api/DesktopPluginRuntime.kt`
- `engines/cloudstream/plugin-runtime/src/main/kotlin/com/lagradost/runtime/loader/ExtensionLoader.kt`
- `engines/cloudstream/plugin-runtime/src/main/kotlin/com/lagradost/runtime/loader/PluginDexTranspiler.kt`
- `engines/cloudstream/plugin-runtime/src/main/kotlin/com/lagradost/runtime/loader/PluginBytecodeTransformer.kt`
- `engines/cloudstream/plugin-runtime/src/main/kotlin/com/lagradost/runtime/loader/CompatPluginClassLoader.kt`
- `engines/cloudstream/plugin-runtime/src/main/kotlin/com/lagradost/runtime/loader/SafePluginClassLoader.kt`
- `engines/cloudstream/plugin-runtime/src/main/kotlin/com/lagradost/runtime/loader/stubs/RequestsStub.kt`
- `engines/cloudstream/plugin-runtime/src/main/kotlin/com/lagradost/runtime/security/PluginSecurityVerifier.kt`
- `engines/cloudstream/plugin-runtime/src/main/java/com/lagradost/runtime/dex/DexConverter.java` (presence)
- `engines/cloudstream/android-stubs/src/main/java/android/**` (file inventory)
- `desktop-app/build.gradle.kts`, `gradle/libs.versions.toml`, `LICENSE`
