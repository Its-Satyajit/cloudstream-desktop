# Playback and extractors

## Official CloudStream

- `loadExtractor(url, referer?, subtitleCallback, callback)` (ExtractorApi.kt): normalizes URL, unshortens, matches extractors by schema-stripped `mainUrl` (reverse order = latest registered wins), calls `getUrl`, catches exceptions per extractor but rethrows cancellation.
- Extractors emit `ExtractorLink`(s) + subtitles via callbacks; provider `loadLinks` orchestrates extractor(s).
- Built-in `Dailymotion` extractor (`library/.../extractors/Dailymotion.kt`): fetches `https://www.dailymotion.com/player/metadata/video/{id}`, parses `qualities.auto[].url` for `.m3u8`, parses subtitles from `subtitles.data` map (`label`, `urls`).

## Desktop Unofficial

- Player abstraction (`MediaPlayer`/`PlayerState`) with VLC implementation.
- `PlayerLinkHandler` + `LocalStreamProxy` pipeline: rewrites HLS/DASH manifests, handles headers, prefetch/transfer, decryptor, subtitle flattening, trailer/image handlers. This supports tricky streams but adds complexity and local attack surface.
- Designed for in-app playback; not external mpv.

## Our implementation

- `library` has same extractor model and Dailymotion extractor (same structure as official/common codebase).
- Desktop playback: `ExternalMpvLauncher` spawns system `mpv` (external process). `PlaybackLauncher`/`PlaybackSourceSelector` pick source; lifecycle/cleanup handled by app.
- Worker returns extracted links (name/url/quality/referer/isM3u8/isDash/headers).

## Observed runtime result (this session)

- DailymotionProvider v4 sandboxed worker: search/details OK; `loadLinks` returned 0.
- Direct extractor test: `Dailymotion.getUrl(...)` failed with Jackson `MismatchedInputException` — `subtitles.data` was an array in real response but extractor model expects `Map<String, SubtitleData>`.
- Therefore playback was not testable (no URL). This is an **extractor parsing compatibility bug/schema drift**, not sandbox/proxy/mpv failure.

## Recommendations

| Item | Class | Notes |
|---|---|---|
| Make Dailymotion subtitle parsing tolerant (array or map; ignore unknown shapes) | Worth adapting now | Small, evidence-backed; add focused unit test with array-shaped `subtitles.data`. |
| Audit other extractors for rigid subtitle/metadata schemas | Worth investigating | Same failure mode likely elsewhere. |
| Keep external mpv | Already implemented / keep | Matches Linux desktop + process isolation; simple. |
| Header/Referer forwarding to mpv | Worth investigating | We pass URL; verify `--http-header-fields`/`--referrer` mapping for links requiring headers. |
| Local stream proxy / DASH/HLS rewrite / decrypt | Separate milestone | Only if real providers need it; high complexity and security surface. |
| VLC/libVLC embedding | Not applicable now | Large dep/UI/runtime change; conflicts with “external mpv” constraint. |

## Playback evidence boundary

- “mpv launched” != “playback verified”. Need real extracted URL + mpv alive/progress + human A/V confirmation. None completed for Dailymotion due extractor failure.
