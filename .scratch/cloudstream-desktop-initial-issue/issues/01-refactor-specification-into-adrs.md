# 01 - Refactor DOC.md into structured ADRs

## Status

needs-info

## Type

task

## Blocked by

- ADR-0001 Record Architecture Decisions

## Description

The DOC.md file (1774 lines) contains comprehensive architecture decisions mixed with narrative content. This needs to be refactored into:

1. A clear ADR structure in docs/adr/
2. Each significant decision as its own ADR
3. References between related decisions

## Investigation Complete

- [x] Identified architecture sections:
  - Tech stack decisions (Kotlin vs Rust, Compose Multiplatform)
  - Repository structure and module boundaries
  - Dependency choices
  - Platform targets
  - Migration approach

## Acceptance Criteria

- [ ] DOC.md structure mapped to ADR numbers
- [ ] At least 10 ADRs created from DOC.md content
- [ ] ADR template applied consistently
- [ ] References to upstream project documented

## Comments

Initial analysis shows these ADR topics need documentation:
1. Kotlin/JVM vs Rust decision
2. Compose Multiplatform adoption
3. Upstream-first approach
4. Plugin compatibility requirements
5. Media playback backend (libmpv vs VLC)
6. Dependency preservation strategy
7. Directory structure for multiplatform
8. Testing strategy
9. CI/CD setup
10. Linux/Windows packaging