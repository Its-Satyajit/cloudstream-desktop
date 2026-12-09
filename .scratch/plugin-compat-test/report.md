# Community Plugin Compatibility Test (local, non-distributed)

## Scope / constraints
- **Purpose:** local testing only. This project does **not** distribute plugins. The community plugin reference list is local-only and must never be committed.
- **Reference file (renamed, ignored):** `test-plugins.local.md` (was `test plugins.md`); `.gitignore` updated to ignore it.
- **Safety constraints preserved:** existing sandboxed worker path only (`LINUX_BUBBLEWRAP_RESOURCE_LIMITED` + `SystemdResourceLimitedLauncher`), `RESTRICTED_PUBLIC_PROXY` (unix socket), worker `--unshare-net` retained, opt-in DEX conversion using pinned dex2jvm `6041373e6403cf4f742fd3198b8328c1bcc53b9b`. No sandbox/proxy weakening, no unrestricted networking, no Android stubs added, no dex2jvm replacement.
- **Not tested:** full GUI end-user playback for each plugin; exhaustive test of every plugin in every repo (large/variable set). Representative sample tested end-to-end through worker load/search/details/links.

## Repo index reachability (from local reference)
Parsed 30 `cloudstreamrepo://` repo URLs from `test-plugins.local.md` and fetched repo manifests:
- **OK:** 29
- **Error:** 1 (`https://cs.eclipsia.dpdns.org/repo.json` — connection reset by peer)

Plugin lists fetched from reachable repos: 29 plugin-list manifests, totaling **hundreds of listed plugins** (sampled names captured; see `/tmp/opencode/plugin-test/pluginlists.json` during run). Representative 10 plugins selected across official/community repos.

## Test method (per plugin)
For each selected `.cs3`:
1. Download artifact (record size/SHA-256/manifest/dex size).
2. Stage artifact in temp dir.
3. Start host restricted public proxy (unix socket).
4. Start sandboxed worker (`LINUX_BUBBLEWRAP_RESOURCE_LIMITED`, restricted proxy, `--unshare-net`, DEX enabled, pinned dex2jvm).
5. `loadExtension`.
6. `search` (plugin-specific query).
7. If search returned item: `loadDetails` then `loadLinks`.
8. Shutdown worker/proxy; delete temp staging.

Evidence source: `/tmp/opencode/plugin-test/results.txt` (raw run output).

## Results (representative sample)

| Plugin | Repo/source | Load/Register | Search | Details/Links | Verdict | Notes |
|---|---|---:|---:|---:|---:|---|
| DailymotionProvider v4 (`recloudstream.DailymotionPlugin`) | recloudstream/extensions | ✅ | ✅ 26 results ("Big buck bunny") | ✅ details + 1 link | **PASS (desktop-compatible path)** | bytes=11472 sha256=9036525a64e8b3c8... dex=26036 |
| InternetArchiveProvider v1 (`recloudstream.InternetArchivePlugin`) | recloudstream/extensions | ✅ | ✅ 26 results | ✅ details, links=0 | **PASS load/search/details (no playable link returned for query)** | bytes=28037 sha256=54f3de56... dex=67456 |
| YoutubeProvider v1 (`recloudstream.YoutubePlugin`) | recloudstream/extensions | ✅ | ❌ `downloader is null` | skipped (no search result) | **PARTIAL / incompatible runtime assumption** | Plugin loaded; search failed with worker/runtime null downloader dependency |
| TwitchProvider v2 (`recloudstream.TwitchPlugin`) | recloudstream/extensions | ✅ | ✅ 38 results | ❌ details error: "Could not load page, please try again." | **PARTIAL** | Loads/searches; detail load failed (provider/site/runtime behavior) |
| InvidiousProvider v9 (`recloudstream.InvidiousPlugin`) | recloudstream/extensions | ✅ | ✅ 0 results | skipped | **PARTIAL / inconclusive** | Loads; no results for query (instance/API variability possible) |
| MegaProvider v2 (`com.mega.MegaPlugin`) | self-similarity/MegaRepo | ✅ | skipped (no providers exposed) | skipped | **LOADS but no usable provider** | Manifest loaded; `providers=[]` |
| CineStream (Megix/CSX) | SaurabhKaperwan/CSX | ❌ blocked | n/a | n/a | **BLOCKED (Android API refs)** | Worker rejected: Android/framework refs detected (Activity/Dialog/Clipboard/etc.) |
| MoviesDrive v33 (`com.megix.MoviesDrive`) | SaurabhKaperwan/CSX | ✅ | ✅ 15 results | ✅ details + 8 links | **PASS (desktop-compatible path)** | bytes=47290 sha256=52758210... dex=110664 |
| AniChan (raghav) | KSHITIJ8473/raghav | ❌ blocked | n/a | n/a | **BLOCKED (Android API refs)** | Worker rejected: Android/framework refs (Activity/Dialog/SharedPreferences/Resources/etc.) |
| AnimeWorld (doGior) | doGior/doGiorsHadEnough | ❌ blocked | n/a | n/a | **BLOCKED (requiresResources + Android API refs)** | Declares `requiresResources=true` and Android/framework refs; unsupported by design |

## Summary
- **Tested:** 10 representative plugins (real sandboxed worker + restricted proxy + pinned dex2jvm).
- **Loaded/registered:** 7/10.
- **Blocked by compatibility/safety gates:** 3/10 (Android/framework refs; 1 also requires Android resources).
- **End-to-end usable signal (search+details and/or links):** DailymotionProvider (search/details/link), MoviesDrive (search/details/8 links), InternetArchiveProvider (search/details; 0 links for query). Others partial/inconclusive or blocked.

## Key findings
- The existing desktop sandboxed DEX path can run some real community/official plugins (including non-Archive providers) without weakening isolation.
- Common failure mode for incompatible plugins is **Android/framework API dependence** (`requiresResources` / Activity/Context/UI/storage/etc.), which is correctly blocked by worker preflight.
- Some plugins load but fail due to missing runtime assumptions (e.g. YoutubeProvider `downloader is null`) or site/runtime behavior (Twitch details error, Invidious empty search) — these are plugin/runtime compatibility issues, not sandbox weakening candidates.

## Limitations / honesty notes
- No tokens/cookies/auth headers/signed URLs logged.
- Search/link availability is network- and site-dependent; results may change over time.
- Only representative sample executed; not all listed repos/plugins tested.
- “PASS” here means worker-side load/search/details/links path worked in this run; it does **not** prove GUI playback/A-V for every returned link.
- Test artifacts were downloaded to temp dirs and cleaned up.

## Files/commands (local)
- Reference list: `test-plugins.local.md` (ignored by git).
- Raw results: `/tmp/opencode/plugin-test/results.txt`.
- Harness: temporary Kotlin runner `/tmp/opencode/plugin-test/RunPluginCompat.kt` (temp only).

---

## M4.6 update (classification pass, no code changes)

- **Git state (unchanged):** branch `experiment/m4-first-provider`, HEAD `6c713fc0858f2d844bcc9da4244406dfbfacab10`. Existing uncommitted M4.5.x files preserved; `.gitignore` modified only for local `test-plugins.local.md` ignore. No commits/merges/resets.
- **Deliverables added:**
  - `.scratch/plugin-compat-test/m46-compatibility-matrix.md` — per-stage matrix (preflight/DEX/load/register/search/details/links/playback) for 10 plugins.
  - `.scratch/plugin-compat-test/m46-root-cause-and-decision.md` — YouTube/Twitch/Invidious analysis, Android boundary, architecture decision.

### Root-cause summary
- **YouTubeProvider:** loads/registers, but search fails with `WorkerCallException: Search failed: downloader is null`. No local source match for this string; likely missing NewPipe/downloader runtime wiring expected by upstream plugin/library (inference). Not Android preflight-blocked. No fix implemented (needs confirmed semantics).
- **TwitchProvider:** search works (38), details fails with `WorkerCallException: Load details failed: Could not load page, please try again.` No local source match / no stack captured in raw output. Classified INCONCLUSIVE (plugin/page/network/runtime) pending stack-capture rerun.
- **InvidiousProvider:** 0 results, no crash — INCONCLUSIVE (instance/query/API). Not retested (no known-good instance configured).

### Android boundary (fail-closed, keep)
- **CineStream:** Android UI/clipboard/dialog/activity refs.
- **AniChan:** Android UI + SharedPreferences/Resources/Typeface/Drawable/Intent refs.
- **AnimeWorld:** `requiresResources=true` + Android Resources/Theme/XmlResourceParser/Drawable/Bundle/SharedPreferences refs.
- All remain unsupported; no stubs added.

### Successful fixtures retained
- DailymotionProvider v4 (search/details/1 link) and MoviesDrive v33 (search/details/8 links); InternetArchiveProvider as stable search/details fixture.

### Tests/build
- No code changed in M4.6; no tests/build rerun required for this classification-only pass. Previous M4.5.7.x build was green (`./gradlew build` BUILD SUCCESSFUL).

### Remaining limitations
- No live retest this pass; raw temp results may be environment/time dependent.
- No human A/V playback proof for MoviesDrive/Dailymotion in this pass.
- YouTube/Twitch root causes need stack/bytecode-level confirmation before any runtime change.
