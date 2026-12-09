# DEX Translation Limitations (dex2jvm spike)

Experimental only. Based on `kksimp/dex2jvm` local build and two official CloudStream extensions.

## Observed

- **Translated class count differs:** Dailymotion 13->14, InternetArchive 23->33. Extra classes were `$$ExternalSyntheticLambda*` only; no original classes missing.
- **Synthetic/metadata shape may differ** from original JVM companion jars. Equality of runtime behavior was validated only for specific provider operations.
- **No Android API refs** were observed in these two extensions, but dex2jvm bundles Android API hierarchy index (4946 classes) for resolution; this does not provide Android runtime behavior.
- **JVM verification/load != semantic equivalence.** Dalvik/ART behaviors can differ (dex2jvm docs note monitor/lock identity differences; other semantics may differ).

## Not validated / risky

- Multi-dex `.cs3` packages.
- DEX versions other than observed 035.
- Extensions requiring Android `Context`, `Resources`, `AssetManager`, `SharedPreferences`, content providers, system services.
- Extensions using Android WebView (`WebViewResolver` JVM is explicit unsupported stub).
- Android networking stacks / platform-specific APIs.
- Native libraries (`.so`) — none observed, but translator cannot provide them.
- Resource-bearing extensions (`requiresResources:true`).
- Extensions with obfuscation/R8 patterns beyond those seen.
- Static initializers with Android/runtime assumptions.
- Reflection on Android framework classes.
- Service/provider registration beyond `BasePlugin.load()`/`registerMainAPI`.
- Long-running behavior, concurrency, lifecycle, cancellation.

## Operational limitations

- dex2jvm cloned/built from GitHub (supply-chain trust/reproducibility concern). License Apache-2.0 but must be reviewed before redistribution/use.
- No robust in-repo semantic test suite in dex2jvm for this use case.
- Conversion output should be treated as untrusted code; URLClassLoader provides no OS sandbox and Java SecurityManager is not a supported sandbox.
- Translated jar lacks manifest.json (same as .cs3 extraction path); manifest must come from `.cs3` sidecar/repo metadata.
- Do not claim general `.cs3` compatibility from two BasePlugin-only extensions.

## Security

- Plugins are untrusted code. URLClassLoader isolates classes, not permissions.
- Translation adds a build-time codegen step; compromised translator or malicious DEX can produce malicious JVM bytecode.
- Run only in isolated process/user/container with least privilege; never auto-enable for downloaded plugins without explicit trust decision.

## M3.1 adapter notes

- Preflight is a **compatibility filter, not a security boundary**. It rejects obvious unsupported inputs (multidex, unsupported DEX version, `requiresResources`, android/androidx/dalvik refs, native/dynamic-load indicators) but cannot prove safety or semantic equivalence.
- Converter execution is out-of-process with timeout/size/output validation; no silent fallback converter.
- Cache is invalidated by source hash + converter identity/version/command.
- Adapter is opt-in, default disabled, requires trusted local source root, and warns about no OS sandbox.
- Real Dailymotion/InternetArchive conversion+execution through adapter is gated by external converter/artifacts; CI runs only local fake-converter/unit tests.

## M3.2 preflight finding

- **False positive (fixed):** `DexCompatibilityPreflight` initially flagged all `Ldalvik/` refs, which matched normal DEX metadata annotations (`dalvik.annotation.EnclosingClass/InnerClass/Signature/...`) present in the real Dailymotion/InternetArchive extensions. This rejected known-good extensions. Fix: allow `dalvik.annotation.*` metadata; continue flagging `dalvik.system.*`/`dalvik.bytecode.*`.
- **Residual risk:** preflight is string/prefix based over DEX string table; it may miss runtime-computed refs and may still over-flag benign but unusual classes. Treat as compatibility filter only.
