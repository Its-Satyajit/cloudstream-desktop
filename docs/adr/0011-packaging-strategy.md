# 11. Packaging Strategy

## Status

Proposed

## Context

CloudStream Desktop needs to be distributed to end users on Linux and Windows. The packaging approach affects deployment, updates, and user experience.

## Decision

**TBD - Follow DOC.md Section 2.1 recommendations**

From SECTION 2.1 TECHNOLOGY STACK of DOC.md:

**Linux packaging:** AppImage, Flatpak and native packages
**Windows packaging:** MSI/EXE installer and portable distribution

## Consequences

### Linux Distribution Targets

**AppImage** (Recommended for simplicity):
- Single executable file
- No installation required
- Easy sharing/distribution
- Self-contained

**Flatpak** (Recommended for integration):
- Sandboxed application
- System integration
- Automatic updates via Flathub
- Dependency management

**Native packages** (Optional):
- .deb for Debian/Ubuntu
- .rpm for Fedora/RHEL
- .pacman for Arch
- Better system integration

### Windows Distribution Targets

**MSI/EXE Installer**:
- Traditional Windows installer
- Start menu integration
- Registry entries
- Upgrade support

**Portable Distribution**:
- ZIP file with executable
- No installation
- User-space only
- Manual updates

## Implementation Strategy

### Phase 1
- Focus on AppImage for Linux
- Focus on portable distribution for Windows

### Phase 2
- Add MSI installer for Windows
- Add .deb/.rpm packages for Linux

### Phase 3
- Flatpak manifest
- Native package maintenance

## References

- UPSTREAM.md: Packaging investigation
- DOC.md Section 2.1: Technology stack
- DOC.md Section 2.10: Platform-specific packaging options

## Related ADRs

- ADR-0004: Architectural Layers (affects native bindings)
- ADR-0006: Media Playback Backend (may affect packaging)