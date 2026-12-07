# 6. Media Playback Backend

## Status

Proposed

## Context

CloudStream Desktop needs a cross-platform video playback solution. The specification identifies libmpv and VLC as options. We need to decide on the playback backend before implementation.

## Decision

**TBD - Investigation required**

From SECTION 2.1 TECHNOLOGY STACK of DOC.md:
- **Recommended:** libmpv or VLC

From SECTION 4.11 media-ffmpeg (DOC.md Section 4.11):
- **Priority: Medium**
- Investigate its actual purpose, supported platforms, build process and current upstream usage
- Do not assume it is required if libmpv or VLC already provides the necessary playback functionality

## Consequences

### Investigation Required

We need to investigate:

1. **libmpv:**
   - Native compilation requirements on Linux and Windows
   - Packaging complexity
   - Performance characteristics
   - Active maintenance status

2. **VLC:**
   - Platform support
   - Licensing considerations
   - Integration complexity
   - Feature availability

3. **media-ffmpeg (alternative):**
   - Actual purpose and relationship to other options
   - Cross-platform support
   - Build requirements

### Platform Considerations

From Section 4.8 GPUVideo-android (DOC.md Section 4.8):
- Android-oriented
- Should not be assumed to work on desktop
- Compare responsibilities against selected desktop media-player backend

## References

- UPSTREAM.md: Media playback requirements
- DOC.md Section 2.1: Technology stack recommendations
- DOC.md Section 4.11: media-ffmpeg investigation
- DOC.md Section 4.8: GPUVideo-android

## Related ADRs

- ADR-0002: Tech Stack Selection
- ADR-0004: Architectural Layers (Platform Adapter Layer)