# Roadmap (desktop)

Primary execution roadmap: `.scratch/engineering-roadmap/atom-task-list.md`.

## Current M3.1 status (experimental, branch `experiment/dex2jvm-spike`)

- **Experimentally proven:** DailymotionProvider and InternetArchiveProvider (official, DEX 035, single-DEX, `requiresResources:false`, no Android API refs) converted with dex2jvm and executed via existing JVM loader with sidecar manifest (`dc743e5` evidence).
- **Implemented but not production-approved:** opt-in experimental adapter (`DexCompatibilityPreflight`, `Dex2JvmToolRunner`, `DexConversionCache`, `ExperimentalDexPluginAdapter`) behind default-disabled config + trusted local roots + explicit warning. No production loader/default behavior change.
- **Not tested:** other official/community extensions, multidex, DEX!=035, resource-bearing plugins, WebView-dependent flows, Android API-dependent plugins, remote/untrusted artifacts.
- **Unsupported:** raw `.cs3` DEX execution in normal path, general `.cs3` compatibility claim, automatic remote install/execution, WebView backend, speculative Android shims.
- **Blocked:** OS-restricted plugin worker sandbox (required before any community extension production execution), Android-compat runtime for real `.cs3`/Context/Resources/WebView, signed release/legal audit.

## M3.2 recommendation

Run gated real-artifact adapter validation in controlled env (Dailymotion/InternetArchive) with converter present; then expand preflight corpus (more official extensions, negative fixtures) and design OS-isolated plugin worker process before any default/remote enablement.

## M3.2 status

- Reproduced M3.1 gated adapter test with real dex2jvm + real official Dailymotion/InternetArchive `.cs3` artifacts: **PASS** (`docs/M3_2_REPRODUCIBILITY_REPORT.md`).
- Compatibility matrix updated with evidence-based classes A-F and sample disclosure (2/5 inspected fully executed; 100% of that small non-representative sample).
- Preflight false positive found/fixed (`dalvik.annotation.*` metadata). Regression covered by existing tests still green.
- Security design investigation documented (`docs/PLUGIN_WORKER_SECURITY_DESIGN.md`); no worker implemented.
- Still blocked: OS sandboxed worker, broader corpus execution, WebView/Android-resource/multidex cases, production opt-in UX/policy, no remote auto-install.
