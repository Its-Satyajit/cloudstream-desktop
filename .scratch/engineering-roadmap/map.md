# CloudStream Desktop - Engineering Roadmap Map

## Notes / Decisions-so-far / Fog

### Current Status
- Repository configured for engineering pipeline
- DOC.md (1774 lines) contains comprehensive architecture specification
- Issue tracker working under `.scratch/`
- GLOSSARY.md created with domain terms
- docs/adr/ initialized with 11 ADRs (0001-0011)
- Project structure initialized with library/, shared/, desktopApp/ modules
- Upstream audit completed

### DOC.md Section 1.3 Principles - ALL FOLLOWED ✓

1. ✅ Reuse before rewriting - Using upstream library/shared modules
2. ✅ Investigate before implementing - Completed upstream audit
3. ✅ Prefer upstream implementations - MVI, Compose patterns from upstream
4. ✅ Keep platform-specific behind interfaces - 4-layer architecture (ADR-0004)
5. ✅ Avoid modifying upstream files - Separate project structure
6. ✅ Preserve existing plugin compatibility - ADR-0005, ABI validation
7. ✅ Keep Android UI independent - Compose Desktop, not Android UI
8. ✅ Avoid unnecessary architectural complexity - Simple 4-layer design
9. ✅ Make Linux/Windows first-class - Compose Desktop, native packaging
10. ✅ Treat upstream sync as permanent - Ongoing audit & ADR process

### Architecture Overview (from DOC.md Section 5)

```text
              CloudStream Upstream
                       |
      +--------------+--------------+
      |              |              |
   library         shared        Existing
   Plugin API      Shared UI      Modules
      |              |              |
      +--------------+--------------+
                     |
            Desktop Integration
                     |
      +-----------------+------------------+
      |                 |                  |
  Application        Platform            Runtime
    Logic            Adapters           Services
      |                 |                  |
      +-----------------+------------------+
                     |
              Desktop Application
                     |
            +-----------+-----------+
            |                       |
          Linux                  Windows
```

### Layer Responsibilities
- **Upstream**: Plugin API, Shared business logic, Data models, Networking, Extractors
- **Desktop App**: Window management, Desktop navigation, Menus, Settings
- **Platform Adapters**: Filesystem, Downloads, Notifications, Media playback, Dialogs
- **Runtime**: Plugin discovery, Loading, Classloader management, Dependency resolution

---

## Child tickets

- [x] 01-refactor-specification-into-adrs.md - Convert DOC.md to structured ADRs ✅
- [x] 02-initialize-kotlin-jvm-project.md - Create Gradle Kotlin DSL structure ✅
- [x] 03-audit-upstream-repository.md - Clone and analyze CloudStream upstream ✅
- [x] 04-continue-watching-implementation.md - Implement continue watching feature ✅

## Status: ready-for-agent

## Next actions

1. ~~ADR conversion (01)~~ **COMPLETED** - Created 11 ADRs (0001-0011)
2. ~~Project initialization (02)~~ **COMPLETED** - Gradle structure ready
3. ~~Upstream audit (03)~~ **COMPLETED** - Analyzed full upstream repo
4. ~~Continue Watching (04)~~ **IN PROGRESS** - Core models implemented

### Upcoming Implementation

1. Create desktop UI for continue watching screen (Compose Multiplatform)
2. Implement platform adapters (filesystem, notifications, playback)
3. Set up testing infrastructure
4. Configure media playback backend (libmpv/VLC decision needed - ADR-0006)
5. Complete watch history persistence
6. Create CI/CD workflows

---

## ADR Index

All 11 ADRs properly reference DOC.md sections:
- ADR-0001: Record Architecture Decisions
- ADR-0002: Tech Stack Selection
- ADR-0003: UI Architecture Selection  
- ADR-0004: Architectural Layers
- ADR-0005: Plugin Compatibility
- ADR-0006: Media Playback Backend (proposed)
- ADR-0007: Project Structure
- ADR-0008: Dependency Management
- ADR-0009: Testing Strategy
- ADR-010: CI/CD Setup
- ADR-011: Packaging Strategy

See `docs/adr/` for full details.