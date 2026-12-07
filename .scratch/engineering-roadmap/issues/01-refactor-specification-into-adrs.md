# 01 - Refactor DOC.md into structured ADRs

## Status

ready-for-human

## Claimed by

Current session ✓ Completed

## Results

Successfully created 11 Architecture Decision Records from DOC.md:

1. **ADR-0001** - Record Architecture Decisions (meta-ADR)
2. **ADR-0002** - Tech Stack Selection (Kotlin/JVM + Compose Multiplatform)
3. **ADR-0003** - UI Architecture (MVI pattern)
4. **ADR-0004** - Architectural Layers (4-layer structure)
5. **ADR-0005** - Plugin Compatibility (binary compatibility preserved)
6. **ADR-0006** - Media Playback Backend (proposed, needs investigation)
7. **ADR-0007** - Project Structure (follows DOC.md Section 6)
8. **ADR-0008** - Dependency Management (follow upstream)
9. **ADR-0009** - Testing Strategy (Kotlin/JUnit/Integration)
10. **ADR-0010** - CI/CD Setup (GitHub Actions)
11. **ADR-0011** - Packaging Strategy (AppImage/MSI)

All ADRs follow the MADR format with:
- Status (Accepted or Proposed)
- Context and rationale
- Decision
- Consequences
- References to DOC.md sections
- Links to related ADRs

## Type

task

## Blocked by

- ADR-0001 Record Architecture Decisions (exists)

## Description

Convert the comprehensive DOC.md specification (1774 lines) into structured ADRs. Each significant architectural decision should be in its own ADR with:

- Status (proposed, accepted, rejected, deprecated, superseded)
- Context and rationale
- Decision
- Consequences

## Acceptance Criteria

- [ ] DOC.md structure mapped to ADR numbers
- [ ] At least 10 ADRs created from DOC.md content
- [ ] ADR template applied consistently
- [ ] References to upstream project documented

## Detailed Steps

1. Read DOC.md Sections 1-7
2. Extract architecture decisions
3. Create ADR template for each:
   - ADR-0002: Tech stack (Kotlin/JVM chosen)
   - ADR-0003: UI framework (Compose Multiplatform)
   - ADR-0004: Migration approach (upstream-first)
   - ADR-0005: Plugin compatibility
   - ADR-0006: Media playback
   - ADR-0007: Dependency strategy
   - ADR-0008: Project structure
   - ADR-0009: Testing strategy
   - ADR-0010: CI/CD setup
   - ADR-0011: Packaging

## Comments

Reference: Section 3.1 of DOC.md for audit scope

Priority: High