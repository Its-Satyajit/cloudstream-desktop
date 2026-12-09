# M4.6 — Root-cause analysis & architecture decision

## Evidence boundary
- Based on captured representative run (`/tmp/opencode/plugin-test/results.txt`, summarized in `report.md`/matrix). No code changes made in M4.6; no rerun against live services except what the existing captured run already contains.
- Worker path used: sandboxed, `LINUX_BUBBLEWRAP_RESOURCE_LIMITED` + restricted public proxy + `--unshare-net` + pinned dex2jvm `6041373...`. No weakening.

## 1) YouTubeProvider — `Search failed: downloader is null`

**Observed:** Load/register PASS (`[YouTube]`). Search FAIL with `WorkerCallException: Search failed: downloader is null`.

**What is known (evidence):**
- Failure happens during search execution inside plugin/runtime path, surfaced as worker call exception message `downloader is null`.
- Not a DEX conversion/load/preflight failure.
- Not reproduced as an Android preflight block (plugin loaded).

**Codebase inspection (bounded):** `rg` in `library/src`, `plugin-worker/src`, `desktopApp/src` found no local `downloader is null` string and no local `YoutubeProvider`/`NewPipeExtractorLink` implementation in this repo. This indicates the failing logic is in the **plugin artifact / upstream CloudStream library behavior it compiled against**, not in a local desktop class named in this repo.

**Likely boundary (inference, not proven):** YouTube official provider depends on NewPipe extractor/downloader wiring (`NewPipeExtractorLink`/`CommonActivity` patterns in upstream CloudStream). Desktop worker runtime likely does not initialize that downloader service. This is a **missing runtime integration/capability** (generic extractor infrastructure) rather than an Android UI stub problem — but confirming requires inspecting the exact plugin bytecode/upstream source version used by that artifact.

**Justified next step (small/generic):** only if semantics are clear: provide a desktop-safe downloader implementation for NewPipe extractor using existing HTTP client, with no Android Context/WebView/UI. Do **not** fake Android UI/services.

**Status:** root-cause direction identified; exact initialization point unconfirmed in local source.

## 2) TwitchProvider — `Load details failed: Could not load page, please try again.`

**Observed:** Load/register PASS (`[Twitch]`). Search PASS (38 results). Details FAIL with `WorkerCallException: Load details failed: Could not load page, please try again.`

**What is known:**
- Failure is after successful search; occurs in details load.
- Message is generic ("Could not load page...") and came through worker call exception; no local stack frame captured in raw results.
- Could be plugin-side page fetch/parse failure, upstream API/page change, anti-bot/rate/region behavior, or missing runtime expectation.

**Codebase inspection:** no local matching string in source; TwitchProvider source not present locally. Exact throw site unknown.

**Classification:** INCONCLUSIVE (network/service/plugin behavior) until re-run with captured stack trace/logs and/or artifact decompile/source inspection. Not evidence of sandbox breach/proxy block by itself (search succeeded over same runtime).

**Next step:** rerun with verbose worker exception stack capture and (if allowed locally) decompile only for debugging; compare same URL outside worker? No — would weaken isolation. Instead capture full exception chain inside worker logs.

## 3) InvidiousProvider — 0 results

**Observed:** Load/register PASS. Search returned 0 results for "Big Buck Bunny" (no exception).

**Interpretation:** INCONCLUSIVE. Zero results can mean bad/slow instance, API mismatch, query semantics, or content differences. Not a crash/load failure.

**Retest:** NOT PERFORMED (no known-good instance configured in this run; would require selecting instance — avoid hardcoding). Recommend retest with a configured/known-working instance and record instance identity; if still 0, compare against upstream behavior.

## 4) Android-blocked plugins (correct fail-closed)

### CineStream
- Blocked by preflight `android_api_refs` sample: `TimeInterpolator, SuppressLint, Activity, AlertDialog$Builder, AlertDialog, Dialog, ClipData/ClipboardManager, DialogInterface...`
- **Fundamental:** Activity/Dialog/AlertDialog/UI + clipboard/system UI integration; likely needs Android Context/UI lifecycle.
- **Incidental candidates:** annotations (`SuppressLint`) not root cause.
- **Decision:** remain unsupported until a real narrow non-UI subset is demonstrated; do not stub UI.

### AniChan
- Blocked by `android_api_refs`: `Activity, Dialog, SharedPreferences, Resources, Typeface, ClipDrawable, Intent...`
- **Fundamental:** UI + Android preferences/resources/theme/drawables.
- **Incidental:** annotations.
- **Decision:** unsupported.

### AnimeWorld
- Blocked by `requiresResources=true` plus `android_api_refs`: `SharedPreferences, Resources/Theme/XmlResourceParser, Drawable, Bundle, Base64...`
- **Fundamental:** Android resources (`requiresResources=true`, Resources/XmlResourceParser/Drawable) and Android app context/storage patterns.
- **Decision:** unsupported; resource model is not available on desktop.

**Policy:** keep preflight fail-closed. No placeholder stubs.

## 5) Successful fixtures to retain
- **DailymotionProvider v4** — passed load/register/search/details/link; already used in M4.5.5-M4.5.7.x playback diagnosis.
- **MoviesDrive v33** — passed load/register/search/details/8 links; good non-Archive real-world fixture.
- **InternetArchiveProvider v1** — stable search/details fixture (links query-dependent).

## 6) Architecture decision (small, evidence-driven)

**Belongs in generic desktop runtime (candidate, only with evidence):**
- Bounded diagnostic capture/redaction for worker/plugin call failures (stack/message chain) to make root cause actionable.
- A real NewPipe/downloader integration for desktop *only if* required by official providers and implementable via existing HTTP stack without Android UI/Context fakery.
- Header propagation / mpv arg safety (already done).

**Requires targeted API compatibility (high risk / defer):**
- Android Resources/Theme/XmlResourceParser/Drawable (`requiresResources`).
- Activity/Dialog/Intent/Clipboard/SharedPreferences UI/storage semantics.

**Provider-specific / external:**
- Twitch details page failure (needs captured stack + provider behavior check).
- Invidious empty results (instance/config dependent).

**Should remain unsupported (for now):**
- Plugins requiring Android UI/resources/WebView/Context storage semantics (CineStream, AniChan, AnimeWorld class).

**Next provider to test (low-risk, evidence-driven):**
- Another official `requiresResources=false`, no-Android-refs provider with simple HTTP media (e.g. a non-YouTube official provider already indexed) to broaden confidence; avoid providers requiring login/DRM/WebView.

## 7) No changes made
- No code changes, no stubs, no sandbox/proxy changes, no commits.
- Existing uncommitted M4.5.x changes preserved.
