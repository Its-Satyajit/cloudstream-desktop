# CloudStream Desktop - Engineering Roadmap

## Status

ready-for-human

## Overview

Create an engineering roadmap for the CloudStream Desktop port by converting the comprehensive DOC.md specification (1774 lines) into actionable ADRs and implementation tickets.

## Work Completed ✓

- [x] REFACTOR: Converted DOC.md into 11 structured ADRs
- [ ] INITIALIZE: Project structure setup (PENDING)
- [ ] AUDIT: Upstream repository analysis (PENDING)

## ADRs Created ✓

## Context

CloudStream Desktop is a specification repository containing:
- Full architecture specification in DOC.md
- Target: Linux and Windows desktop applications
- Tech stack: Kotlin/JVM, Compose Multiplatform, Gradle Kotlin DSL
- Approach: Upstream-first, adapter-based porting

## Key Document Sections in DOC.md

1. Project Vision and Philosophy (Section 1)
2. Technology Stack (Section 2)
3. CloudStream Ecosystem Understanding (Section 3)
4. Technical Dependencies (Section 4)
5. Proposed Desktop Architecture (Section 5)
6. Proposed Project Structure (Section 6)
7. Implementation approach (Section 8+)

## Required ADRs from DOC.md

1. ADR-0002 - Kotlin/JVM vs Rust decision
2. ADR-0003 - Compose Multiplatform adoption
3. ADR-0004 - Upstream-first approach
4. ADR-0005 - Plugin API compatibility
5. ADR-0006 - Media playback backend (libmpv vs VLC)
6. ADR-0007 - Dependency preservation strategy
7. ADR-0008 - Directory structure for multiplatform
8. ADR-0009 - Testing strategy
9. ADR-0010 - CI/CD setup
10. ADR-0011 - Linux/Windows packaging

## Work Items

- [ ] Refactor DOC.md into structured ADRs
- [ ] Analyze dependencies (NiceHttp, anime-db, libass, etc.)
- [ ] Set up initial project structure
- [ ] Plan incremental port approach

## References

- Main spec: DOC.md
- Upstream project: https://github.com/recloudstream/cloudstream
- Target platforms: Linux, Windows