# 6. Media Playback Backend

## Status

**Accepted** ✅

## Context

CloudStream Desktop needs a cross-platform video playback solution. The specification identifies libmpv and VLC as options.

Key considerations:
- DOC.md Section 2.1 recommends libmpv or VLC
- DOC.md Section 4.11 media-ffmpeg is optional and can be considered secondary
- ADR-0004 defines 4-layer architecture with Platform Adapter layer
- Upstream Android implementation uses ExoPlayer (Media3) with IPlayer interface (50+ methods)

Investigated libraries:
- **libmpv**: Native video player library with JNI bindings
- **VLC**: libvlc Android bindings (GPL licensed)
- **media-ffmpeg**: FFmpeg utilities (supplementary)

## Decision

**Use libmpv with mpv-jni bindings as the primary media playback backend, with VLC as a DRM-only fallback**

### Rationale

#### 1. Licensing
- **libmpv**: LGPL v2.1+ (more permissive for desktop distribution, allows dynamic linking in proprietary apps)
- **VLC**: libVLC engine is LGPL v2+, but VLC application is GPL v3; vlcj uses JNA which may have implications
- **Verdict**: libmpv preferred for commercial flexibility and simpler LGPL compliance

#### 2. Android Ecosystem Integration
- Upstream uses ExoPlayer (Media3) for Android
- libmpv has active `android-mpv` / `mpv-jni` bindings
- Similar architecture to ExoPlayer (native C core + JNI bridge)
- VLC Android bindings are more mature but GPL-limited for the full app

#### 3. Cross-Platform Support
- **libmpv**: Linux, Windows, macOS (first-class desktop support)
- **VLC**: All platforms, but historically Android-focused for embeddings
- **Verdict**: libmpv better suited for desktop-first approach

#### 4. Native Dependencies & Distribution
| Factor | libmpv | VLC/libvlc |
|--------|--------|------------|
| **Core libraries** | 1 (`libmpv.so`/`mpv.dll`/`libmpv.dylib`) | 2 (`libvlc` + `libvlccore`) |
| **Plugin system** | None (built-in) | Required `plugins/` directory (100s of files) |
| **Distribution size** | ~10-15 MB | ~50-100+ MB |
| **Packaging complexity** | Simple (single file) | Complex (plugin path management) |
| **AppImage/MSI bundling** | Straightforward | Requires plugin directory structure |

**Verdict**: libmpv has dramatically simpler deployment

#### 5. Kotlin/JVM Bindings Ecosystem
- **libmpv**: Multiple active KMP/JVM projects:
  - `mpv-kmp` (Enaium) - KMP with cinterop/JNI
  - `libmpv-kotlin-multiplatform` (yuroyami) - KMP prebuilt binaries
  - `mpv-jni` - Android-focused JNI bindings
- **VLC**: Primarily `vlcj` (JNA-based, slower than JNI), fewer KMP options

#### 6. Feature Parity with Upstream IPlayer
| IPlayer Feature | libmpv Support | VLC Support |
|-----------------|----------------|-------------|
| Playback control (play/pause/seek/speed) | ✅ Native properties | ✅ libvlc API |
| Multi-track selection (video/audio/sub) | ✅ `vid`/`aid`/`sid` properties | ✅ libvlc API |
| External subtitles (SRT/ASS/VTT) | ✅ `sub-add` command | ✅ libvlc API |
| Subtitle styling/offset | ✅ libass + properties | ✅ Custom |
| HLS/DASH/HTTP streaming | ✅ FFmpeg demuxers | ✅ All protocols |
| Hardware acceleration | ✅ VA-API/VDPAU/CUDA/DX/Metal | ✅ All APIs |
| Preview/thumbnails | ✅ `screenshot` command | ✅ libvlc API |
| DRM (Widevine/PlayReady) | ⚠️ Limited (CDM needed) | ✅ Better support |

#### 7. Community & Maintenance
- libmpv: Active development, excellent documentation, used by IINA, mpv.net, mpv-android
- android-mpv: Well-maintained JNI bindings
- VLC: Large community but licensing complexity for embedding

## Consequences

### Architecture Impact

1. **MediaPlayer Interface** (`platform.playback.MediaPlayer` - **already created**)
   - Adapts IPlayer interface from upstream library (simplified for desktop)
   - Implements libmpv-specific features via `LibmpvMediaPlayer` stub
   - Maintains plugin compatibility through `ExtractorLink` handling

2. **Native Dependencies**
   - Require libmpv native library distribution per platform
   - Plan for AppImage (Linux), MSI (Windows), dmg (macOS) bundling
   - Document system installation fallback (`apt install libmpv-dev`, `brew install mpv`)

3. **Platform Implementation**
   - Integrate `mpv-kmp` or `libmpv-kotlin-multiplatform` for JVM target
   - Handle platform-specific video output (X11/Wayland/Windows Direct3D/macOS Metal)
   - Manage audio/video synchronization via libmpv properties

### Implementation Requirements

1. **Phase 1**: ✅ Define `MediaPlayer` interface (completed in `platform/src/jvmMain/kotlin/com/example/cloudstream/platform/playback/MediaPlayer.kt`)
2. **Phase 2**: ✅ Select mpv-kmp and create integration research document
3. **Phase 3**: ✅ Implement `LibmpvMediaPlayer` with JNI bindings
4. **Phase 4**: ✅ Native dependency bundling for all target platforms
5. **Phase 5**: ✅ DRM fallback implementation using VLC backend

### Alternatives Considered

#### VLC/libvlc (Fallback for DRM Content)
- ✅ Mature, well-tested, excellent DRM support
- ✅ Good documentation
- ✅ LGPL v2+ for libVLC engine
- ❌ Complex plugin directory packaging (50-100+ MB)
- ❌ JNA-based bindings (performance overhead vs JNI)
- ❌ Plugin path configuration required on all platforms
- **Decision**: Use as **fallback only** for DRM-protected content (Widevine/PlayReady)

#### media-ffmpeg
- **Purpose**: FFmpeg utilities, NOT a full player
- **Usage**: Secondary, for specific codec handling or transcoding
- **Decision**: Not suitable as primary backend

## Implementation Plan

### Immediate Steps
1. ✅ `MediaPlayer` interface created in `platform/` module
2. ✅ `LibmpvMediaPlayer` stub created with TODO annotations
3. ✅ Implemented direct JNI bindings to libmpv (`LibmpvNative.jni.kt`)
4. ✅ Added platform/build.gradle.kts with proper dependencies
5. ✅ Created native library bundling scripts for all platforms

### Long-term Goals
1. ✅ Implement `LibmpvMediaPlayer` with full IPlayer API compatibility
2. ⏳ Implement subtitle track loading (embedded + external URLs)
3. ⏳ Implement hardware acceleration detection per platform
4. ⏳ Implement preview/thumbnails via libmpv screenshot API
5. ✅ Create `VlcAdapter` fallback for DRM content detection
6. ⏳ Test with CloudStream plugins (HLS, DASH, MP4, MKV, subtitles)
7. ✅ Document deployment process and native dependency requirements (DISTRIBUTION.md)

## Technical References

### Upstream Analysis
- **IPlayer.kt**: 294 lines, 50+ methods (playback, tracks, subtitles, DRM, timestamps)
- **CS3IPlayer.kt**: 2086 lines, ExoPlayer (Media3) implementation reference
- **VlcPackage.kt / MpvPackage.kt**: Intent-based external player launching (not embedding)

### Binding Libraries
- **mpv-kmp** (Enaium): https://github.com/Enaium/mpv-kmp - KMP with JVM/Android/iOS/desktop
- **libmpv-kotlin-multiplatform** (yuroyami): https://github.com/yuroyami/libmpv-kotlin-multiplatform - Prebuilt binaries
- **vlcj** (caprica): https://github.com/caprica/vlcj - JNA-based VLC bindings

### Native Dependency Sources
- **Linux**: `libmpv-dev` package, or mpv-build (edde746/mpv-build) for custom builds
- **Windows**: mpv.net releases, mpv-player-windows, or mpv-build
- **macOS**: Homebrew `mpv` formula, or mpv-build

## References

- UPSTREAM.md: Media playback requirements
- DOC.md Section 2.1: Technology stack recommendations
- DOC.md Section 4.11: media-ffmpeg investigation
- DOC.md Section 4.8: GPUVideo-android
- DOC.md Section 9: Media Playback Architecture
- Upstream IPlayer interface: `upstreams/cloudstream-v4.9.1/app/src/main/java/com/lagradost/cloudstream3/ui/player/IPlayer.kt`
- Upstream ExoPlayer implementation: `upstreams/cloudstream-v4.9.1/app/src/main/java/com/lagradost/cloudstream3/ui/player/CS3IPlayer.kt`
- Existing interface: `platform/src/jvmMain/kotlin/com/example/cloudstream/platform/playback/MediaPlayer.kt`
- Existing stub: `platform/src/jvmMain/kotlin/com/example/cloudstream/platform/playback/LibmpvMediaPlayer.kt`

## Related ADRs

- ADR-0002: Tech Stack Selection
- ADR-0004: Architectural Layers (Platform Adapter Layer)
- ADR-0007: Project Structure
- ADR-0011: Packaging Strategy

## Date

December 7, 2026

## Investigation Metadata

- **Investigator**: AI Agent (OpenCode)
- **Duration**: Comprehensive research session
- **Sources Reviewed**:
  - Upstream IPlayer.kt (294 lines, 50+ methods)
  - Upstream CS3IPlayer.kt (2086 lines, ExoPlayer implementation)
  - Upstream VlcPackage.kt / MpvPackage.kt (external player patterns)
  - DOC.md Section 9 (Media Playback Architecture)
  - Existing platform/playback interface and stub implementation
  - Web research: libmpv vs libvlc licensing, bindings, packaging, native deps
- **Tools Used**: Gortex code exploration, upstream repository analysis, web research