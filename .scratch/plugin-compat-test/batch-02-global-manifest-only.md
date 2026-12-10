# S11 Plugin Matrix — Batch 02 (global repos, manifest + gated live smoke)

- Date: 2026-12-09
- Source (local-only ref): `test-plugins.local.md` (not committed).
- Scope: Mega Repository, Megix Repo (CSX), Indflix Repo. Manifest metadata fetched from public repo manifests. Gated live `.cs3` smoke executed for Bollyflix and Moviesmod.
- Safety: sandboxed worker (`LINUX_BUBBLEWRAP_RESOURCE_LIMITED` + SystemdResourceLimitedLauncher) + `RESTRICTED_PUBLIC_PROXY` unix socket + `--unshare-net`; explicit opt-in DEX with pinned dex2jvm `6041373e6403cf4f742fd3198b8328c1bcc53b9b` (`/tmp/opencode/dex2jvm-6041373/build/dex2jvm.jar`, sha256 `33ee12b737bf8dd7219fc8b895af8673515345a668c71261e3292746557f9d0c`); no Android WebView/CF bypass; no auto-activation; no direct egress; no secrets/tokens/cookies/signed URLs.

## Runtime note (desktop compat)

- `com.lagradost.cloudstream3.network.CloudflareKiller` now exists as a desktop JVM no-op stub (`library/src/jvmMain/.../network/CloudflareKiller.kt`) to satisfy plugin classloading/API shape. It does **not** solve Cloudflare challenges (no WebView/CookieManager). Behavior remains fail-closed if a provider actually requires CF bypass.

## Results

| Plugin | Repo | Version | Artifact (manifest) | requiresResources | metadata_fetch | download | manifest/preflight | dex_convert | load/register | search | details | loadLinks | playback | Verdict | Evidence / note |
|---|---|---:|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|---|
| MegaProvider (`MegaProvider`) | self-similarity/MegaRepo | 2 | `MegaProvider.cs3` | null/unspecified | PASS (manifest reachable 2026-12-09) | NOT RUN | NOT RUN | NOT RUN | PASS (prior evidence) | N/A (no providers exposed) | N/A | N/A | N/A | **LOADS / NOT A CONTENT PROVIDER (prior)** | Prior sandboxed run: loaded, `providers=[]` (see `m46-compatibility-matrix.md` / `report.md`). |
| Bollyflix (`Bollyflix`) | SaurabhKaperwan/CSX | 33 | `Bollyflix.cs3` | null/unspecified | PASS | PASS (downloaded; bytes=38129 sha256=`507b486b195b98903b0cec0fca811c27fdff6cf200f6f94a662c64dd8abe0e59`) | PASS | PASS | PASS (`[BollyFlix]` registered) | PASS (2 results, query `bahubali`) | PASS (name present, data URL present, episodes=0) | PASS (6 links) | NOT TESTED (no GUI A/V) | **PASS (worker path)** | Live gated smoke 2026-12-09: `CS_LIVE_PROVIDER_TEST=1 CS_CS3_NAME=Bollyflix CS_CS3_URL='https://raw.githubusercontent.com/SaurabhKaperwan/CSX/builds/Bollyflix.cs3' CS_CS3_QUERY='bahubali' ./gradlew :desktopApp:cleanTest :desktopApp:test --tests com.example.cloudstream.desktop.worker.Cs3LiveBatchSmokeTest` (BUILD SUCCESSFUL). Evidence: `S11_SMOKE artifact=Bollyflix sha256=507b486b... bytes=38129 source=download`; `loaded providers=[BollyFlix]`; `search provider=BollyFlix count=2`; `details namePresent=true hasData=true episodes=0`; `links=6`. No URLs/tokens logged. |
| CineStream (`CineStream`) | SaurabhKaperwan/CSX | 487 | `CineStream.cs3` | null/unspecified | PASS | PRIOR ONLY | BLOCKED (prior) | NOT RUN (blocked pre-convert) | BLOCKED | BLOCKED | BLOCKED | BLOCKED | BLOCKED | **BLOCKED_ANDROID (prior evidence)** | Prior worker preflight blocked Android/framework refs (Activity/Dialog/Clipboard/etc.). Do not stub Android APIs. |
| MoviesDrive (`MoviesDrive`) | SaurabhKaperwan/CSX | 33 | `MoviesDrive.cs3` | null/unspecified | PASS | PRIOR ONLY | PASS (prior) | PASS (prior) | PASS | PASS (15) | PASS | PASS (8 links) | NOT TESTED | **PASS (worker path, prior)** | Prior sandboxed run; no GUI A/V proof. Re-test when runtime changes. |
| Moviesmod (`Moviesmod`) | SaurabhKaperwan/CSX | 33 | `Moviesmod.cs3` | null/unspecified | PASS | PASS (downloaded; bytes=44518 sha256=`9433fd970480a53f52f3ec4b49d3213c7bda5a26b109dc80ef82cd2ec13a37a7`) | PASS | PASS | PASS (`[Moviesmod, TopMovies]` registered) | PASS (16 results, query `animal`, provider `Moviesmod`) | PASS (name present, data URL present, episodes=43) | PARTIAL (0 links) | NOT TESTED | **PARTIAL (search/details ok; 0 links)** | Live gated smoke 2026-12-09: `CS_LIVE_PROVIDER_TEST=1 CS_CS3_NAME=Moviesmod CS_CS3_PROVIDER=Moviesmod ... CS_CS3_QUERY='animal'` (BUILD SUCCESSFUL). Evidence: `S11_SMOKE artifact=Moviesmod sha256=9433fd9... bytes=44518 source=download`; `loaded providers=[Moviesmod, TopMovies]`; `search provider=Moviesmod count=16`; `details namePresent=true hasData=true episodes=43`; `links=0`. Prior query `bahubali` returned 0 results (query variance). `TopMovies` + `bahubali` gave redacted proxy CONNECT 403 (INCONCLUSIVE_NETWORK/PROXY_POLICY), not plugin load failure. |
| VegaMovies (`VegaMovies`) | SaurabhKaperwan/CSX | 82 | `VegaMovies.cs3` | null/unspecified | PASS | NOT RUN | NOT RUN | NOT RUN | NOT RUN | NOT RUN | NOT RUN | NOT RUN | NOT RUN | **UNTESTED (manifest-only)** | Candidate for next live batch. |
| IndStream (`IndStream`) | dipender98/Indflix | 135 | `IndStream.cs3` | null/unspecified | PASS | PASS (downloaded; bytes=500471 sha256=`dd86e60736623d303624f10efa62489c3308ea62b07a4c9a4bd2a6150463bc6b`) | BLOCKED (android_api_refs) | NOT RUN | BLOCKED | BLOCKED | BLOCKED | BLOCKED | **BLOCKED_ANDROID** | Live gated smoke 2026-12-09 (`CS_LIVE_PROVIDER_TEST=1 CS_CS3_NAME=IndStream CS_CS3_URL='https://raw.githubusercontent.com/dipender98/Indflix/builds/IndStream.cs3' CS_CS3_QUERY='avatar'`): artifact downloaded, then worker preflight blocked with redacted `android_api_refs` (sample: Activity/Application/Dialog/Intent/SharedPreferences/Animation/Context refs). Fail-closed as designed; no Android stub. |
| Multimovies (`Multimovies`) | dipender98/Indflix | 52 | `Multimovies.cs3` | null/unspecified | PASS | PASS (downloaded; bytes=138155 sha256=`e0b4a16d4960c4d5b522167bdb0fb537664be1aab55feb8f6e72b5d574a8f4cb`) | BLOCKED (android_api_refs) | NOT RUN | BLOCKED | BLOCKED | BLOCKED | BLOCKED | **BLOCKED_ANDROID** | Live gated smoke 2026-12-09 (`CS_LIVE_PROVIDER_TEST=1 CS_CS3_NAME=Multimovies CS_CS3_URL='https://raw.githubusercontent.com/dipender98/Indflix/builds/Multimovies.cs3' CS_CS3_QUERY='avatar'`): artifact downloaded, then worker preflight blocked with redacted `android_api_refs` (sample: Animation/Dialog/Intent/SharedPreferences/Resources/Graphics refs). Fail-closed as designed; no Android stub. |
| Vegamovies (`Vegamovies`) | dipender98/Indflix | 13 | `Vegamovies.cs3` | null/unspecified | PASS | NOT RUN | NOT RUN | NOT RUN | NOT RUN | NOT RUN | NOT RUN | NOT RUN | NOT RUN | **UNTESTED (manifest-only)** |  |

## Batch summary

- Manifest rows: 9
- Live gated smokes executed: 5 (Bollyflix, Moviesmod, Moviesmod/animal, IndStream, Multimovies; plus TopMovies proxy CONNECT 403 follow-up)
- PASS (worker path): 1 (Bollyflix: search/details/links)
- PARTIAL: 1 (Moviesmod: search/details ok on `animal`, 0 links)
- BLOCKED_ANDROID: 3 (CineStream prior, IndStream, Multimovies)
- Prior PASS (worker path): 1 (MoviesDrive)
- Prior LOADS/no provider: 1 (MegaProvider)
- UNTESTED (manifest-only): 2

## Next

- Re-run Moviesmod with alternate query/provider (`TopMovies`) to classify empty-search vs runtime issue.
- Continue with one Indflix candidate (IndStream/Multimovies) to confirm pattern breadth.
- Keep CloudflareKiller as fail-closed no-op unless a safe non-WebView challenge path is proven (S6/S7 boundary).
- Do not claim playback PASS without GUI/A-V evidence.
