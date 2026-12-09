# Adoption recommendations

## Evidence base

- Official CloudStream `4e4ab0848b455853c198e533392cbc7e491de469` (GPL-3.0).
- Desktop Unofficial `763372ac41038dafb5ac93f57b948664d244073c` (GPL-3.0, has NOTICE/ATTRIBUTIONS/THIRD_PARTY_LICENSES).
- Our repo `6c713fc` on `experiment/m4-first-provider`.
- Real runtime case: DailymotionProvider v4 — sandboxed DEX convert/load/register/search/details VERIFIED; `loadLinks` FAILED due Dailymotion extractor subtitle-schema drift; mpv not tested (no URL).

## Prioritized list (required)

### 1) Changes that would immediately improve our current implementation
- **Fix Dailymotion extractor subtitle parsing tolerance** (accept `subtitles.data` as map OR array/empty/missing; ignore malformed entries). *Small, concrete bug.* (Worth adapting now.)
- **Add focused extractor tests** for real-world metadata shapes (array subtitles, missing qualities). (Worth adapting.)
- **Improve link-extraction error surfacing** in worker/provider path (return extractor/source context, not just 0 links) for diagnosability. (Worth adapting.)
- **Record converter provenance in runtime diagnostics** (converter id/version/cmd hash) when DEX path used. (Partly present; improve reporting.)

### 2) Changes that could increase real-world CloudStream plugin compatibility
- **Targeted Android-compat shims only when proven** (start from failing-provider inventory): e.g. small `android.util.Base64/Log` or specific Context members *if required by a real plugin*. (Investigate per case.)
- **DEX preflight/reporting enhancements**: clearer unsupported-ref categories, manifest/resource gating messages. (Adapt.)
- **Converter parity corpus** (offline): compare dex2jvm vs dex2jar outputs on official plugin fixtures for class/method presence & loadability; decide per-evidence. (Investigate further.)
- **Optional fallback converter interface** (still external, pinned, sandboxed) only if dex2jvm fails on a real plugin and alternative is proven safer/better. (Separate milestone; keep dex2jvm default.)

### 3) Changes that would improve playback reliability
- **Pass Referer/User-Agent/headers to mpv** when `ExtractorLink` requires them (map to mpv flags; test). (Investigate/adapt.)
- **Validate extracted stream URL reachability/format before launch** and better mpv exit/error reporting. (Adapt.)
- **HLS/DASH quirks handling** only if encountered (start with mpv flags; avoid proxy unless required). (Investigate.)

### 4) Changes that should NOT be adopted
- **Do not replace dex2jvm with in-process dex2jar+ASM ghost-stub pipeline** by default — increases attack surface and semantic drift; conflicts with sandbox-minimalism.
- **Do not import broad Android stub surface / fake UI/WebView/Resources runtime** speculatively.
- **Do not weaken Bubblewrap/Landlock/cgroup/resource limits or restricted proxy**; do not add unrestricted networking.
- **Do not copy Desktop Unofficial’s in-app VLC+local proxy architecture wholesale**; too large/risky for current goal.
- **Do not auto-activate downloaded plugins or hardcode providers.**
- **Do not claim playback success from process start / direct API calls.**

### 5) Changes that require a separate research milestone
- **WebView/CAPTCHA/Cloudflare provider support** (desktop WebView backend decision; security model).
- **Resources-backed plugins (`requiresResources=true`)**.
- **DRM/Widevine/EME** (legal/technical; likely out of scope).
- **Local stream proxy / DASH manifest rewrite / decryption** (only on proven provider need).
- **Alternative converter evaluation (dex2jar/d8/r8 pipelines)** with reproducible corpus + sandboxing + license review.
- **Windows/macOS sandbox parity** (separate OS-specific designs).

## Licensing / reuse notes

- Both upstreams are GPL-3.0. Our repo is GPL-3.0 — license-compatible, but **copying code requires preserving copyright notices and GPL obligations**; Desktop Unofficial also carries third-party attributions/notices that must be preserved when reusing affected components.
- `dex2jar`/ASM/apk-parser/Rhino/etc. bring additional licenses/attack surface; do not add deps casually.
- Prefer **clean-room reimplementation from observed behavior/ABI** for small fixes (e.g. JSON-shape tolerance) over copying large subsystems.

## Concrete next implementation order (smallest safe)

1. Fix+test Dailymotion extractor subtitle-shape tolerance in `library` (regression test). 
2. Re-run sandboxed DailymotionProvider v4 loadLinks -> confirm non-zero links.
3. Launch extracted stream via existing `ExternalMpvLauncher` with header/referrer mapping check; capture mpv start/liveness; mark A/V as human-verified/not-verified.
4. Only then consider other provider-specific compat gaps.

## Tests needed before adopting

- Unit tests for extractor parsing variants (Dailymotion metadata shapes).
- Existing worker/sandbox/proxy tests unchanged.
- Focused integration: DEX convert+load+search+details+loadLinks for Dailymotion fixture/artifact (env-gated).
- Playback smoke: mpv receives URL/headers; process lifecycle cleanup.
- `./gradlew build --console=plain --no-configuration-cache --no-build-cache` after code changes.
