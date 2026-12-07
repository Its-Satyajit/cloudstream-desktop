# Plugin Runtime Compatibility Matrix

Date: 2026-12-07 (M3.2)  
Branch: `experiment/dex2jvm-spike`

## Classification legend

- **A. JVM-native and working** — published JVM companion jar loaded/executed on desktop without DEX translation.
- **B. DEX-translated and working** — `.cs3` DEX translated and executed through experimental adapter path (with evidence).
- **C. Translatable but missing Android functionality** — translation/load may work but runtime needs Android/WebView/resource APIs.
- **D. Unsupported by current converter/adapter** — preflight/converter rejects or translation invalid.
- **E. Insufficient evidence** — inspected partially; not executed through adapter.
- **F. Blocked by security policy** — would be disallowed for untrusted execution without sandbox/policy.

## Real extension matrix (official `recloudstream/extensions`)

| Extension | Version | DEX ver | Multidex | Resources | Android API refs (static scan) | WebView dep (observed) | Native dep | Preflight (M3.1 adapter) | Conversion | JVM verify/load | Init/register | Provider op | Final class |
|---|---:|---:|---:|---:|---|---:|---:|---|---|---|---|---|---|
| DailymotionProvider | v4 | 035 | no (1 dex) | no (`requiresResources:false`) | no real android API refs; `dalvik.annotation.*` metadata only (false-positive fixed) | no (tested flows) | no | ACCEPT (after dalvik.annotation fix) | PASS (dex2jvm, 14 classes) | PASS | PASS (`Dailymotion`) | PASS (`getMainPage`, `search`; loadLinks executed but 0 links due extractor schema drift) | **B** (experimental) / also **A** via companion JVM jar |
| InternetArchiveProvider | v1 | 035 | no (1 dex) | no | no real android API refs; dalvik.annotation metadata only | no (tested flows) | no | ACCEPT (after dalvik.annotation fix) | PASS (dex2jvm, 33 classes) | PASS | PASS (`Internet Archive`) | PASS (`search`) | **B** (experimental) / also **A** via companion JVM jar |
| InvidiousProvider | v9 | 035 (from prior inspection) | no (1 dex observed) | no | no obvious android refs in prior jar inspection | not tested | no | E (not run through adapter) | not run | not run | not run | not run | **E** (likely B/A candidate, insufficient evidence) |
| TwitchProvider | v2 | 035 (manifest artifact inspected earlier) | no (1 dex observed) | no | no obvious android refs in prior inspection | not tested | no | E | not run | not run | not run | not run | **E** |
| YoutubeProvider | v1 | 035 (manifest artifact inspected earlier) | no (1 dex observed) | no | no obvious android refs in prior inspection | possible in wider flows, not tested | no | E | not run | not run | not run | not run | **E** |

## Sample disclosure

- **Official extensions fully executed through M3.1 adapter gated test:** 2/5 inspected (Dailymotion, InternetArchive).
- **Pass rate within that tested sample:** 2/2 = 100%, but sample is **small and not representative** of ecosystem (both BasePlugin-only, no resources, no Android APIs, no WebView, single DEX).
- **Do not extrapolate** to all CloudStream extensions.

## M3.1 adapter status

| Component | Status | Notes |
|---|---|---|
| `DexCompatibilityPreflight` | Implemented (experimental) | Filter only; not security proof. False positive fixed: `dalvik.annotation.*` metadata allowed; `dalvik.system/bytecode` still flagged. |
| `Dex2JvmToolRunner` | Implemented (experimental) | Optional external converter; timeout/hash/validation; no fallback |
| `DexConversionCache` | Implemented (experimental) | Invalidates on source/converter change |
| `ExperimentalDexPluginAdapter` | Implemented (experimental) | Opt-in, disabled by default, trusted roots, warning, uses existing `JvmPluginLoader` |
| Production raw `.cs3` loading | Unsupported | Normal path unchanged |
| Dailymotion via adapter (real converter) | PASS (gated) | `Dex2JvmAdapterSpikeTest` with real dex2jvm |
| InternetArchive via adapter (real converter) | PASS (gated) | `Dex2JvmAdapterSpikeTest` with real dex2jvm |

## Non-claims

- No general `.cs3` compatibility claim.
- No "safe" claim from preflight.
- No production enablement.
