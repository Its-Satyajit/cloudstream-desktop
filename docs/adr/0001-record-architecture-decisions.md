# 1. Record Architecture Decisions

## Status

Accepted

## Context

CloudStream Desktop is a specification repository containing a comprehensive architecture document (DOC.md). The specification defines the project as a Kotlin/JVM + Compose Multiplatform desktop port of CloudStream, requiring careful architectural decision making to maintain upstream compatibility.

## Decision

We will record architecture decisions using Architecture Decision Records (ADRs) in the `docs/adr/` directory, following the MADR format.

## Consequences

- All significant architectural decisions will be documented
- Decision history is preserved for future reference
- Team members can review historical context when revisiting decisions
- Upstream changes can be evaluated against recorded ADRs

## Related Decisions

- ADR-0002 (Tech Stack Selection) - Kotlin/JVM chosen over Rust
- ADR-0003 (UI Architecture) - MVI pattern adopted from upstream
- ADR-0004 (Architectural Layers) - Four-layer architecture defined
- ADR-0005 (Plugin Compatibility) - Binary compatibility must be preserved
- ADR-0006 (Media Playback Backend) - Investigation pending
- ADR-0007 (Project Structure) - Follow DOC.md Section 6
- ADR-0008 (Dependency Management) - Follow upstream conventions
- ADR-0009 (Testing Strategy) - Kotlin/JUnit/Integration tests
- ADR-0010 (CI/CD Setup) - GitHub Actions
- ADR-0011 (Packaging Strategy) - AppImage/MSI for Linux/Windows