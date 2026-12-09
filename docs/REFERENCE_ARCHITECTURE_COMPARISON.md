# Reference Architecture Comparison: CloudStream Desktop Unofficial

Investigation-only. No code copied. No implementation/dependency/architecture changes made.

## 1. Commit SHAs

| Repo | Branch | Commit |
|---|---|---|
| Ours (`Its-Satyajit/cloudstream-desktop`) | `experiment/m4-first-provider` | `9f190adb1242c496cae3c20a01d91a31df39fb99` (HEAD at study time) |
| Reference (`errorcode26/cloudstream-desktop-unofficial`) | `main` (shallow clone) | `763372ac41038dafb5ac93f57b948664d244073c` |

## 2. Architecture Overview

### Ours (Linux-first, Kotlin Multiplatform/Desktop)
- Modules: `library/` (CloudStream API/contracts), `shared/`, `desktopApp/` (Compose Desktop UI + host services), `plugin-worker/` (isolated JVM worker, JSON-framed stdio IPC), `platform/`.
- Plugin path (current): repo/catalog/download managed in shared+desktop (`shared/src/main/kotlin/com/example/cloudstream/plugins/*`, `desktopApp/.../plugins/*`). Normal JVM jar loaded by `plugin-worker/.../runtime/JvmPluginLoader.kt`.
- M4.4 DEX path (opt-in): worker receives `--dex-enabled` + host-controlled converter cmd; `WorkerMain` validates artifact path under fixture root, preflights with `DexCompatibilityPreflight`, converts via external `dex2jvm` (`Dex2JvmToolRunner`), then loads converted jar with normal `JvmPluginLoader`.
- Sandbox (Linux): `desktopApp/.../worker/LinuxBubblewrapWorkerLauncher.kt` (bwrap, namespaces user/mount/pid/ipc/uts/net, `--die-with-parent`, ro binds for /usr/lib/lib64/bin + java home + classpath + staging root; narrow opt-in converter jar bind; optional dex workdir bind), `LinuxLandlockWorkerLauncher.kt` (landlock-exec pre-exec helper, ro/rw rules), `SystemdResourceLimitedLauncher.kt` (cgroup limits). Host owns lifecycle via `WorkerProcessManager`/`DesktopWorkerLifecycle`.
- Playback: `desktopApp/.../playback/ExternalMpvLauncher.kt` launches external `mpv` process (PATH/`/usr/bin/mpv`), no embedded player, no local proxy.

### Reference (Windows-first, Kotlin/JVM Compose Desktop)
- Modules: `desktop-app/` (UI + sandbox host), `engines/cloudstream/plugin-runtime/` (DEX transpile + bytecode transform + plugin loader/security), `engines/cloudstream/android-stubs/`, `engines/mihon/*`, `player-abstraction/`, `common/`.
- Plugin path: `plugin-runtime` transpiles `.cs3`/DEX to JVM jar (`DexConverter` + ASM `PluginBytecodeTransformer`), verifies (`PluginSecurityVerifier`), loads via `SafePluginClassLoader`/`ExtensionLoader`; host runs plugins in sandboxed worker process (`desktop-app/.../sandbox/worker/PluginWorkerMain.kt`) managed by `SandboxProcessManager`.
- Sandbox (Windows): `WindowsAppContainerLauncher.kt` (AppContainer SID/capabilities, restricted token/process), `WindowsJobObject.kt` (memory/job limits, kill-on-close), `WindowsSandboxAcl.kt` (path ACL grants), classpath pruning (`SandboxSecurityPolicy.kt`), host callback policy/URL blocking.
- Playback: `player-abstraction` with `VlcPlayer` + `LocalStreamProxy` (HLS/DASH rewrite, stream transfer/decrypt/prefetch, subtitle flattening, header handling) and native helpers (`NativeMpdConverter` etc.). Desktop app also has WebView2/native bridge pieces (Windows-specific).

## 3. DEX Runtime Comparison

| Area | Reference | Ours (M4.4/M4.4.1) | Classification |
|---|---|---|---|
| DEX conversion engine | In-process `DexConverter.java` (dex-tools/d2j `dex-reader`/`dex-translator`/`dex-ir`, ASM 9). Converts dex/zip bytes -> JVM class bytes with custom inner-class/enclosing-method fixups, aggressive register alloc for large methods, failed-method stubs/records. `engines/cloudstream/plugin-runtime/src/main/java/com/lagradost/runtime/dex/DexConverter.java` | External `dex2jvm` CLI (`kksimp/dex2jvm`) invoked by `Dex2JvmToolRunner` (ProcessBuilder). `plugin-worker/.../plugins/dex/Dex2JvmConverter.kt` | **ADAPT DESIGN ONLY** (different trust/runtime model) |
| Bytecode transform/verification | `PluginBytecodeTransformer` rewrites/validates class bytes via ASM (file-path constructor interception -> `PluginFileSecurityStub`, reflection/URL/runtime stubs, ghost stub generation for missing android/cloudstream types, cache version stamp `META-INF/shadowui.version`). `PluginSecurityVerifier` runs static verification; trusted/untrusted paths. `.../loader/PluginBytecodeTransformer.kt`, `.../loader/SafeComputeClassWriter.kt`, `.../security/PluginSecurityVerifier.kt` | `DexCompatibilityPreflight` scans DEX strings/manifest (android refs, native/dynamic load indicators, requiresResources, dex version). No bytecode rewrite/ASM verify of converted jar. `plugin-worker/.../plugins/dex/DexCompatibilityPreflight.kt` | **REUSE CANDIDATE** (concepts), **NOT APPLICABLE** as drop-in |
| Classloader isolation | `SafePluginClassLoader` / `CompatPluginClassLoader` + stubbed runtime surface; ghost classes for missing refs; composite loader for plugin resolution. `.../loader/SafePluginClassLoader.kt` | `JvmPluginLoader` (URLClassLoader-style loading, manifest/class resolution). No android ghost-stub layer. `plugin-worker/.../runtime/JvmPluginLoader.kt` | **ADAPT DESIGN ONLY** |
| Entry-point discovery | Manifest `pluginClassName` / metadata + `ExtensionLoader`/`PluginDexTranspiler` flow; cache/trust checks. `.../loader/ExtensionLoader.kt`, `PluginDexTranspiler.kt` | Manifest read from `.cs3` zip / jar metadata; worker `LOAD_EXTENSION` loads plugin class from converted/normal jar. `WorkerMain.kt` | **ALREADY IMPLEMENTED** (simpler) |
| Android API ref rewriting | ASM rewriting + dedicated stubs (`PluginFileSecurityStub`, `ReflectionStub`, `RequestsStub`, `RuntimeStub`, `SystemStub`, `URLStub`) and android-stubs module on classpath. | No rewriting. Preflight rejects forbidden Android refs (`Landroid/`, context/resources/webview etc.). | **ADAPT DESIGN ONLY** |
| Conversion cache/failure markers | `PluginDexTranspiler` caches converted jar in plugin cache/prepared-updates, validates transformer version/class presence, failed-marker (`.d2j_failed`) to skip known-bad dex unless force retry. | `DexConversionCache` exists (`plugin-worker/.../plugins/dex/DexConversionCache.kt`) but M4.4 worker path currently converts into work dir per load (no reuse wired in `WorkerMain`); converter runner cleans tmp output on failure. | **REUSE CANDIDATE** (cache/failed-marker discipline) |
| Cleanup/failure semantics | Force GC/retry for copy locks; failed marker; throws on invalid/missing output; security verification required before load. | Preflight/convert/load fail closed with structured worker errors; temp jar cleaned on exception; no partial load. **VERIFIED** by code path + existing tests. | **ALREADY IMPLEMENTED** (basic) |
| Runtime dependencies | `de.femtopedia.dex2jar:dex-tools:2.4.38`, ASM 9.6, jackson, rhino, apk-parser. In-process conversion (no external converter binary). | External `dex2jvm.jar` + Java runtime (host-controlled). No new Gradle deps. | **NOT APPLICABLE** to copy directly (dep/licensing/attack-surface tradeoff) |

**DEX conclusion:** Reference's in-process converter+ASM pipeline is more capable for Android-shaped bytecode (rewrites/stubs/ghost classes) but adds large attack surface and dependencies inside plugin runtime. Our external-tool approach keeps conversion simple and isolatable but cannot make Android-dependent plugins work. Do **not** replace dex2jvm blindly; consider only design ideas (cache markers, structured verification stages) after security review.

## 4. Android Compatibility Matrix (HDHub4u-relevant focus)

Evidence from reference `android-stubs` sources and worker wiring. "Harmless" means unlikely to enable real plugin behavior beyond avoiding ClassNotFound; it may still be semantically incomplete.

| API / area | Reference status | Semantics / delegation | Harmless? | HDHub4u blocker addressed? | Notes |
|---|---|---|---|---|---|
| `android.content.Context` / `ContextWrapper` | Implemented (`android-stubs/.../Context.java`, `ContextWrapper.java`) | Real-ish desktop-backed dirs (`getFilesDir/cacheDir/SharedPreferences` under CloudStreamDesktop user data); `startActivity` opens URI via AWT Desktop; system services limited (`ActivityManager`, `WindowManager`, `ConnectivityManager`). | Partial | **Partially** (class exists; not Android app lifecycle) | Requires desktop env assumptions; not a real Android Context. |
| `android.content.SharedPreferences` | Implemented (`DesktopSharedPreferences.java` present) | Backed by local desktop storage (file/map style; inspect before reuse). | Maybe | Possibly | Needs semantic parity audit. |
| `android.util.Base64` | Implemented (`android/util/Base64.java`) | Full encode/decode flags incl. URL_SAFE/NO_WRAP/CRLF semantics (AOSP-port style). | Yes | **Yes** (for Base64 usage) | **REUSE CANDIDATE** (small, auditable, Apache-2.0 AOSP-derived; keep attribution). |
| `android.util.Log` | Implemented (`android/util/Log.java`) | Delegates to `AppLogger`. | Yes | **Yes** (logging only) | **REUSE CANDIDATE** (trivial). |
| Android URI (`android.net.Uri` etc.) | Present in stubs (`android/net/Uri.java` exists) | Stub/compat utility; needs detailed audit. | Unknown | Maybe | Audit required. |
| OS/Build | `android/os/Build.java` present | Static fields/constants stub. | Usually | Maybe | Audit values. |
| Resources/AssetManager/PackageManager | Present (`Resources.java`, `AssetManager.java`, `PackageManager.java`) | Minimal stubs; no real APK resources. | No for resource-dependent plugins | **No** for real resources | Plugins needing real resources remain broken. |
| UI/View/Activity/Window | Present (`Activity.java`, View/Window/LayoutInflater/WebView classes) | Minimal no-op/layout placeholders; `Activity.runOnUiThread` runs inline; `startActivity` delegates to Context. | No for real UI | **No** for real UI flows | Can mask missing behavior. |
| DialogFragment / AndroidX fragment/appcompat UI | Not evident as full AndroidX runtime (stubs are android.* only) | N/A | N/A | **No** (HDHub4u donation dialog path) | Needs classpath + behavior; high risk. |
| `com.lagradost.cloudstream3.utils.AppContextUtils` / CommonActivity / Acra context | Not provided as real Android app framework; plugin-runtime has stubs/rewrites for some patterns | Likely handled case-by-case via stubs/transformer, not real Android app. | No | **No** for HDHub4u-specific CommonActivity usage | Must inspect exact references in HDHub4u DEX. |
| WebView / JS interfaces | `WebView.java` + `WebViewClient.java` stubs; worker hooks `WebView.loadUrlHandler` to host callback / Cloudflare solve path (`PluginWorkerMain.kt`) | Not a real browser engine; routes URL load to host handler/CF solve flow; `evaluateJavascript` returns null. | Limited | **Partial** only for simple load hooks | **UNSUPPORTED** for real DOM/JS execution. |
| Networking (`android.net.ConnectivityManager`, OkHttp/requests) | Connectivity stub exists; plugin networking routed via stubs/runtime (`RequestsStub`/OkHttp in runtime). | Desktop-managed. | Partial | Maybe for basic HTTP | Must not bypass sandbox/network policy. |

**HDHub4u assessment (from M4.3.1):** artifact is `.cs3` (DEX) with Android-specific entrypoint/deps (`android.content.Context`, donation DialogFragment/CommonActivity, `android.util.Base64`, okhttp/Android UI). Reference stubs would address *some* missing classes (`Context`, `Base64`, `Log`, basic Activity/WebView types) but **not** the real Android UI/dialog/CommonActivity/Acra/resource semantics. **Classification: NEEDS MORE RESEARCH / PARTIAL at best**; not solvable by dropping in Context/Base64 alone.

## 5. Sandbox Comparison

| Area | Reference (Windows) | Ours (Linux) | Classification |
|---|---|---|---|
| OS isolation | AppContainer (`WindowsAppContainerLauncher.kt`), LowBox SID/capabilities (`INTERNET_CLIENT`), restricted process. | Bubblewrap namespaces (user/mount/pid/ipc/uts/net) + Landlock helper + systemd cgroup limits. | **NOT APPLICABLE** to port code; **ADAPT DESIGN ONLY** for principles |
| FS access control | WindowsSandboxAcl grants specific dirs (extensions read-only, sandbox/tmp/cache rw, java/gradle/classpath read+execute) per SID. | bwrap ro-bind mounts for system/java/classpath/staging; rw only sandbox-home/tmp/work (+ optional explicit dex workdir). | **ALREADY IMPLEMENTED** (platform-specific) |
| Resource limits | Win32 Job Object (`WindowsJobObject.kt`, 3GB default memory cap), kill-on-close. | systemd/cgroup launcher (`SystemdResourceLimitedLauncher.kt`) in codebase; M4.4.1 smoke used bwrap mode (not resource-limited mode). | **PARTIAL** (exists, not validated for DEX path) |
| Worker IPC | JSON line protocol over stdio (`PluginWorkerProtocol.kt`), host callback handler, request generation/pending map, worker recycle. `SandboxProcessManager.kt`. | Length-prefixed JSON frames over stdio (`WorkerFraming`), request IDs, host process manager. `WorkerProcessManager.kt`, `WorkerMain.kt`. | **ALREADY IMPLEMENTED** (different framing) |
| IPC validation / policy | `SandboxSecurityPolicy.kt` filters settings keys, blocks private/local URLs, prunes UI classpath from worker. | Artifact path validation under fixture root, no symlink, size cap, explicit opt-in for DEX. URL/private-net policy is separate (not in this path). | **ADAPT DESIGN ONLY** (settings/URL policy ideas) |
| Lifecycle | Supervisor async startup, recycle on failure, callback slots, memory report, graceful/force shutdown. | DesktopWorkerLifecycle owns single worker; close/stop bounded; worker process state machine. | **ALREADY IMPLEMENTED** |
| Security verification | Static bytecode verifier + trust manager + transformer rewrites before load. | Preflight + hash/logging + sandboxed worker boundary; no bytecode verifier. | **ADAPT DESIGN ONLY** |
| Converter child containment (DEX) | Conversion happens in-process in runtime (no external converter child shown). | External converter child spawned by worker; inherits bwrap namespaces/cgroups by process model (M4.4.1). | **PARTIAL** (needs PID/ns/cgroup evidence capture) |

**Do not port** AppContainer/JobObject/ACL code. Reuse only principles: strict mount/ACL allowlist, classpath pruning, settings-key allowlist, URL egress policy, explicit child-runtime allowlist.

## 6. Playback Comparison

| Area | Reference | Ours | Classification |
|---|---|---|---|
| Backend | `VlcPlayer` (`player-abstraction/.../VlcPlayer.kt`) embedded/native VLCj path; also native bridge/WebView2 in desktop app. | `ExternalMpvLauncher` process (`mpv` executable). | **NOT APPLICABLE** (different backend choice) |
| Playback abstraction | `MediaPlayer` interface/state in `player-abstraction/api/*`. | `MediaPlayerFactory`/platform playback interfaces (`platform/.../playback`). | **ALREADY IMPLEMENTED** (simpler) |
| Local HTTP proxy | `LocalStreamProxy.kt` + HLS/DASH handlers, prefetch, decrypt, trailer/image handlers, header utils. | None. mpv gets URL/headers directly. | **REUSE CANDIDATE** (design), **ADAPT DESIGN ONLY** (code is tightly coupled) |
| Header propagation | Proxy injects/normalizes headers; VLC args include UA. | mpv args (`--http-header-fields`, UA) passed directly (see launcher). | **ALREADY IMPLEMENTED** (basic) |
| Subtitle handling | HLS subtitle flattening/rewriting in proxy. | External mpv subtitle args/handling minimal. | **ADAPT DESIGN ONLY** |
| HLS/DASH quirks | `HlsRewriter`, `DashProxyHandler`, `DashTimeline`, `NativeMpdConverter`. | Delegated to mpv. | **NOT APPLICABLE** unless mpv fails on cases |
| Lifecycle | Player state/events, proxy sessions. | Launch/stop external process only. | **ALREADY IMPLEMENTED** (minimal) |

**Conclusion:** Keep external mpv. Only consider a local proxy if we hit concrete header/cookie/subtitle/DASH/HLS cases mpv cannot handle on Linux; that would be a new scoped milestone.

## 7. Persistence/UI/Other Observations

| Area | Reference | Ours | Usefulness |
|---|---|---|---|
| Persistence | SQLDelight (`.sq` schemas, repositories), DataStore patterns. | Plain/local stores for repos/plugins/downloads (shared Kotlin). | **NOT APPLICABLE** now (no concrete need) |
| Profiles | Multiple user profiles / working-set manager. | None. | **NOT APPLICABLE** (scope expansion) |
| Repo/extension storage | Rich repo/extension managers, trust, prepared updates. | M4.3 repo/catalog/download foundation + trust boundary. | **ALREADY IMPLEMENTED** (subset) |
| Stremio addon integration | HTTP/JSON addon client (`StremioAddonClient`, catalog/stream/subtitle models). | None. | **ADAPT DESIGN ONLY** (future, only if roadmap requires) |
| UI/UX | Large Compose desktop app, native player bridge, WebView2. | Smaller Compose desktop UI. | **NOT APPLICABLE** |
| Build/packaging | Windows installer/launch scripts, packaged worker exe. | Gradle/KMP, Linux-oriented run. | **NOT APPLICABLE** |

## 8. Licensing / Attribution Notes

- Reference repo is GPL-3.0 (`LICENSE`), with `NOTICE`, `ATTRIBUTIONS.md`, `THIRD_PARTY_LICENSES.md`. Reuse/adaptation would require GPL-compatible handling and preserved notices/attribution.
- Reference `android-stubs`/compat code includes AOSP/AndroidX-derived Apache-2.0 material (per ATTRIBUTIONS/THIRD_PARTY_LICENSES). Any copied stub must retain copyright/license headers and attribution.
- Reference includes Suwayomi/AndroidCompat/Tachiyomi-derived components (MPL-2.0/Apache-2.0) in `engines/mihon/*` and mentions Suwayomi AndroidCompat in ATTRIBUTIONS. Do not copy without tracking file-level provenance.
- `dex-tools` (`de.femtopedia.dex2jar`) and ASM/Rhino/OkHttp/Jackson bring dependency and license obligations; in-process DEX conversion also increases supply-chain/attack surface.
- `Nuvio` is noted as UI/UX inspiration (GPL-3.0) in reference; no code reuse implied.

## 9. Candidate Reusable Components (smallest-first)

| Candidate | Source paths (reference) | Why useful | Risk/constraint | Classification |
|---|---|---|---|---|
| Base64 compat implementation | `engines/cloudstream/android-stubs/src/main/java/android/util/Base64.java` | Exact Android flag semantics; solves one concrete HDHub4u class gap. | Must keep AOSP license notice; only helps if execution model can load it safely. | **REUSE CANDIDATE** |
| Log stub pattern | `engines/cloudstream/android-stubs/src/main/java/android/util/Log.java` | Minimal; maps Android logging to host logger. | Trivial; adapt to our logging. | **REUSE CANDIDATE** |
| DEX failed-marker/cache discipline | `engines/cloudstream/plugin-runtime/src/main/kotlin/com/lagradost/runtime/loader/PluginDexTranspiler.kt` (`.d2j_failed`, cache validation, prepared-updates) | Avoids repeated broken conversions; deterministic retry. | Our converter is external; adapt concept only. | **ADAPT DESIGN ONLY** |
| Worker classpath pruning / settings allowlist / URL block policy | `desktop-app/src/main/kotlin/com/lagradost/cloudstream3/desktop/sandbox/host/SandboxSecurityPolicy.kt` | Defense-in-depth patterns. | Windows/path assumptions; must fit Linux worker. | **ADAPT DESIGN ONLY** |
| Local stream proxy (HLS/DASH/subtitle/header) | `player-abstraction/src/main/kotlin/com/lagradost/player/impl/proxy/*` | Could solve concrete mpv header/DASH/HLS edge cases. | Large, VLC-coupled assumptions, needs Linux validation/tests. | **ADAPT DESIGN ONLY** |
| In-process DexConverter+ASM rewrite pipeline | `engines/cloudstream/plugin-runtime/src/main/java/com/lagradost/runtime/dex/DexConverter.java`, `.../PluginBytecodeTransformer.kt`, `.../PluginSecurityVerifier.kt` | Handles some DEX translation edge cases and Android API rewrites. | Heavy deps, large attack surface, needs deep security audit; conflicts with our "no host conversion" stance unless moved into worker. | **UNSUPPORTED / NEEDS MORE RESEARCH** |
| WebView stub+host callback bridge | `android-stubs/.../android/webkit/WebView*.java`, `desktop-app/.../sandbox/worker/PluginWorkerMain.kt` (loadUrlHandler -> host CF solve) | Shows minimal hook for CF/webview-shaped plugins. | Not real WebView/JS; easy to create false compatibility. | **ADAPT DESIGN ONLY** |

## 10. Concrete Recommendations / Implementation Order

1. **Keep current M4.4 worker-converter boundary** (VERIFIED). Do not replace dex2jvm with reference in-process converter now.
2. **M4.4.1 follow-up (small):** capture converter-child PID/namespace/cgroup evidence in sandboxed mode; validate systemd/landlock modes; add sentinel negative test. (security evidence gap)
3. **DEX reliability (small, design-adapt):** wire `DexConversionCache` + failed-marker semantics in worker path (hash+converter-version keyed), keep opt-in. No new deps.
4. **HDHub4u compatibility spike (research first):** build exact API-reference inventory from HDHub4u DEX (`Context`, `Base64`, `Log`, `CommonActivity`/donation, `WebView`, resources). Only then decide stubs.
5. **If spike justifies:** add *minimal* audited stubs (`Base64`, `Log`, maybe limited `Context`/`SharedPreferences`) in isolated compat module with clear "unsupported" behavior for UI/resources/WebView JS; keep disabled by default and worker-sandboxed. **Do not** fake DialogFragment/WebView semantics.
6. **Playback:** only prototype local proxy when a real Linux/mpv playback case fails (headers/subtitles/DASH). Reuse reference design, not code.
7. **Never:** import Windows sandbox code, AppContainer/JobObject, WebView2 bridge, or in-process untrusted converter into host JVM without new security review.

## Evidence / Commands (this study)

- `git rev-parse HEAD` (ours) -> `9f190adb1242c496cae3c20a01d91a31df39fb99`
- `git clone --depth 1 https://github.com/errorcode26/cloudstream-desktop-unofficial.git /tmp/csdu` + `git rev-parse HEAD` -> `763372ac41038dafb5ac93f57b948664d244073c`
- Source inspection via `sed/find/grep/read` on both repos (paths cited above). No builds/tests run; no project files modified.
