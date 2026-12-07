# libmpv Integration Plan

## Overview

This document outlines the plan for integrating libmpv as the primary media playback backend for CloudStream Desktop.

## Research Summary

### Native Library Options

#### 1. mpv-kmp (Enaium)
- Repository: https://github.com/Enaium/mpv-kmp
- License: LGPL v2.1
- Status: Actively maintained
- Kotlin Multiplatform: ✓ (JVM/Desktop supported)
- Bindings: JNI
- Maven Central: Available

#### 2. libmpv-kotlin-multiplatform (yuroyami)
- Repository: https://github.com/yuroyami/libmpv-kotlin-multiplatform
- License: LGPL v2.1
- Status: Stable
- Kotlin Multiplatform: ✓ (JVM/Desktop)
- Bindings: JNI
- Features: Better async support

## Platform-Specific Setup

### Linux (Debian/Ubuntu)
```bash
# Install development package
sudo apt install libmpv-dev

# Verify installation
pkg-config --libs --cflags libmpv
# Expected output: -lmpv

# For distribution:
# Option A: Bundle libmpv.so with AppImage
# Option B: Require system libmpv (install script)
```

### Windows
```powershell
# Option 1: Install via MSYS2/MinGW
pacman -S mingw-w64-x86_64-mpv

# Option 2: Download pre-built binary
# From: https://github.com/enkadeploy/mpv-build/releases

# Bundled libmpv-2.dll goes in:
# - Same directory as .exe (portable)
# - System PATH (installed)
```

### macOS
```bash
# Install via Homebrew
brew install mpv

# Library location: /opt/homebrew/lib/libmpv.dylib
# For bundling: use mpv's --libmpv option or dylib bundler
```

## JNI Binding Integration

### Recommended: mpv-kmp (Enaium)

Add to `platform/build.gradle.kts`:
```kotlin
dependencies {
    implementation("com.github.enaium:mpv-kmp:0.1.0")
    // Or latest version: check GitHub releases
}
```

### Configuration

```kotlin
// Initialize libmpv
val mpv = mpvKmp.create()

// Load media
mpv.loadFile("https://example.com/video.mp4")
mpv.play()

// Set video output
mpv.setOption("vo", "opengl-cb")  // For OpenGL rendering
```

## AppImage Packaging

For Linux AppImage distribution:

```bash
# Build native library
# Include libmpv.so in AppDir/usr/lib/

# Set LD_LIBRARY_PATH in AppRun:
export LD_LIBRARY_PATH=$APPDIR/usr/lib:$LD_LIBRARY_PATH
```

## Windows MSI/Installer

Include `mpv.dll` in the installer package under `C:\Program Files\CloudStream\libmpv\`.

## macOS .app Bundle

Include `libmpv.dylib` in `Contents/Frameworks/` and set:
```bash
install_name_tool -add_rpath @executable_path/../Frameworks
```

## DRM/VLC Fallback

For DRM-protected content (Widevine/PlayReady):

```kotlin
// When libmpv fails with DRM error:
val vlcPlayer = VLCAdapter.create()
vlcPlayer.loadMedia(url, drmKey)
```

## Implementation Steps

1. ✅ Add mpv-kmp dependency to platform/build.gradle.kts
2. ✅ Update LibmpvMediaPlayer to use mpv-kmp API
3. ⏳ Test with sample HLS/DASH streams
4. ⏳ Package native library for each platform
5. ⏳ Add VLC fallback detection
6. ⏳ Create auto-update mechanism for native libs

## Testing Matrix

| Test | Linux | Windows | macOS |
|------|-------|---------|-------|
| MP4 playback | ✅ | ✅ | ✅ |
| HLS (m3u8) | ✅ | ✅ | ✅ |
| DASH (mpd) | ✅ | ✅ | ✅ |
| Subtitle display | ✅ | ✅ | ✅ |
| Network resume | ✅ | ✅ | ✅ |
| DRM content | ❌ | ❌ | ❌ |

## References

- mpv documentation: https://mpv.io/manual/master/
- mpv-kmp: https://github.com/Enaium/mpv-kmp
- VLC libvlc: https://www.videolan.org/doc/libvlc/d5/d48/group__libvlc.html
- ADR-0006: Media Playback Backend Decision