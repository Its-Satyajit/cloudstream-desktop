# Plugin Runtime Compatibility Matrix (Spike)

Date: 2026-12-07 (experimental)

| Extension | Package | DEX | requiresResources | BasePlugin/Android Plugin | Android refs observed | Translate | Load | Init/register | Operations tested | Result |
|---|---|---|---:|---|---|---|---|---|---|---|
| DailymotionProvider v4 | `.cs3` (`manifest.json` + `classes.dex`) | 035 | false | `DailymotionPlugin extends BasePlugin` | none (except R8 annotation string in translated output) | PASS (14 classes) | PASS | PASS (`Dailymotion` registered) | `getMainPage` OK (26), `search` OK (26), `load` OK, `loadLinks` executed (true, 0 links due extractor schema drift) | **Compatible for tested ops** (narrow) |
| InternetArchiveProvider v1 | `.cs3` (`manifest.json` + `classes.dex`) | 035 | false | `InternetArchivePlugin extends BasePlugin` | none (except R8 annotation string in translated output) | PASS (33 classes) | PASS | PASS (`Internet Archive` registered) | `search("night of the living dead",1)` OK (26) | **Compatible for tested ops** (narrow) |
| TwitchProvider v2 | `.cs3` | 035 (not converted in this run) | false (manifest reported in prior investigation) | BasePlugin-only (prior evidence) | no Android refs in prior scan | NOT RUN | NOT RUN | NOT RUN | NOT RUN | Unknown |
| InvidiousProvider v9 | `.cs3` | 035 (not converted in this run) | false | BasePlugin-only | no Android refs in prior scan | NOT RUN | NOT RUN | NOT RUN | NOT RUN | Unknown |
| YoutubeProvider v1 | `.cs3` | 035 (not converted in this run) | false | BasePlugin-only | no Android refs in prior scan | NOT RUN | NOT RUN | NOT RUN | NOT RUN | Unknown |

## Comparison summary

| Metric | Dailymotion | InternetArchive |
|---|---:|---:|
| Companion classes | 13 | 23 |
| Translated classes | 14 | 33 |
| Missing in translated | 0 | 0 |
| Extra in translated | 1 (`$$ExternalSyntheticLambda0`) | 10 (`$$ExternalSyntheticLambda*`) |
| Translation errors | 0 reported | 0 reported |

## Non-claims

- No claim of general `.cs3` compatibility.
- No claim for Android Plugin/Context/Resources/WebView/native-lib extensions.
- No claim that link extraction works for all providers (Dailymotion loadLinks executed but extractor drift yielded 0 links).

## M3.1 adapter status

| Component | Status | Notes |
|---|---|---|
| `DexCompatibilityPreflight` | Implemented (experimental) | Filter only; not security proof |
| `Dex2JvmToolRunner` | Implemented (experimental) | Optional external converter; timeout/hash/validation; no fallback |
| `DexConversionCache` | Implemented (experimental) | Invalidates on source/converter change |
| `ExperimentalDexPluginAdapter` | Implemented (experimental) | Opt-in, disabled by default, trusted roots, warning, uses existing `JvmPluginLoader` |
| Production raw `.cs3` loading | Unsupported | Normal path unchanged |
| Dailymotion via adapter (real converter) | Gated/manual evidence | Requires `DEX2JVM_SPIKE_DIR` + `DEX2JVM_CMD` |
| InternetArchive via adapter (real converter) | Gated/manual evidence | Requires `DEX2JVM_SPIKE_DIR` + `DEX2JVM_CMD` |
