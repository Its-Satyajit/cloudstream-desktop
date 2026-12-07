# CloudStream Desktop Distribution Guide

This document describes how to build and package CloudStream Desktop for distribution.

## Prerequisites

### All Platforms
- Java 11 or later
- Kotlin 2.0+
- Gradle 8.5+

### Linux
- libmpv-dev: `sudo apt install libmpv-dev` (Debian/Ubuntu)
- libgl1-mesa-dev: `sudo apt install libgl1-mesa-dev`
- Build tools: `sudo apt install build-essential`

### Windows
- Java JDK 11+
- mpv.dll (bundled or system installation)
- PowerShell 5.1+

### macOS
- Homebrew (recommended): `/bin/bash -c "$(curl -fsSL https://raw.githubusercontent.com/Homebrew/install/HEAD/install.sh)"`
- mpv: `brew install mpv`
- Xcode Command Line Tools: `xcode-select --install`

## Building

### Development Build
```bash
# Clone and build
git clone https://github.com/Its-Satyajit/cloudstream-desktop.git
cd cloudstream-desktop
./gradlew build
```

### Production Build
```bash
# Build JAR
./gradlew :desktopApp:installDist

# JAR location: desktopApp/build/install/desktopApp/bin/
```

## Distribution Packages

### Linux (AppImage)
```bash
# Install dependencies
./.scratch/engineering-roadmap/install-libmpv.sh

# Build
./gradlew :desktopApp:installDist

# Bundle libmpv
./.scratch/engineering-roadmap/bundle-libmpv-linux.sh

# Create AppImage
cd build/appimage
appimagetool AppDir
```

### Windows (ZIP + Installer)
```powershell
# Install libmpv
# Download mpv from: https://mpv.io/installation/

# Build
./gradlew :desktopApp:installDist

# Bundle
cd .scratch\engineering-roadmap
.\bundle-libmpv-windows.ps1

# Create installer (requires NSIS)
makensis build\windows\installer.iss
```

### macOS (App Bundle)
```bash
# Install dependencies
brew install mpv

# Build
./gradlew :desktopApp:installDist

# Bundle
./.scratch/engineering-roadmap/bundle-libmpv-macos.sh

# Code sign (optional, for distribution)
codesign --deep --force --verify --verbose \
    --sign "Developer ID Application: Your Name" \
    build/macos/CloudStream\ Desktop.app
```

## Distribution Methods

### GitHub Releases
1. Tag the release: `git tag v1.0.0 && git push --tags`
2. Build all packages
3. Upload to GitHub Releases page
4. Update README with download links

### Direct Download
1. Host packages on your server
2. Update website with download links
3. Consider adding checksum verification

## Release Checklist

- [ ] Version number updated in build.gradle.kts
- [ ] ADR-0006 Media Playback decisions documented
- [ ] All unit tests pass: `./gradlew test`
- [ ] Native dependencies bundled correctly
- [ ] Distribution packages created
- [ ] Checksums generated (SHA256)
- [ ] Release notes written
- [ ] GitHub release created
- [ ] Website updated with download links

## Troubleshooting

### libmpv not found
- **Linux**: Install libmpv-dev via package manager
- **Windows**: Ensure mpv.dll is in the same directory or PATH
- **macOS**: Install mpv via Homebrew

### NoClassDefFoundError: org/mediaextractor
- Ensure all upstream dependencies are properly shaded
- Check library/ module for missing classes

### Native library load failures
- Verify architecture matches (x86_64)
- Check LD_LIBRARY_PATH (Linux) or DYLD_LIBRARY_PATH (macOS)
- Ensure mpv.dll is not blocked by antivirus (Windows)

## Future Improvements

### Phase 5: Automated Build Pipeline
- GitHub Actions for CI/CD
- Automatic release creation
- Multi-platform matrix builds

### Phase 6: Automatic Updates
- Sparkle framework (macOS)
- Squirrel.Windows (Windows)
- AppImage update support (Linux)

## References

- libmpv documentation: https://mpv.io/manual/master/
- mpv-kmp bindings: https://github.com/Enaium/mpv-kmp
- Compose Multiplatform: https://github.com/JetBrains/compose-multiplatform
- ADR-0006: Media Playback Backend Decision