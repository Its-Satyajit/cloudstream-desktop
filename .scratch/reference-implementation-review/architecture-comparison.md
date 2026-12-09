# Architecture comparison

Inspected revisions:
- Official CloudStream: `4e4ab0848b455853c198e533392cbc7e491de469` (GPL-3.0)
- Desktop Unofficial: `763372ac41038dafb5ac93f57b948664d244073c` (GPL-3.0)
- Ours (this repo): `6c713fc0858f2d844bcc9da4244406dfbfacab10` (`experiment/m4-first-provider`, dirty/untracked preserved)

## Matrix

| Area | Official CloudStream | Desktop Unofficial | Our implementation | Recommendation |
|---|---|---|---|---|
| Plugin ABI | `BasePlugin` (cross-platform) + Android `Plugin(Context, Resources, settings, video click actions)`; `MainAPI` contract (`search/load/loadLinks/getMainPage/...`). | Mirrors ABI; plugin-runtime adds `$stable`, `activity`, desktop context; loader invokes `load(context)`. | `library` ports `BasePlugin/MainAPI/ExtractorApi`; worker has minimal Android-compat (`android.content.Context`, minimal `Plugin` shape) for DEX plugins; JVM plugins loaded via `JvmPluginLoader`. | **Already implemented (core)**. Keep ABI parity with official `BasePlugin/MainAPI/ExtractorApi`; only add compat for concrete missing members. |
| Plugin packaging | `.cs3` (zip) + manifest (`name, pluginClassName, version, requiresResources`), Android PathClassLoader/resources. | Loads jar/apk/cs3; manifest parse; DEX transpile; bytecode verify/transform; classloader isolation. | `.jar` local load + `.cs3` DEX path via preflight+converter+worker; `PluginArtifactManager` downloads/verifies SHA-256 (not auto-activated); manifest sidecar supported. | **Already implemented**. Worth adapting: richer manifest/error reporting parity. |
| DEX conversion | N/A (Android runs DEX natively). | dex2jar (`dex-tools 2.4.38`) + ASM transformer + cache + “ghost stubs”/rewrites + verifier. | External `dex2jvm` tool (pinned by commit when built), `Dex2JvmToolRunner`/`DexCompatibilityPreflight`/`DexConversionCache`; sandboxed worker opt-in conversion. | **Keep ours.** dex2jar+ASM is **worth investigating further** only as evidence; **unsafe to adopt wholesale** (larger attack surface, different semantics). |
| Android compat | Real Android runtime. | Broad `android-stubs` module (many APIs) + context provider. | Minimal stubs/compat only (`android.content.Context` placeholder; worker/plugin compat). No Resources/WebView/UI emulation. | **Worth adapting selectively** (only proven-needed, small, fail-clear stubs). **Do not** import broad stubs blindly. |
| Execution isolation | Android app process / OS sandbox. | In-process JVM guardrails: Safe classloader, bytecode verifier, Rhino sandbox, dispatcher/circuit breaker. No OS namespace sandbox. | Separate worker process + Bubblewrap/Linux namespaces, Landlock mode, systemd resource-limited mode, restricted public proxy (`--unshare-net` retained), lifecycle manager. | **Our model is stronger for Linux desktop.** Do not copy Windows/in-process-only model; maybe adopt circuit-breaker/timeout ergonomics. |
| Network | OkHttp/NiceHttp; WebView resolver actual on Android. | OkHttp; desktop proxy/headers handling in player/proxy pipeline. | Restricted public HTTP/HTTPS proxy over unix socket; worker bridged via local proxy env; explicit network mode. | **Already implemented / safer.** Keep policy. Debuggability (structured request failure metadata) worth adapting. |
| Extractors | `ExtractorApi` + `loadExtractor` (reverse priority, schema-strip match, cancellation rethrow) + many built-ins. | Reuses CloudStream extractor model; player proxy handles HLS/DASH/subtitles/decryption. | Same extractor model/`loadExtractor` in library; Dailymotion extractor present but schema drift observed (`subtitles.data` array). | **Bugfix worth adapting now**: make Dailymotion (and similar) parsing tolerant to real response shapes. |
| Playback | Android ExoPlayer stack. | VLC/libVLC abstraction + local stream proxy (HLS/DASH rewrite, prefetch, decrypt, subtitle flatten). | External MPV process (`ExternalMpvLauncher`) + playback launcher/source selection; no in-app proxy/decrypt pipeline. | **Keep MPV for now.** Proxy/decrypt/HLS rewrite is **worth investigating further** but high-risk/complex; only adopt if real provider needs proven. |
| UI/settings/plugins mgmt | Full Android UI, settings, repo/update/download/OAT mgmt. | Full desktop app (Compose), rich plugin mgmt/settings/tracking/debrid. | Compose Desktop MVP; Extensions screen; manual load + repo download (not auto-activated); local storage. | **Not applicable to copy**. Keep smaller scope. |

## Key deltas that matter

- Official defines the ABI truth; unofficial optimizes for “make many Android plugins run on desktop” via broad compat + bytecode rewriting.
- Our project optimizes for “safe, reproducible desktop port” via OS sandbox + restricted proxy + minimal compat. This is the right base; compatibility should grow by evidence.
