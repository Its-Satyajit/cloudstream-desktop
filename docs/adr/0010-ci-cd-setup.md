# 10. CI/CD Setup

## Status

Proposed

## Context

CloudStream Desktop needs automated build, test, and deployment pipelines to support cross-platform releases and maintain code quality.

## Decision

**TBD - Follow DOC.md Section 2.1 recommendations**

From SECTION 2.1 TECHNOLOGY STACK of DOC.md:

**CI/CD:** GitHub Actions

## Consequences

### Recommended Pipeline Stages

1. **Build**
   - Multiplatform build (Linux + Windows)
   - Gradle build cache
   - Dependency verification

2. **Test**
   - Unit tests
   - Integration tests
   - Lint/Static analysis (Ktlint, Detekt)

3. **Compatibility**
   - ABI compatibility check
   - Plugin compatibility verification
   - Runtime compatibility tests

4. **Package**
   - AppImage for Linux
   - Flatpak manifest
   - MSI/EXE for Windows
   - Portable distribution

5. **Release**
   - GitHub releases
   - Automatic version bumping
   - Binary signatures

### GitHub Actions Configuration

Following DOC.md Section 2.1:
- Matrix builds for Linux (Ubuntu) and Windows
- Gradle caching for faster builds
- Test reporting to GitHub
- Artifact storage

## Implementation Phases

1. **Phase 1**: Basic CI on push/PR (build + test)
2. **Phase 2**: Packaging pipeline
3. **Phase 3**: Release automation
4. **Phase 4**: Multi-architecture support

## References

- UPSTREAM.md: CI/CD recommendations
- DOC.md Section 2.1: Technology stack
- DOC.md Section 2.10: Linux/Windows packaging

## Related ADRs

- ADR-0007: Project Structure (affects build configuration)
- ADR-0011: Packaging Strategy