# M4.6 — Community Plugin Compatibility Matrix (representative 10)

**Branch:** `experiment/m4-first-provider`  
**HEAD:** `6c713fc0858f2d844bcc9da4244406dfbfacab10` (unchanged)  
**Date of evidence:** 2026-12-09 (local run)  
**Evidence:** `.scratch/plugin-compat-test/report.md`, `/tmp/opencode/plugin-test/results.txt` (raw; temp), local harness `/tmp/opencode/plugin-test/RunPluginCompat.kt` (temp).  
**Architecture under test (unchanged):** sandboxed worker, `LINUX_BUBBLEWRAP_RESOURCE_LIMITED` + `SystemdResourceLimitedLauncher`, `RESTRICTED_PUBLIC_PROXY` unix socket, worker `--unshare-net` retained, opt-in DEX conversion via pinned dex2jvm `6041373e6403cf4f742fd3198b8328c1bcc53b9b`. No sandbox/proxy weakening.

## Status legend
PASS / FAIL / BLOCKED / INCONCLUSIVE / NOT TESTED / NOT APPLICABLE.

## Matrix

| Plugin (version, class) | Artifact/preflight | DEX conversion | Load | Provider registration | Search | Details | Link extraction | Playback (where testable) | Overall |
|---|---|---:|---:|---:|---:|---:|---:|---:|---|
| DailymotionProvider v4 `recloudstream.DailymotionPlugin` (11472B sha256 `9036525a64e8b3c8fe04f94e9fe89a744c13d69af684ed0d2ad2a7eb0f332cd9` dex 26036, requiresResources=false) | PASS | PASS (implied by load) | PASS | PASS (`[Dailymotion]`) | PASS (26, query "Big Buck Bunny") | PASS ("Big buck bunny") | PASS (1 link; HLS cdndirector.dailymotion.com, headers empty in this run) | INCONCLUSIVE (mpv process/IPC evidence exists from M4.5.7.x; no human A/V proof; not re-run here) | **PASS (worker path)** |
| InternetArchiveProvider v1 `recloudstream.InternetArchivePlugin` (28037B sha256 `54f3de560bebeff2e4a10d1163f6146313c59061d21c3a230125611f01b531eb` dex 67456) | PASS | PASS | PASS | PASS (`[Internet Archive]`) | PASS (26) | PASS (details returned) | INCONCLUSIVE/FAIL-for-query (0 links returned for tested query; not a runtime crash) | NOT TESTED (no link) | **PARTIAL** |
| YoutubeProvider v1 `recloudstream.YoutubePlugin` (13152B sha256 `a246eb1584cec9e69ba8c50136b9e8dc11a2fc0ab225710c31ad66c2ec4f4efe` dex 28800) | PASS | PASS | PASS | PASS (`[YouTube]`) | FAIL (`WorkerCallException: Search failed: downloader is null`) | NOT TESTED (no search result) | NOT TESTED | NOT TESTED | **FAIL (runtime compat)** |
| TwitchProvider v2 `recloudstream.TwitchPlugin` (15239B sha256 `a7cc95f77bbd00a311d122201c63babe70b63fb398641fa28bf2b2c77346150a` dex 31816) | PASS | PASS | PASS | PASS (`[Twitch]`) | PASS (38 results) | FAIL (`WorkerCallException: Load details failed: Could not load page, please try again.`) | NOT TESTED | NOT TESTED | **PARTIAL/FAIL (details)** |
| InvidiousProvider v9 `recloudstream.InvidiousPlugin` (13695B sha256 `a0a2ff7e8484f69118598d347458774935733399ba0f76ef0d4921886a7db4a9` dex 30568) | PASS | PASS | PASS | PASS (`[Invidious]`) | INCONCLUSIVE (0 results for "Big Buck Bunny"; no crash) | NOT TESTED (no result) | NOT TESTED | NOT TESTED | **INCONCLUSIVE** |
| MegaProvider v2 `com.mega.MegaPlugin` (6929B sha256 `7062fa86531ad8b8c34244c564adcba97176870a186499adbc369189ac848dbe` dex 13764) | PASS | PASS | PASS | NOT APPLICABLE (`providers=[]`) | NOT APPLICABLE | NOT APPLICABLE | NOT APPLICABLE | NOT APPLICABLE | **LOADS / NOT A CONTENT PROVIDER** |
| CineStream (CSX/Megix, manifest shows v?; blocked before load) | BLOCKED (android_api_refs: `Landroid/animation/TimeInterpolator;`, `Landroid/annotation/SuppressLint;`, `Landroid/app/Activity;`, `Landroid/app/AlertDialog$Builder;`, `Landroid/app/AlertDialog;`, `Landroid/app/Dialog;`, `Landroid/content/ClipData$Item;`, `Landroid/content/ClipData;`, `Landroid/content/ClipboardManager;`, `Landroid/content/DialogInterface$OnClickListener;` …) | NOT TESTED (blocked preflight) | BLOCKED | BLOCKED | BLOCKED | BLOCKED | BLOCKED | BLOCKED | **BLOCKED (Android/UI)** |
| MoviesDrive v33 `com.megix.MoviesDrive` (47290B sha256 `52758210caa1cf0a6dc929d0f73fec5919e0ab66e5eddf6386ed30f7c771980a` dex 110664, requiresResources=false) | PASS | PASS | PASS | PASS (`[MoviesDrive]`) | PASS (15, query "Big Buck Bunny") | PASS ("Big Trip 2: Special Delivery ...") | PASS (8 links) | NOT TESTED (no GUI/MPV playback proof in this run) | **PASS (worker path)** |
| AniChan (raghav) | BLOCKED (android_api_refs: `Landroid/annotation/SuppressLint;`, `Landroid/app/Activity;`, `Landroid/app/Dialog;`, `Landroid/content/DialogInterface;`, `Landroid/content/Intent;`, `Landroid/content/SharedPreferences$Editor;`, `Landroid/content/SharedPreferences;`, `Landroid/content/res/Resources;`, `Landroid/graphics/Typeface;`, `Landroid/graphics/drawable/ClipDrawable;` …) | NOT TESTED | BLOCKED | BLOCKED | BLOCKED | BLOCKED | BLOCKED | BLOCKED | **BLOCKED (Android/UI/prefs/resources)** |
| AnimeWorld (doGior) | BLOCKED (`requiresResources=true`; android_api_refs: `Landroid/annotation/SuppressLint;`, `Landroid/app/Activity;`, `Landroid/content/SharedPreferences$Editor;`, `Landroid/content/SharedPreferences;`, `Landroid/content/res/Resources$Theme;`, `Landroid/content/res/Resources;`, `Landroid/content/res/XmlResourceParser;`, `Landroid/graphics/drawable/Drawable;`, `Landroid/os/Bundle;`, `Landroid/util/Base64;` …) | NOT TESTED | BLOCKED | BLOCKED | BLOCKED | BLOCKED | BLOCKED | BLOCKED | **BLOCKED (Android resources + UI/prefs)** |

## Notes
- "PASS (worker path)" = real sandboxed worker load/search/details/link extraction succeeded. Not a playback/A-V guarantee.
- Zero search results (Invidious) is recorded as INCONCLUSIVE (could be instance/query/network/API), not confirmed runtime failure.
- MegaProvider loaded but exposed no providers; not counted as content-provider success.
