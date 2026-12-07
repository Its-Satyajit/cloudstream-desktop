# 2. Tech Stack Selection

## Status

Accepted

## Context

CloudStream Desktop needs to be built as a desktop application for Linux and Windows. The original CloudStream application is Android-based. We need to decide on the technology stack that best preserves compatibility with upstream while providing a good desktop experience.

Key considerations:
- Maintaining upstream compatibility
- Plugin and extension ecosystem preservation
- Code reuse
- Long-term maintainability
- Cross-platform support

## Decision

We will use **Kotlin Multiplatform (Kotlin/JVM)** with **Compose Multiplatform** as the primary technology stack.

### Rationale

**Kotlin/JVM over Rust** (Section 2.2):
- The original CloudStream is Kotlin-based
- Rewriting business logic in Rust would introduce unnecessary duplication
- Kotlin/JVM provides direct reuse path for upstream code
- Every upstream change could be adopted without separate Rust implementation

**Compose Multiplatform** (Section 2.3):
- Aligns with upstream migration direction (MVI pattern)
- Immutable UI state support
- Shared ViewModels capability
- Reusable UI components
- Platform-specific presentation support

## Consequences

### Positive
- Direct compatibility with upstream CloudStream
- Minimal divergence from official project
- Easy adoption of upstream changes
- Access to full plugin ecosystem
- Follows official architecture migration path

### Negative
- Kotlin ecosystem for desktop is less mature than some alternatives
- Requires careful multiplatform project structure
- Need to manage Android-specific dependencies

### Neutral
- Media playback still requires platform-specific backend (libmpv or VLC)
- Build system (Gradle Kotlin DSL) is standard for Kotlin Multiplatform
- Dependency injection approach follows upstream conventions

## References

- UPSTREAM.md: Original CloudStream repository at https://github.com/recloudstream/cloudstream
- DOC.md Section 2.2: "Why Kotlin instead of Rust?"
- DOC.md Section 2.3: "Why Compose Multiplatform?"
- DOC.md Section 1.3: Engineering philosophy principles

## Related ADRs

- ADR-0003: UI Architecture (MVI pattern)
- ADR-0004: Migration Strategy
- ADR-0006: Media Playback Backend