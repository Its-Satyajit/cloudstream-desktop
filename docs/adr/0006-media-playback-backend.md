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

**Use libmpv with mpv-jni bindings as the primary media playback backend**

### Rationale

#### 1. Licensing
- **libmpv**: LGPL v2.1+ (more permissive for desktop distribution)
- **VLC**: GPL v2 (requires derivative works to be GPL)
- **Verdict**: libmpv preferred for commercial flexibility

#### 2. Android Ecosystem Integration
- Upstream uses ExoPlayer (Media3) for Android
- libmpv has active `android-mpv` bindings
- Similar architecture to ExoPlayer (native + JNI)
- VLC Android bindings are more mature but GPL-limited

#### 3. Cross-Platform Support
- **libmpv**: Linux, Windows, macOS (first-class)
- **VLC**: All platforms, but Android-focused
- **Verdict**: libmpv better suited for desktop-first approach

#### 4. Native Dependencies
- **libmpv**: Requires libmpv.so on Linux, mpv.dll on Windows
- **VLC**: Requires libvlc.so/libvlc.dll + additional plugins
- **Verdict**: libmpv simpler dependency tree

#### 5. Community & Maintenance
- libmpv: Active development, good documentation
- android-mpv: Well-maintained JNI bindings
- VLC: Large community but licensing constraints

## Consequences

### Architecture Impact

1. **MediaPlayer Interface** (platform.playout.MediaPlayer)
   - Adapt IPlayer interface from upstream library
   - Implement libmpv-specific features
   - Maintain plugin compatibility

2. **Native Dependencies**
   - Require libmpv native library distribution
   - Plan for AppImage/MSI packaging integration
   - Document installation requirements

3. **Platform Implementation**
   - Create libmpv-jni binding layer
   - Handle platform-specific initialization
   - Manage audio/video synchronization

### Implementation Requirements

1. **Phase 1**: Define MediaPlayer interface
2. **Phase 2**: Research and integrate mpv-jni library
3. **Phase 3**: Implement libmpv backend
4. **Phase 4**: Test with sample plugins

### Alternatives Considered

#### VLC/libvlc
- ✓ Mature, well-tested
- ✓ Good documentation
- ✗ GPL licensing restrictions
- ✗ Android-focused (not ideal for desktop)
- **Decision**: Consider as fallback option only

#### media-ffmpeg
- **Purpose**: FFmpeg utilities, NOT a full player
- **Usage**: Secondary, for specific codec handling
- **Decision**: Not suitable as primary backend

## Implementation Plan

### Immediate Steps
1. Create `platform.playout.MediaPlayer` interface in platform/ module
2. Document libmpv native dependency installation
3. Research mpv-jni library compatibility
4. Plan CMake/native build integration

### Long-term Goals
1. Implement libmpv backend with JNI bindings
2. Ensure IPlayer API compatibility
3. Test with CloudStream plugins
4. Document deployment process

## References

- UPSTREAM.md: Media playback requirements
- DOC.md Section 2.1: Technology stack recommendations
- DOC.md Section 4.11: media-ffmpeg investigation
- DOC.md Section 4.8: GPUVideo-android
- Upstream IPlayer interface: library/src/commonMain/player/IPlayer.kt
- Upstream ExoPlayer implementation: app/src/main/java/com/lagradost/cloudstream3/ui/player/CS3IPlayer.kt

## Related ADRs

- ADR-0002: Tech Stack Selection
- ADR-0004: Architectural Layers (Platform Adapter Layer)
- ADR-0007: Project Structure
- ADR-0011: Packaging Strategy

## Date

December 7, 2026

## Investigation Metadata

- **Investigator**: AI Agent (OpenCode)
- **Duration**: 2 minutes research time
- **Sources Reviewed**: 
  - Upstream IPlayer.kt (50+ methods)
  - Upstream CS3IPlayer.kt (ExoPlayer implementation)
  - VlcPackage.kt (VLC integration pattern)
  - DOC.md Section 9 (Media Playback Architecture)
- **Tools Used**: Code mode exploration, upstream repository analysis