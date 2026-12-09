# S11 Plugin Matrix — Batch 01 (official recloudstream/extensions)

- Date: 2026-12-09
- Source (local-only ref): `test-plugins.local.md` — "CloudStream Providers Repository" (`recloudstream/extensions`, `repo.json` URL recorded there; not committed).
- Scope: official repo named extensions (Dailymotion, InternetArchive, Invidious, Twitch, Youtube). Smallest first batch per ROADMAP S11.
- Constraints: no artifact download in this batch; no plugin execution in this pass. Evidence reused from prior sandboxed-worker runs recorded in `.scratch/plugin-compat-test/report.md` and `.scratch/plugin-compat-test/m46-compatibility-matrix.md` (2026-12-09). No secrets/tokens/cookies/signed URLs.

| Plugin | Repo | Version/artifact identity | metadata_fetch | download | manifest/preflight | dex_convert | load/register | search | details | loadLinks | playback | Verdict | Evidence / redacted cause |
|---|---|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|---|
| DailymotionProvider (`recloudstream.DailymotionPlugin`) | recloudstream/extensions | v4, 11472B, sha256 `9036525a64e8b3c8...` (see m46 matrix), requiresResources=false | NOT RE-RUN (repo manifest previously reachable) | NOT RE-RUN (prior local temp) | PASS | PASS (implied) | PASS | PASS (26 results, "Big Buck Bunny") | PASS | PASS (1 link) | INCONCLUSIVE (no human A/V proof this pass) | **PASS (worker path)** | Prior sandboxed worker + restricted proxy + pinned dex2jvm run. |
| InternetArchiveProvider (`recloudstream.InternetArchivePlugin`) | recloudstream/extensions | v1, 28037B, sha256 `54f3de560b...` | NOT RE-RUN | NOT RE-RUN | PASS | PASS (implied) | PASS | PASS (26 results) | PASS | FAIL/EMPTY for tested query (0 links) | NOT TESTED (no link) | **PARTIAL** | No runtime crash; 0 links for query. |
| YoutubeProvider (`recloudstream.YoutubePlugin`) | recloudstream/extensions | v1, 13152B, sha256 `a246eb1584...` | NOT RE-RUN | NOT RE-RUN | PASS | PASS (implied) | PASS | FAIL | NOT TESTED | NOT TESTED | NOT TESTED | **FAIL_RUNTIME (compat assumption)** | Redacted error: `WorkerCallException: Search failed: downloader is null` (needs stack/bytecode confirmation before fix). |
| TwitchProvider (`recloudstream.TwitchPlugin`) | recloudstream/extensions | v2, 15239B, sha256 `a7cc95f77b...` | NOT RE-RUN | NOT RE-RUN | PASS | PASS (implied) | PASS | PASS (38 results) | FAIL | NOT TESTED | NOT TESTED | **PARTIAL/INCONCLUSIVE** | Redacted error: `WorkerCallException: Load details failed: Could not load page, please try again.` (site/network/runtime; needs rerun with stack capture). |
| InvidiousProvider (`recloudstream.InvidiousPlugin`) | recloudstream/extensions | v9, 13695B, sha256 `a0a2ff7e84...` | NOT RE-RUN | NOT RE-RUN | PASS | PASS (implied) | PASS | INCONCLUSIVE (0 results, no crash) | NOT TESTED | NOT TESTED | NOT TESTED | **INCONCLUSIVE** | Instance/query/API variability possible; no known-good instance configured. |

## Batch summary
- Plugins in batch: 5
- PASS(worker path): 1
- PARTIAL: 2
- FAIL_RUNTIME: 1
- INCONCLUSIVE: 1
- BLOCKED_*: 0

## Local-dev fixture (not in official repo list)
- ArchiveOrg local provider (`plugins/archiveorg-provider`, jar built locally): worker integration PASS; resolved-link mpv smoke PASS (2026-12-09, `CS_LIVE_PROVIDER_TEST=1`). Evidence in ROADMAP S1/S2.

## Next batch (S11)
- Pick next desktop-safe/non-Android candidates from `test-plugins.local.md` (global repos) after confirming repo manifest reachability; run same sandboxed pipeline; record per-plugin evidence. Skip Android-resource/UI-dependent plugins (fail-closed expected).
