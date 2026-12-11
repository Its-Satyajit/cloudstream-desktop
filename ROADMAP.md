# CloudStream Desktop — Atomic Vertical-Slice Roadmap

## How to use this roadmap

- **Pipeline (mandatory):** every slice follows `triage -> to-spec -> to-tickets -> implementation -> verification -> docs`. No stage skipped.
- **Vertical slices only:** each slice ships end-to-end user value across the relevant layers (UI/desktopApp + shared contracts + worker/runtime + platform adapter + tests/docs). No horizontal-only "build infra later" slices except where a slice's value is the safety baseline itself.
- **Atomic:** a slice is done only when its acceptance criteria pass. If blocked, record evidence and keep the slice open; do not mark done on partial inference.
- **Priority rule:** prefer smallest complete change (YAGNI), upstream-first behavior, fail-closed security, and no fake compatibility.
- **CLI priority for git work:** `but` > `gh` > `git`.

## Current state (this repo)

**Branch/HEAD at analysis time:** `main` / `00e253a` (`docs: add git workflow CLI priority to AGENTS`), clean working tree.

### What exists (evidence)

| Area | Current state | Evidence |
|---|---|---|
| Build/toolchain | Multi-module Kotlin/JVM + Compose Desktop, JDK 21 toolchain, Gradle wrapper. Full build green. | `settings.gradle.kts`, module `build.gradle.kts`, `./gradlew build` BUILD SUCCESSFUL |
| Desktop UI | Compose app with sections Home / Continue Watching / Bookmarks / Extensions / Logs / Settings; launches real provider when configured else falls back to demo. | `desktopApp/src/jvmMain/kotlin/com/example/cloudstream/Main.kt` (`MainScreen`, `DesktopSection`, `WorkerBackedContentProvider`, `DemoContentProvider`) |
| Shared contracts | Minimal platform-agnostic content contracts (`ContentProvider`, `SearchResult`, `MediaDetail`, `EpisodeInfo`, `StreamSource`, `ContentType`); watch history/bookmarks/repo/plugin manifest/download stores. | `shared/src/main/kotlin/com/example/cloudstream/content/ContentContracts.kt`, `shared/src/main/kotlin/com/example/cloudstream/*` |
| Platform adapters | Filesystem/notification APIs, playback contracts/adapters (`MediaPlayer`, libmpv/VLC adapters/factory stubs/impl pieces). | `platform/src/jvmMain/kotlin/com/example/cloudstream/platform/*` |
| Plugin worker/runtime | Isolated worker process + framed JSON protocol + desktop `WorkerProcessManager`; sandbox launchers (Linux bubblewrap, landlock, systemd resource-limited), restricted public HTTP proxy mode, artifact staging, dex2jvm opt-in conversion path, plugin loader/manager. | `plugin-worker/src/main/kotlin/com/example/cloudstream/worker/*`, `desktopApp/src/jvmMain/kotlin/com/example/cloudstream/desktop/worker/*`, `desktopApp/src/jvmMain/kotlin/com/example/cloudstream/desktop/plugins/*` |
| NewPipe/diagnostics (M4.6.2) | Worker-scoped NewPipe init with restricted-proxy-only downloader; fail-closed when proxy missing; redacted bounded cause-chain diagnostics propagated to desktop. | `plugin-worker/src/main/kotlin/com/example/cloudstream/worker/WorkerMain.kt`, `WorkerProtocol.kt`, `WorkerFraming.kt`, `WorkerErrorDiagnostics*`, `desktopApp/.../WorkerProcessManager.kt` |
| Real sandbox validation (M4.6.2) | Official YouTubeProvider v1 (recloudstream/extensions, SHA-256 `a246eb1584cec9e69ba8c50136b9e8dc11a2fc0ab225710c31ad66c2ec4f4efe`) in normal sandboxed worker path: load/register/search(20)/details/links(14) PASS. TwitchProvider v2 (SHA-256 `a7cc95f77bbd00a311d122201c63babe70b63fb398641fa28bf2b2c77346150a`): load/search(38)/details(valid URL) PASS; empty-URL detail failure reproduced with redacted cause chain; links=0 inconclusive. | `.scratch/plugin-compat-test/m46.2-newpipe-and-diagnostics.md`, `.scratch/plugin-compat-test/m46.2-validation-matrix.md`, `/tmp/opencode/m462/*` run logs (local evidence) |
| Playback | External mpv launcher/source selection exists; no proven end-to-end "select provider result -> resolve link -> play in app/managed player -> resume" vertical slice. | `desktopApp/src/jvmMain/kotlin/com/example/cloudstream/desktop/playback/*` |
| Plugins/extensions UX | Local plugin dir scan/load/unload; repo store/import; plugin download store/artifact manager; manual/explicit activation posture documented. No full catalog->download->compat-check->activate->use flow proven. | `desktopApp/.../ui/ExtensionsScreen.kt`, `desktopApp/.../plugins/*`, `shared/.../plugins/*` |
| Docs/decisions | ADRs 0001-0012, ABI/compat/android/dex feasibility/security/sandbox/worker reports, glossary, developer guide, TODOs. | `docs/adr/*`, `docs/*`, `GLOSSARY.md`, `TODOs.md` |

### Known gaps / risks (current)

- **Playback E2E not proven:** no human-verified A/V playback for real provider links through desktop UX; external mpv path exists but selection/header/referer/DRM/live edge cases not fully closed.
- **Provider compatibility narrow:** real validation is limited (YouTube/Twitch/Archive/Dailymotion/MovieDrive samples in notes). Many community plugins fail due Android API/resource/UI/WebView/Context requirements; fail-closed by design.
- **Full local plugin reference not tested:** `test-plugins.local.md` (local-only, gitignored) lists 31 repos / 760 named extensions; only a representative sample has been validated.
- **No fake Android compat:** only minimal, evidence-driven compat is acceptable. `requiresResources`, Activity/Dialog/WebView/SharedPreferences/Resources semantics remain unsupported unless proven safe.
- **Library/API parity incomplete:** upstream CloudStream API surface is large; desktop library is a JVM-safe subset. Plugin ABI drift/missing methods can break load or runtime.
- **Windows parity missing:** sandbox launchers are Linux-oriented (bubblewrap/landlock/systemd/cgroup/netns). Windows has no equivalent enforced sandbox path.
- **Distribution/release incomplete:** packaging/update/signing/runtime deps (mpv/VLC/dex2jvm) not productized.
- **Security boundaries need continuous proof:** restricted proxy, no direct egress, no auto-activation, artifact trust/provenance, log redaction, temp-file cleanup.
- **Operational edge cases:** empty/invalid search results, rate limits/429/captcha, geo blocks, expired signed URLs, HLS/DASH, subtitles, headers/referrer, cookies/login, live streams, pagination, provider API changes.

## Upstream analysis (`./upstreams/`)

Pinned/upstream copies are reference inputs, not runtime dependencies copied ad hoc.

| Upstream | Version/pin | What it is | Use in this project | Delta / risk |
|---|---|---|---|---|
| `cloudstream-v4.9.1` | v4.9.1 (`c92e0cf`) | Official CloudStream app + library + shared + docs | Primary behavioral/API reference for provider models, plugin ABI, extractor behavior, repo/index semantics. | Android-first; desktop cannot reuse app/UI/storage/service/WebView code directly. API/behavior drift risk when upstream moves. |
| `cloudstream-desktop-unofficial-main` | snapshot (main) | Unofficial Windows desktop fork (Compose+SQLDelight+MPV, sandboxed CS/Mihon/Stremio) | Reference for desktop packaging, player bridge, sandbox/runtime ideas, feature scope realism. | Windows-centric, alpha, different architecture/license constraints; do not copy blindly. Stremio/Mihon/AppContainer are not our current Linux sandbox model. |
| `cs-repos-v4.9.1` | v4.9.1 | Official/community repo index metadata (`repos-db.json`) | Source shape for repo import/catalog parsing and trust model. | Contains community repos; metadata can be stale/malicious/unavailable. Treat as untrusted input. |
| `testplugins-v4.9.1` | v4.9.1 | Official plugin template/test plugins | Reference for minimal plugin structure/build expectations and test fixtures. | Template targets Android/CloudStream plugin toolchain; not desktop runtime validation by itself. |
| `newpipeextractor-v0.26.3` | v0.26.3 | NewPipe extractor library | Used for NewPipe-backed extraction paths; worker initializes NewPipe with restricted downloader. | Upstream extractor/site breakage common; network policy must remain proxy-bound; version bumps need regression tests. |
| `nicehttp-vLatest` | 0.4.18 (latest snapshot) | Lightweight OkHttp wrapper used in ecosystem | Reference for request/response semantics expected by plugins; not directly adopted as desktop-wide client. | Android-oriented convenience; avoid widening surface unless needed. |
| `dependencies.md` | local notes | Pin/update checklist | Operational reference for upstream pin review. | Must stay aligned with actual pins. |
| `README.md` | local index | Upstream inventory/status | Onboarding/reference. | Keep dates/status factual. |

### Upstream-driven constraints

- **Upstream-first:** when porting behavior, match CloudStream/NewPipe semantics before inventing desktop-specific behavior.
- **ABI reality:** community plugins are compiled against CloudStream plugin/library expectations; desktop support is a compatibility subset, not full Android.
- **Repo ecosystem:** cs-repos is metadata, not trust. Download/install/activate must remain explicit and fail-closed.
- **Reference, not forked runtime:** unofficial desktop fork proves feasibility patterns but is not an upstream source of truth.

## Cross-cutting edge cases (must be handled by slices)

- **Security/sandbox:** no direct worker egress; proxy fail-closed; no silent sandbox downgrade; no auto plugin activation; no execution from untrusted paths outside staging; redact secrets/URLs/tokens/cookies.
- **Plugin artifacts:** bad zip/dex, missing manifest, wrong ABI, duplicate class names, huge archives, path traversal, symlinks, concurrent downloads, partial/corrupt cache, checksum mismatch.
- **Provider/runtime:** empty search, null/blank URLs, pagination, missing posters/metadata, non-UTF8, slow/timeout, 429/captcha, geo-block, Cloudflare/anti-bot, login-required, DRM, expired signed URLs, HLS/DASH/MP4, subtitles, referer/UA headers.
- **Playback:** no links, multiple links, broken link, unsupported codec/container, mpv missing/crash, seek/resume near end, live stream no duration, audio-only, external player handoff failure.
- **Data/state:** corrupted JSON stores, migration/versioning, concurrent writes, disk full, permission denied, stale cache, cleanup on failure.
- **Platform:** Linux-only sandbox features now; Windows/macOS behavior must be explicit (supported/unsupported/fail-closed), not accidental.
- **Observability:** user-visible error must be actionable; logs must be redacted and bounded.

## Vertical-slice roadmap (atomic)

Status legend: `DONE` (evidence exists), `PARTIAL`, `OPEN`, `BLOCKED`.

### Slice S0 — Reproducible baseline & safety gate
- **Status:** DONE/PARTIAL (maintain)
- **User value:** developer/user can build and run known-safe baseline; regressions are caught.
- **Scope:** CI/build (`./gradlew build`), module wiring, docs (`README`, `developer-guide`, ADRs), local app-data stores, demo fallback.
- **Acceptance:** clean build passes; app launches; demo mode works without plugins; docs match commands/modules.
- **Edge cases:** missing JDK 21, missing native libs, corrupted local JSON, missing plugin jar -> demo fallback.
- **Pipeline artifacts:** keep TODOs/ADRs updated; ticket any build/doc drift.

### Slice S1 — Real provider discovery to playable-link resolution in sandbox (YouTube-class)
- **Status:** PARTIAL (YouTube PASS; Twitch diagnosed; others partial; Archive worker integration test green)
- **User value:** user can search a real provider in sandbox and get real details/links without weakening isolation.
- **Scope:** worker NewPipe/proxy/diagnostics, DEX conversion/staging, worker-backed provider adapter, desktop search/detail/link calls, redacted logs.
- **Acceptance:** official YouTubeProvider v1 passes install/load/search/details/loadLinks in normal sandbox path; downloader uses restricted proxy only; failures return redacted cause chains.
- **Edge cases:** `downloader is null`, missing proxy, 429/captcha, signed URL expiry, empty results, null/blank data URL, extractor schema drift.
- **Evidence (recent):** `./gradlew :desktopApp:test --tests "com.example.cloudstream.desktop.worker.ArchiveOrgLiveProviderTest"` BUILD SUCCESSFUL (2026-12-09). `plugins/archiveorg-provider:jar` builds (`plugins/archiveorg-provider/build/libs/archiveorg-provider.jar`). Desktop S1c hardening: `WorkerBackedContentProvider.search()` drops blank/invalid URLs and normalizes fields; `HomeScreen` filters invalid resolved source URLs and uses preferred-quality selection for “Open source”.
- **Next atomic tickets:**
  - S1a: add fixture/test asserting NewPipe unavailable when proxy missing (already present; keep).
  - S1b: validate one more official non-Android provider end-to-end (search/details/links) with evidence (YouTube/Dailymotion provider artifacts not present in repo; Archive covered at worker-test level).
  - S1c: normalize empty/invalid search rows before detail fetch in desktop harness/UI. (done in worker adapter + UI source filtering; still needs real UI E2E confirmation)

### Slice S2 — End-to-end playback from real resolved link
- **Status:** PARTIAL (Archive resolved-link -> mpv smoke PASS; UI E2E still unrecorded)
- **User value:** user selects a real search result and plays it.
- **Scope:** UI action -> `loadLinks` -> source selection (`PlaybackSourceSelector`) -> `ExternalMpvLauncher`/playback backend -> error surface/logging.
- **Acceptance:** for a validated provider (YouTube/Dailymotion/Archive fixture), user can trigger playback from UI and mpv receives playable URL + required headers/referer; failure is actionable. (Not met end-to-end in live UI session; automated smoke proves resolved Archive URL playable by mpv and launcher arg/header mapping is safe.)
- **Edge cases:** no mpv installed, multiple qualities, HLS/DASH, referer/UA required, expired URL, 403/geo block, live stream, subtitle absence, process exit nonzero. (mpv missing path reports actionable message; HLS/DASH/header-required/live/403 cases need runtime fixtures.)
- **Tests (evidence):** `./gradlew :desktopApp:test --tests "com.example.cloudstream.desktop.playback.*Test" --tests "com.example.cloudstream.desktop.ui.HomeScreenLogicTest"` BUILD SUCCESSFUL (2026-12-09). `CS_LIVE_PROVIDER_TEST=1 ./gradlew :desktopApp:test --tests "com.example.cloudstream.desktop.worker.ArchiveOrgLiveProviderTest"` BUILD SUCCESSFUL (2026-12-09). `CS_LIVE_PROVIDER_TEST=1 ./gradlew :desktopApp:test --tests "com.example.cloudstream.desktop.worker.ArchiveOrgPlaybackSmokeTest"` BUILD SUCCESSFUL (2026-12-09, sandboxed worker resolved Archive download URL; mpv `--no-video --ao=null --vo=null --frames=1` exited 0; no URLs logged). Manual GUI E2E checklist still required.
- **Recent changes:** `ExternalMpvLauncher` clearer missing-mpv message; `HomeScreen` filters blank source URLs and uses preferred quality for both “Open source” actions; added opt-in `ArchiveOrgPlaybackSmokeTest` (live, gated).

### Slice S3 — In-app playback session & resume
- **Status:** PARTIAL
- **User value:** user can play/resume inside desktop flow (or managed external player session) with progress saved.
- **Scope:** playback launcher/session model, watch-history save/update, Continue Watching UI, mpv IPC/state polling where safe.
- **Acceptance:** start playback, quit/finish, see Continue Watching entry; resume from saved position; completion threshold handled.
- **Edge cases:** unknown duration, near-end, repeated opens, corrupted history file, clock skew, partial playback, multiple episodes.
- **Design:** `docs/specs/S3-session-resume-design.md` — external mpv IPC transport, session lifecycle, watch-history integration, failure handling.
- **Reconnaissance (2026-12-10, historical):** S3 reconnaissance complete; decision recorded: external mpv only for the first implementation, embedded libmpv deferred.
- **Evidence (2026-12-10):** `HomeScreen` now saves a `PersistedWatchHistoryRepository` entry when an external playback launch succeeds (`playSource`), so launched items can appear in Continue Watching (`MainScreen` wires real repo). Verification: `./gradlew :desktopApp:test --tests com.example.cloudstream.desktop.ui.HomeScreenLogicTest --tests com.example.cloudstream.desktop.storage.FileWatchHistoryStorageTest` PASS. Not done: no mpv IPC position/duration tracking, no resume-from-saved-position, no completion threshold, no GUI E2E proof.
- **Implementation progress (2026-12-10/11):**
  - S3a DONE: `MpvIpcTransport` with JSON framing, request/response correlation, event channel, timeout/retry handling (`desktopApp/src/jvmMain/kotlin/com/example/cloudstream/desktop/playback/ipc/MpvIpcTransport.kt`)
  - S3b DONE: `MpvSession` state machine with process management, property observation (position/duration), watch-history persistence (`desktopApp/src/jvmMain/kotlin/com/example/cloudstream/desktop/playback/session/MpvSession.kt`)
  - S3c DONE: Watch-history integration in session (periodic position save, completion threshold 90%, unknown-duration/live handling) (`MpvSession.kt`)
  - S3d DONE: `MpvSessionManager` wires session into launcher, replaces previous session on new launch, exposes UI StateFlows (`desktopApp/src/jvmMain/kotlin/com/example/cloudstream/desktop/playback/session/MpvSessionManager.kt`)
  - S3e DONE: Fake mpv IPC server fixture for deterministic testing (`desktopApp/src/jvmTest/kotlin/com/example/cloudstream/desktop/playback/ipc/FakeMpvIpcServer.kt`)
  - S3f DONE: Real mpv IPC integration test (`ArchiveOrgPlaybackSmokeTest`, gated by `CS_LIVE_PROVIDER_TEST=1`, mpv v0.42.0 verified)
  - S3g DONE: Resume-from-saved-position GUI integration — `MpvSessionManager.getResumePosition()`, `ContinueWatchingScreen.onResumeClick` passes `--start` to mpv
  - S3h DONE: Completion threshold UI integration — 90% threshold in `MpvSession`, `isCompleted` in watch history
- **Tests passing (2026-12-11):**
  - `./gradlew :desktopApp:test --tests "com.example.cloudstream.desktop.playback.*"` BUILD SUCCESSFUL
  - `./gradlew :desktopApp:test --tests "com.example.cloudstream.desktop.ui.HomeScreenLogicTest"` BUILD SUCCESSFUL
  - `./gradlew :desktopApp:test --tests "com.example.cloudstream.desktop.ui.WatchHistoryViewModelTest"` BUILD SUCCESSFUL
  - `./gradlew :desktopApp:test --tests "com.example.cloudstream.desktop.storage.FileWatchHistoryStorageTest"` BUILD SUCCESSFUL
  - `CS_LIVE_PROVIDER_TEST=1 ./gradlew :desktopApp:test --tests "com.example.cloudstream.desktop.worker.ArchiveOrgPlaybackSmokeTest"` BUILD SUCCESSFUL (mpv v0.42.0)
  - `./gradlew :shared:test :platform:test` BUILD SUCCESSFUL
- **Remaining:** Manual GUI E2E proof for resume and completion threshold (automated unit/integration tests complete).

### Slice S4 — Plugin catalog/install/activate lifecycle (safe)
- **Status:** PARTIAL
- **User value:** user can discover, download, verify, explicitly activate, and run a compatible plugin.
- **Scope:** repo import/fetch (`cs-repos` shape), plugin manifest/download/store, checksum/provenance display, explicit activation, staged load in worker.
- **Acceptance:** user can import repo index, see plugins, download artifact, see SHA-256/status, explicitly activate/load compatible plugin, and search. No auto-activation.
- **Edge cases:** unreachable repo, malformed JSON, duplicate plugins/versions, checksum mismatch, partial download, downgrade/upgrade, disabled repo, incompatible ABI/Android refs.
- **Evidence (2026-12-10):** `PluginArtifactManager` enforces SHA-256 when manifest hash is present and stages atomically; `PluginArtifactManagerTest` (file:// fixture) proves SHA verify + mismatch fail-closed + no temp residue (PASS). `ExtensionsScreen` now has explicit "Activate" action for downloaded artifacts (no auto-activation); `Main` wires activation callback to stage `.jar`, load via existing isolated worker, and switch active provider (fail-closed for missing/non-jar; `.cs3` reports dex2jvm config required). Fixture integration `PluginLifecycleIntegrationTest` (PASS, `./gradlew :desktopApp:test --tests com.example.cloudstream.desktop.worker.PluginLifecycleIntegrationTest`) proves local catalog JSON -> `RepositoryStore`/`RepositoryManifestParser` -> download (file://) -> SHA verify -> stage -> explicit worker `loadExtension` -> provider registered (`Archive.org`) using real components/worker boundary; no network. Live search/use evidence remains separate (`ArchiveOrgLiveProviderTest` / smoke). Still missing: real repo/catalog GUI E2E, `.cs3` in-app activation (dex config), and full GUI click-through proof.

### Slice S5 — Compatibility matrix & diagnostics productization
- **Status:** PARTIAL → near-DONE (models + redaction + renderer + fixture loader + batch runner + SQLite results DB + live-harness evidence recording implemented; exhaustive batch runs still in progress)
- **User value:** user/dev gets clear "supported/unsupported/failed" reason instead of opaque crashes.
- **Scope:** preflight (Android refs/resources), DEX conversion errors, worker call errors, UI error rendering, `.scratch`/docs matrix automation.
- **Acceptance:** each tested plugin records stage outcome (preflight/convert/load/register/search/details/links/playback), redacted error class/code/cause chain, and decision.
- **Edge cases:** timeout vs provider failure, proxy denial, captcha, missing converter, oversized artifact, unknown ABI symbol.
- **Compatibility states (typed, deterministic, evidence-driven):**
  - `PASS`: capability demonstrably works
  - `PARTIAL`: some capabilities work, others demonstrably do not
  - `FAIL`: reproducible provider/integration failure under valid test
  - `BLOCKED_ENV`: environment constraints (network, proxy, CAPTCHA, geo, DRM, missing tooling)
  - `BLOCKED_ANDROID`: required Android-specific APIs/runtime unavailable
  - `NOT_TESTED`: no sufficient evidence
  - `INCONCLUSIVE`: evidence exists but doesn't clearly establish capability
- **Precedence rules (capability -> overall):** FAIL > BLOCKED_ANDROID > BLOCKED_ENV > PARTIAL > INCONCLUSIVE > PASS > NOT_TESTED
- **Implementation (2026-12-11):**
  - `CompatibilityState`, `CapabilityResult`, `CompatibilityResult`, `EvidenceReference`, `TestEnvironment`, `NetworkMode` in `plugin-worker/src/main/kotlin/com/example/cloudstream/plugins/diagnostics/CompatibilityState.kt` / `CompatibilityResult.kt`
  - Centralized redaction: `DiagnosticRedactor` with patterns for auth headers, cookies, tokens, JWT, signed URLs, private IPs, AWS/GCP/Azure keys (`plugin-worker/src/main/kotlin/com/example/cloudstream/plugins/diagnostics/DiagnosticRedactor.kt`)
  - Renderers: `DiagnosticRenderer.renderHuman()`, `renderJson()` (redacted), `renderJsonUnsafe()` (debug only) in `plugin-worker/src/main/kotlin/com/example/cloudstream/desktop/plugins/diagnostics/DiagnosticRenderer.kt`
  - CompatibilityDiagnostics data model with `computeOverall()` precedence in `plugin-worker/src/main/kotlin/com/example/cloudstream/desktop/plugins/diagnostics/CompatibilityDiagnostics.kt`
  - Shared `CompatibilityReport` for aggregated export in `shared/src/main/kotlin/com/example/cloudstream/diagnostics/CompatibilityReport.kt`
- **Tests passing (2026-12-11):**
  - `./gradlew :plugin-worker:test --tests "com.example.cloudstream.plugins.diagnostics.*"` BUILD SUCCESSFUL
  - `./gradlew :plugin-worker:test --tests "com.example.cloudstream.desktop.plugins.diagnostics.*"` BUILD SUCCESSFUL
  - Redaction adversarial tests: idempotence, nested fields, serialized JSON, multiple pattern overlap
  - Classification tests: mixed PASS/PARTIAL/FAIL/BLOCKED/INCONCLUSIVE aggregation
  - Deterministic in-memory fixtures (no SQLite, no network, no external plugins)
- **Implementation (2026-12-11, continued):**
  - S5b DONE: `CompatibilityFixtureLoader` loads/dumps `CompatibilityResult` from JSON fixtures with cross-checking of declared overall vs computed (`plugin-worker/src/main/kotlin/com/example/cloudstream/plugins/diagnostics/CompatibilityFixtureLoader.kt`)
  - S5c DONE: `CompatibilityReportRenderer` produces human + JSON output with centralized redaction; `CompatibilityResult.redacted()` extension (`plugin-worker/src/main/kotlin/com/example/cloudstream/plugins/diagnostics/CompatibilityReportRenderer.kt`)
  - S5d DONE (2026-12-11): `CompatibilityBatchRunner.run(dir, store?)` aggregates a fixture directory into a redacted markdown matrix + per-state summary, fails closed on zero parseable fixtures, and appends every valid result to the SQLite results DB (`plugin-worker/src/main/kotlin/com/example/cloudstream/plugins/diagnostics/CompatibilityBatchRunner.kt`). Live-harness integration: gated `Cs3LiveBatchSmokeTest` now records a redacted `CompatibilityResult` fixture per run into `CS_COMPAT_FIXTURE_DIR` (default `/tmp/opencode/compat-fixtures`) via `CompatibilityEvidenceRecorder` (redacts reasons/evidence/notes before writing; stable fixture name = provider + sha256 prefix), so batch runs become reproducible offline evidence.
  - S5e DONE (2026-12-11): `CompatibilityResultsStore` — SQLDelight 2.1.0 + sqlite-driver JVM DB (`app.cash.sqldelight:sqlite-driver`), append-only `compatibilityRun` table with normalized query columns + authoritative redacted `fixtureJson` (round-trips through `CompatibilityFixtureLoader`, contradictory rows fail loudly); queries: `insertRun`, `latestRunPerProvider` (MAX(id) — immune to clock skew), `runsForProvider`, `countByOverall`; file-backed reopen-safe (schema created only for new/empty DB) + in-memory for tests (`plugin-worker/src/main/kotlin/com/example/cloudstream/plugins/diagnostics/CompatibilityResultsStore.kt`, schema `plugin-worker/src/main/sqldelight/.../Compatibility.sq`).
  - S11 IN PROGRESS: Exhaustive plugin-matrix validation of `test-plugins.local.md`
- **Tests passing (2026-12-11, S5d/S5e evidence):**
  - `./gradlew :plugin-worker:test --tests "com.example.cloudstream.plugins.diagnostics.*"` BUILD SUCCESSFUL (123 tests incl. 7 new `CompatibilityResultsStoreTest`: round-trip, latest-per-provider by insertion order (clock-skew immune), full history newest-first, countByOverall, file-backed reopen, corrupt-row loud failure)
  - `./gradlew :desktopApp:test --tests "com.example.cloudstream.desktop.worker.CompatibilityEvidenceRecorderTest"` BUILD SUCCESSFUL (5 tests: fixture round-trip with computed overall, BLOCKED_ANDROID classification, stable fixture naming, secret redaction before write, empty-capability rejection)
  - NOTE (2026-12-11, triaged & closed): the earlier `WorkerLandlockEnforcementTest` fd-97 failure was a **test defect, not a sandbox defect** — original failure: false positive from descriptor-number reuse (content-blind `fd_read` probe returned `FD_READ_OK` for the worker JVM's own transient fd at number 97, observed: `~/.gradle/.../org.xerial/sqlite-jdbc/3.49.1.0/...jar`; `fd_exists` had reported `FD:false` moments earlier). Root cause: probe assumed fd 97 still referred to the original host FD. Corrective action: content-based FD-isolation assertion (unique secret marker in fd content, 10 samples to catch number reuse, explicitly non-CLOEXEC wrapper fd) **plus a positive control** that deliberately allows the host fd through plain bwrap and MUST be detected (`LL_FD_AUDIT_CONTROL ...marker=true`) — proving the check is not vacuous. Verification: `WorkerLandlockEnforcementTest` (10 tests incl. control) and `WorkerFdAuditTest` pass. Caveat: verifies the tested launch path (bash→bwrap→landlock_exec→java) and this environment (kernel 7.3.8-1-cachyos) only, not every descriptor-inheritance scenario; multi-kernel repro open at `.scratch/fd-hygiene-landlock/issues/01-multi-kernel-repro.md`. Broader sandbox claims remain tied to their own evidence.

### Slice S6 — Upstream library/API parity for common desktop-safe providers
- **Status:** OPEN
- **User value:** more real providers work without plugin-specific hacks.
- **Scope:** `library/` JVM-safe port areas needed by validated plugins; `ContentContracts` mapping; worker adapter.
- **Acceptance:** selected official providers (no Android resources/UI/WebView requirement) pass load/search/details/links; ABI checklist updated.
- **Edge cases:** missing API methods, default interface behavior, enum/name drift, nullability, coroutine/context expectations.

### Slice S7 — Android-compat boundary (evidence-driven only)
- **Status:** OPEN/BLOCKED by evidence
- **User value:** clear support boundary; no unsafe fake Android runtime.
- **Scope:** preflight policy, optional narrow shims only when proven safe (no UI/resource/WebView semantics fakery), docs.
- **Acceptance:** unsupported Android-dependent plugins fail closed with explicit reason; any shim has tests and evidence from real artifact.
- **Edge cases:** partial Android class refs, resources required, Context storage, notifications, WebView auth/challenge flows.

### Slice S8 — Data portability, settings, and resilience
- **Status:** DONE (atomic writes + migration + recovery proven)
- **User value:** app state is reliable across restarts/failures.
- **Scope:** settings/watch history/bookmarks/repos/plugin stores, migrations, atomic writes, backup/recovery.
- **Acceptance:** corrupt/missing store files recover safely; schema versioned; writes atomic; no secret leakage.
- **Edge cases:** disk full, concurrent process, old schema, partial JSON, invalid paths.
- **Evidence (2026-12-09/10):**
  - `shared/.../VersionedJson.kt` — schema v1 envelope format for bookmarks/settings/watch-history/repo/plugin-download stores
  - `shared/.../Bookmarks.kt` — legacy array-to-v1 migration, backup-before-migrate, fail-closed on malformed
  - `shared/.../WatchHistory.kt` — legacy format (id,url,name,youtubeId,type,addedAt,positionMs,durationMs) → v1 with PlaybackPosition model
  - `shared/.../RepositoryStore.kt` and `PluginDownloadStore.kt` — use `VersionedJson.persistEnabled` guard, wrap/write via `FileWatchHistoryStorage`
  - `desktopApp/.../JsonSettingsStore.kt` — legacy object format migrated to v1, backup-before-migrate guard fixed (was: load-before-backup)
  - `desktopApp/.../storage/FileWatchHistoryStorage.kt` — atomic writes (temp file + move, REPLACE_EXISTING; ATOMIC_MOVE when supported); read non-throwing on corrupt bytes
  - `desktopApp/.../storage/AppLogStore.kt` — clear/trim rewrites now atomic
- **Tests passing (2026-12-11):**
  - `./gradlew :shared:test` (66 tests PASS)
  - `./gradlew :desktopApp:test --tests "*Storage*"` (12 tests PASS)
  - Migration tests: fresh stores, existing unversioned stores, each supported historical version, repeated migration, malformed JSON, unknown future versions, partial records, failed writes all handled correctly
  - Restart/reload verification: legacy data persisted and recovered correctly on app restart
- **Remaining:** Schema versioning/migration tests for edge cases (disk-full, permission-failure), explicit audit for any future store not using `WatchHistoryStorage`.

### Slice S9 — Packaging & release (Linux first, then Windows plan)
- **Status:** OPEN
- **User value:** installable desktop build with documented runtime deps.
- **Scope:** Gradle dist/installers, bundled/runtime dependency checks (Java/mpv/dex2jvm), update/channel policy, signing/checksums.
- **Acceptance:** reproducible Linux package/run instructions; release artifact checksums; clear optional deps.
- **Edge cases:** missing mpv, glibc/runtime mismatch, sandbox unavailable, proxy certs, offline startup.

### Slice S10 — Windows sandbox/parity decision
- **Status:** OPEN
- **User value:** Windows support is either safely sandboxed or explicitly limited.
- **Scope:** evaluate Windows isolation model (AppContainer/Job objects/WFP/etc.) vs Linux model; do not claim parity without enforcement.
- **Acceptance:** documented decision + prototype or explicit fail-closed unsupported status.
- **Edge cases:** no netns equivalent, filesystem ACL gaps, subprocess escape, antivirus interference.

### Slice S11 — Exhaustive plugin-matrix validation (`test-plugins.local.md`)
- **Status:** PARTIAL (batch 01 recorded; exhaustive run not complete)
- **User value:** known support status for every plugin in the local reference list, with reproducible evidence and no unsafe behavior.
- **Scope:** all repos/extensions named in `test-plugins.local.md` (local-only, gitignored; 31 repos / 760 named extensions at time of roadmap update). Process in small batches by repo/provider; record per-plugin evidence.
- **Acceptance:** for each plugin/artifact tested, record repo/name/version/URL/SHA-256 (when downloaded), and stage outcomes: `metadata_fetch`, `download`, `manifest/preflight`, `dex_convert` (if .cs3), `load/register`, `search`, `details`, `loadLinks`, `playback` (manual where feasible). Each row gets verdict (`PASS`, `PARTIAL`, `BLOCKED_ANDROID`, `BLOCKED_ABI`, `FAIL_RUNTIME`, `INCONCLUSIVE_NETWORK`, `UNSUPPORTED`) + redacted error/cause chain.
- **Pipeline:** triage batch -> spec test inputs -> ticket per repo/batch -> implement/run harness -> verify evidence -> update matrix doc. Never commit `test-plugins.local.md` or downloaded artifacts.
- **Safety constraints:** normal sandbox only (bubblewrap/landlock/systemd/cgroup as available + restricted proxy + worker `--unshare-net`); explicit opt-in DEX conversion only with pinned converter; no Android UI/resource stubs; no auto-activation; no direct egress; no secrets/tokens/cookies/signed URLs in logs.
- **Edge cases:** repo unreachable/404/rate-limited; malformed repo/plugin JSON; duplicate names across repos; missing/changed artifact URL; checksum drift; huge/corrupt zip/dex; path traversal; `requiresResources=true`; Android API refs; missing upstream ABI symbols; provider needs login/captcha/geo/DRM/WebView; empty search; invalid/blank URLs; expired links; HLS/DASH/subtitles; live-only streams; slow/timeouts; nondeterministic site behavior.
- **Execution order:** official `recloudstream/extensions` first (baseline), then repos with desktop-safe/non-Android candidates, then Android-heavy repos (expect fail-closed). Re-test known fixtures (Dailymotion/Archive/YouTube/Twitch/MoviesDrive) when runtime changes.
- **Artifacts:** update `.scratch/plugin-compat-test/` matrix/report per batch; summarize totals in ROADMAP status notes.
- **Evidence (2026-12-09):** batch 01 recorded at `.scratch/plugin-compat-test/batch-01-official-recloudstream.md` (official repo, 5 named extensions). Totals: PASS(worker path)=1 (Dailymotion), PARTIAL=2 (InternetArchive 0 links; Twitch details fail), FAIL_RUNTIME=1 (YouTube `downloader is null`), INCONCLUSIVE=1 (Invidious 0 results). No new artifact downloads; reused prior sandboxed redacted evidence. Local ArchiveOrg fixture also PASS (worker+mpv smoke).
- **Evidence (2026-12-09, batch 02):** `.scratch/plugin-compat-test/batch-02-global-manifest-only.md` (Mega/CSX/Indflix manifests fetched; 9 rows). Added desktop no-op `com.lagradost.cloudstream3.network.CloudflareKiller` stub (`library/src/jvmMain/.../CloudflareKiller.kt`) to satisfy plugin classloading/API shape only; no WebView/CF bypass (fail-closed). Gated live smokes (`CS_LIVE_PROVIDER_TEST=1 ./gradlew :desktopApp:cleanTest :desktopApp:test --tests com.example.cloudstream.desktop.worker.Cs3LiveBatchSmokeTest`, sandboxed worker + restricted proxy + `--unshare-net`, pinned dex2jvm `6041373...` sha256 `33ee12b7...`, 2026-12-09): Bollyflix v33 (`.cs3` sha256 `507b486b...`, 38129B) PASS worker path (load `[BollyFlix]`, search 2, details present, links 6, no GUI A/V). Moviesmod v33 (`.cs3` sha256 `9433fd97...`, 44518B) PARTIAL (provider `Moviesmod`, query `animal`: search 16, details present, episodes 43, links 0). `TopMovies` follow-up: proxy CONNECT 403 (INCONCLUSIVE_NETWORK/PROXY_POLICY). IndStream v135 (`.cs3` sha256 `dd86e607...`, 500471B) and Multimovies v52 (`.cs3` sha256 `e0b4a16d...`, 138155B) BLOCKED_ANDROID (worker preflight redacted `android_api_refs`; fail-closed). Next: continue batched manifest/live smokes across remaining `test-plugins.local.md` repos (760 named extensions); classify CF-dependent providers as fail-closed unless non-WebView path proven.


## Dependency graph (high level)
```text
S0 Baseline
 └─ S1 Real provider sandboxed resolve (PARTIAL)
      ├─ S2 Playback E2E (real link -> mpv)
      │   └─ S3 Session/resume (S3a–S3h implemented; GUI E2E outstanding)
      ├─ S4 Catalog/install/activate lifecycle
      └─ S5 Compatibility matrix/diagnostics (models + redaction + fixture loader + batch runner + SQLite results DB DONE; exhaustive batch runs in progress)
      └─ S6 Library/API parity
          └─ S7 Android boundary (only evidence-driven)
S8 ✅ DONE (atomic writes + migration + recovery)
S9 Packaging after S2/S4 minimum
S10 Windows parity independent but blocked on security model
S11 Exhaustive plugin matrix runs continuously after S1/S5; feeds S6/S7
```

## Definition of done (global)

A slice is `DONE` only when:

1. **Triage/spec/tickets** recorded (issue/scratch/doc) with scope and non-goals.
2. **Implementation** is smallest complete change; no sandbox/security weakening; no fake success.
3. **Verification** includes exact commands, pass/fail, and artifact identity/SHA-256 when external artifacts are used.
4. **Edge cases** covered by tests or explicit fail-closed behavior.
5. **Docs updated** (ROADMAP/ADR/scratch matrix) with evidence and remaining limits.
6. **User-facing behavior**: actionable error messages; redacted logs; no secrets/tokens/signed URLs leaked.

## Immediate next slices (recommended order)

1. **S11**: continue exhaustive batched validation of `test-plugins.local.md` (31 repos / 760 named extensions; official repo first) using the now-complete S5 pipeline (fixtures -> batch runner -> SQLite history); keep fail-closed and redacted evidence. Landlock fd-hygiene regression triaged as test defect (see `.scratch/fd-hygiene-landlock/`); multi-kernel repro ticket remains open but does not block S11.
2. **S4**: complete explicit download/activate/use flow for one compatible plugin from imported repo metadata.
3. **S1c/S2**: make real resolved link playable end-to-end from desktop UI (YouTube/Dailymotion/Archive known-good fixtures), with header-aware mpv launch and redacted errors.
4. **S6**: only after evidence from S5/S11 failures; fix generic library gaps, not plugin hacks.

## Evidence index

- `TODOs.md` — historical phase checklist.
- `docs/adr/*` — architecture decisions.
- `docs/abi-compatibility.md`, `docs/android-compat-investigation.md`, `docs/DEX_TO_JVM_FEASIBILITY_REPORT.md` — plugin/ABI/DEX boundary.
- `docs/M3_3B_WORKER_PLUGIN_EXECUTION.md`, `docs/M3_3C_*`, `docs/M3_3D_*`, `docs/M3_3G_SECURITY_VERIFICATION_REPORT.md`, `docs/M3_3H_*`, `docs/M3_3I_*`, `docs/M3_3J_*`, `docs/M3_3K_*` — worker/sandbox/security evidence.
- `.scratch/plugin-compat-test/*` — M4.6/M4.6.2 compatibility and real sandbox validation.
- `test-plugins.local.md` (local-only, gitignored) — full community plugin reference list to be tested under S11 (do not commit).
- `upstreams/README.md`, `upstreams/dependencies.md` — pinned upstream inventory.
