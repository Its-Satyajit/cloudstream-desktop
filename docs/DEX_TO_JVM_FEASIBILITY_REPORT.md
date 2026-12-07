# DEX-to-JVM Feasibility Report (Experimental Spike)

Branch: `experiment/dex2jvm-spike`  
Date: 2026-12-07  
Status: **Experimental feasibility investigation only. Not a production feature.**

## Objective

Determine whether raw CloudStream `.cs3` extensions containing Android DEX bytecode can be translated into executable JVM bytecode and loaded by the existing desktop extension runtime.

## Environment

- Kotlin 2.2.0, Java 21, Gradle 9.6.0 (repo toolchain)
- Existing URLClassLoader-based plugin runtime (`JvmPluginLoader`) + manifest sidecar support (`78612c1`)
- Explicit JVM `WebViewResolver` failure already implemented (no fake success)
- dex2jvm cloned from `https://github.com/kksimp/dex2jvm` and built locally (`bash build.sh`, JDK 21)

## Artifacts (real, official)

Source: `https://raw.githubusercontent.com/recloudstream/extensions/master/repo.json` -> `https://raw.githubusercontent.com/recloudstream/extensions/builds/plugins.json`

| Artifact | SHA-256 | Size |
|---|---|---:|
| DailymotionProvider.cs3 (v4) | `9036525a64e8b3c8fe04f94e9fe89a744c13d69af684ed0d2ad2a7eb0f332cd9` | 11472 |
| DailymotionProvider.jar (companion) | `542c325f2e1e1f61db60952d161325b62ff58712b1b2020e6df50727fdd03bf2` | 49791 |
| InternetArchiveProvider.cs3 (v1) | `54f3de560bebeff2e4a10d1163f6146313c59061d21c3a230125611f01b531eb` | 28037 |
| InternetArchiveProvider.jar (companion) | `765f2f7664630c343420019ee86345451f5c950177b0f0319623282bde9bd58f` | 125513 |

Container inspection:
- Both `.cs3` files are zip archives containing only `manifest.json` + `classes.dex` (single DEX, no multidex).
- DEX header: `dex\n035` (DEX 035) for both.
- Dailymotion manifest: `{"requiresResources": false, "version": 4, "pluginClassName": "recloudstream.DailymotionPlugin", "name": "DailymotionProvider"}`
- Internet Archive manifest: `{"requiresResources": false, "version": 1, "pluginClassName": "recloudstream.InternetArchivePlugin", "name": "InternetArchiveProvider"}`

## dex2jvm tool assessment

- Repo: `kksimp/dex2jvm` (Apache-2.0, NOTICE present). Pure Java, no runtime deps. Built with JDK 21.
- Build output: `build/dex2jvm.jar`, `build/dex2jvm-verify.jar`.
- Claimed support (README): DEX -> JVM class files (class file version 52), StackMapTable frames, 64KB method limit handling, R8-minified shapes, invoke-custom/polymorphic/method-handle/method-type, metadata/annotations/generics/signatures/InnerClasses/EnclosingMethod/Exceptions/MethodParameters/AnnotationDefault/LineNumberTable/SourceFile, deterministic parallel, CLI accepts apk/apkm/xapk/apks/bare `.dex`. Bundled Android API 36 class hierarchy index (4946 classes) when no Android SDK present; `--classpath` can override.
- Comparison (requested):
  - **dex2jar**: mature DEX->JVM translator but historically weaker on modern DEX/R8/Kotlin metadata/verification edge cases (not re-benchmarked here).
  - **Enjarify**: older DEX->JVM translator, Python-based, slower/less active for modern DEX patterns.
  - **JADX**: **decompiler** (DEX->Java source), not a runtime bytecode translator; cannot produce executable JVM classes for this use case.
- Limitation note: dex2jvm has limited in-repo semantic tests (`tests/semantic/run.sh`, `gen_ctorspill.py`); docs mention Dalvik/ART semantic gaps (e.g. lock/monitor identity) and README states "only as safe as the inputs you feed it".

## Conversion

Commands (see `scripts/dex2jvm-spike.sh`):

```bash
unzip -p DailymotionProvider.cs3 classes.dex > DailymotionProvider.classes.dex
java -jar /tmp/dex2jvm/build/dex2jvm.jar DailymotionProvider.classes.dex DailymotionProvider.dex2jvm.jar
# [dex2jvm] library: bundled Android API 36 index (4946 classes; no Android SDK found)
# [dex2jvm] 14 classes -> DailymotionProvider.dex2jvm.jar in 157 ms

unzip -p InternetArchiveProvider.cs3 classes.dex > InternetArchiveProvider.classes.dex
java -jar /tmp/dex2jvm/build/dex2jvm.jar InternetArchiveProvider.classes.dex InternetArchiveProvider.dex2jvm.jar
# [dex2jvm] 33 classes -> InternetArchiveProvider.dex2jvm.jar in 206 ms
```

No conversion errors reported. No silent partial conversion observed (class inventories compared; no missing classes).

## Class inventory comparison

### DailymotionProvider
- Companion jar: 13 classes. Translated: 14 classes.
- Missing in translated: **none**.
- Extra in translated: `recloudstream/DailymotionProvider$$ExternalSyntheticLambda0.class` (1 class; synthetic lambda representation difference).
- Core classes present in both: `DailymotionPlugin`, `DailymotionProvider`, `VideoDetailResponse`, `VideoItem`, `VideoSearchResponse`, `getMainPage$1`, `getMainPage$$inlined$tryParseJson$1`, `search$1`, `search$$inlined$tryParseJson$1`, `load$1`, `load$$inlined$tryParseJson$1`, `loadLinks$1`, `toLoadResponse$2`.

### InternetArchiveProvider
- Companion jar: 23 classes. Translated: 33 classes.
- Missing in translated: **none**.
- Extra in translated: 10 `$$ExternalSyntheticLambda*` classes (provider/mediafile/searchentry lambdas; MetadataResult lambdas 0-6). Synthetic representation difference; no missing original classes.

## Android dependency analysis

Static string/ref scan (`scripts/dex2jvm_spike_compare.py`): no `android.*`/`androidx.*`/`dalvik.*`/WebView/SharedPreferences/ContentResolver/getSystemService refs found in companion or translated class payloads, except R8 synthesis annotation string `com/android/tools/r8/annotations/SynthesizedClassV2` in translated jars (tooling annotation, not Android runtime API call).

Manifest/runtime evidence: both extensions `requiresResources:false`; plugin classes extend `BasePlugin` (no `Plugin.load(Context)` path). No Android runtime shims were added.

## Execution results (actual runtime, desktop JVM)

Harness: existing `JvmPluginLoader` + URLClassLoader on desktop `installDist` classpath. Translated jar renamed to provider jar name and placed beside original `.cs3` manifest sidecar (so loader can resolve manifest; no production loader changes).

### DailymotionProvider (translated DEX)
- Load/register: `PluginLoadResult.Success` (`manifestName=DailymotionProvider`, `manifestVersion=4`)
- Log: `INFO PluginInstance: Adding Dailymotion (https://api.dailymotion.com) MainAPI`
- `getMainPage(Popular,1)`: **OK** (26 items)
- `search("music",1)`: **OK** (26 items)
- `load(first.url)`: **OK** (`MovieLoadResponse`, name/url/plotLen populated)
- `loadLinks(...)`: **executed, returned true**, 0 links/subs (same limitation as companion path; caused by known Dailymotion extractor API/schema drift, not translation/load failure)

### InternetArchiveProvider (translated DEX)
- Load/register: `PluginLoadResult.Success` (`manifestName=InternetArchiveProvider`, `manifestVersion=1`)
- Log: `INFO PluginInstance: Adding Internet Archive (https://archive.org) MainAPI`
- Registered provider name: `Internet Archive`
- `search("night of the living dead",1)`: **OK** (26 items, first "Ruth: A Love Story | Ruth 1-4")

## Pass/fail against acceptance criteria

| Criterion | Result |
|---|---|
| Real `.cs3` DEX converted | PASS (both extensions) |
| Translated classes pass JVM verification / load | PASS (loaded by URLClassLoader/JVM, no verification errors observed) |
| Provider loaded | PASS (both) |
| Provider initializes successfully | PASS (`BasePlugin.load()` registered MainAPI) |
| At least one real provider operation executes | PASS (Dailymotion main/search/load/loadLinks executed; InternetArchive search executed) |
| Results compared against known-good JVM companion | PASS (same provider registration and successful operations; class inventory compared; extra synthetic lambdas only) |

**Caveat:** Passing verification/loading alone does not prove full compatibility. Only tested operations on two BasePlugin-only, `requiresResources:false`, no-Android-ref extensions.

## Recommendation

**Decision: B — Viable with a controlled adapter layer (experimental only).**

- Viable for the narrow class of extensions proven here: DEX 035, single-dex, BasePlugin-only, no Android APIs/resources, JVM-compatible deps.
- Not viable as general `.cs3` compatibility claim. Raw `.cs3` support needs: DEX translation (or DEX runtime), manifest extraction, dependency checks, Android API handling for non-trivial plugins, WebView backend for WebView-dependent extractors, and security/sandboxing model.
- Do **not** add dex2jvm as mandatory production dependency. Keep as optional experimental tool behind explicit operator action.
- Do **not** modify production plugin loader. If pursued, build an isolated experimental adapter that: extracts manifest+classes.dex, runs translation in isolated process, validates output (class inventory, no android.* refs, expected plugin class present), loads translated jar in URLClassLoader with clear provenance/logging.

See `docs/DEX_TRANSLATION_LIMITATIONS.md` and `docs/PLUGIN_RUNTIME_COMPATIBILITY_MATRIX.md`.

## M3.1 adapter status (implemented, experimental)

- `docs/ADR-0013-experimental-dex-to-jvm-adapter.md` records Decision B and adapter boundaries.
- Implemented (opt-in, default disabled): `DexCompatibilityPreflight` (manifest/resources/DEX count+version/forbidden android/androidx/dalvik ref scan/native+dynamic indicators), `Dex2JvmToolRunner` (isolated temp dir, timeout, SHA-256, output validation, no fallback), `DexConversionCache` (source hash + converter id/version/command invalidation), `ExperimentalDexPluginAdapter` (trusted-root gate, warning, preflight->cache/convert->stage jar+cs3 sidecar->existing `JvmPluginLoader`).
- Not changed: production `JvmPluginLoader` behavior, raw `.cs3` normal loading path, no dex2jvm build dependency.
- Automated tests: `DexCompatibilityAdapterTest` (15 tests) covers preflight rejection/acceptance, missing converter, timeout, corrupted output, cache reuse/invalidation, disabled-by-default, trusted-root requirement, unsupported-input diagnostics, fake-converter adapter load path, companion-jar regression. Real artifact conversion/execution through adapter is gated (`Dex2JvmAdapterSpikeTest`, requires `DEX2JVM_SPIKE_DIR` + `DEX2JVM_CMD`).
- Still not production-approved: no OS sandbox, static preflight is not a security boundary, only 2 official extensions validated, raw `.cs3` DEX not executable without conversion.
