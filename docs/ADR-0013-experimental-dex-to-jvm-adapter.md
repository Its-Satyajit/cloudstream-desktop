# ADR-0013: Experimental DEX-to-JVM Adapter

## Status

Proposed/Experimental (2026-12-07, branch `experiment/dex2jvm-spike`). **Not production-approved.**

## Context

ADR-0012 recorded that real CloudStream `.cs3` extensions are Android DEX packages (`manifest.json` + `classes.dex`) and that raw DEX execution is unsupported by the desktop JVM runtime. Spike commit `dc743e5` validated a narrow path: two official extensions (DailymotionProvider v4, InternetArchiveProvider v1) were translated from DEX to JVM bytecode with `dex2jvm` and then loaded/executed through the existing `JvmPluginLoader` using sibling `.cs3` manifest sidecars.

Evidence (validated only for that narrow slice):
- Both extensions: DEX 035, single DEX, `requiresResources:false`, BasePlugin-only, no detected Android framework API refs.
- Converted classes loaded and registered providers.
- Real provider operations executed (Dailymotion: main/search/load/loadLinks invoked; InternetArchive: search).
- No OS sandbox exists; URLClassLoader is not a security boundary.

## Decision

**Decision B (limited experimental feasibility):** implement an **opt-in, disabled-by-default experimental adapter** that can preflight, convert, cache, and hand converted JVM jars to the existing `JvmPluginLoader`.

This does **not** provide general `.cs3` support.

## Supported scope (initial, experimental)

- Explicitly trusted local `.cs3`/DEX inputs only.
- DEX 035, single-`classes.dex`, no multidex.
- `requiresResources:false`.
- No detected Android framework/AndroidX/Dalvik/WebView/SharedPreferences/ContentResolver/native/JNI references in preflight scan.
- BasePlugin-compatible plugin manifest with `pluginClassName`.
- External converter (`dex2jvm`) available locally and explicitly configured.

## Unsupported scope

- General `.cs3` compatibility claim.
- Android `Plugin.load(Context)`, resources/AssetManager, SharedPreferences bridges, WebView backend.
- Multidex, unknown/unsupported DEX versions, native libs/JNI.
- Extensions requiring Android framework APIs.
- Remote download/auto-install/auto-execution.
- Production default loading path.

## Required dependencies

- JDK 21+ (project already uses 21).
- External `dex2jvm` binary/jar (optional; **not** a Gradle/build dependency).
- Existing desktop runtime (`JvmPluginLoader`, manifest sidecar support).

## Conversion architecture

`DexCompatibilityPreflight` -> `Dex2JvmConverter` (interface) / `Dex2JvmToolRunner` implementation -> `DexConversionCache` -> `ExperimentalDexPluginAdapter` -> existing `JvmPluginLoader.loadJar(...)`.

- Preflight produces structured accept/reject diagnostics.
- Converter runs out-of-process with timeout, isolated temp dir, input/output validation, SHA-256 hashes, captured stdout/stderr.
- Cache keyed by source hash + converter identity/version + config.
- Adapter requires explicit opt-in and trusted local path; warns that converted code executes without OS sandbox.

## Security implications

- **No sandbox:** URLClassLoader/process JVM execution is not an OS security boundary.
- **Static preflight is not a safety proof:** it filters known-incompatible patterns; it cannot prove absence of malicious behavior or indirect dangerous access.
- **No remote auto-exec:** only explicit local trusted artifacts.
- **Supply chain:** converter binary/version must be recorded; cache invalidated on changes.

## Rollback strategy

- Feature is disabled by default; remove/disable opt-in config.
- Do not wire into normal production plugin discovery/loading.
- Delete conversion cache directory.
- Revert experimental adapter commits; existing JVM companion JAR path remains unchanged.

## Conditions for production adoption

- Broader corpus test matrix (more extensions, negative cases, malicious/edge samples).
- Stronger verification (classfile verification, deterministic smoke tests, resource/multidex decisions).
- OS-restricted plugin worker process/sandbox before community/untrusted extension execution.
- Signed/trusted artifact provenance and update policy.
- Explicit product decision for Android-compat scope (per ADR-0012).

## Relation to ADR-0012

ADR-0012 remains the decision record for general Android/`.cs3` compatibility (DEX runtime, Context/Resources/WebView). ADR-0013 covers only a narrow experimental DEX-to-JVM adapter for preflight-approved, no-Android subsets.
