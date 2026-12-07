# CloudStream Desktop

A desktop application for streaming content, built with Kotlin Multiplatform and Compose Multiplatform.

## Overview

This is a specification and implementation repository for porting the CloudStream Android application to Linux and Windows desktop platforms.

## Architecture

The project follows a 4-layer architecture:

1. **Upstream Layer** - Plugin API, shared business logic, networking (from upstream CloudStream)
2. **Desktop Application Layer** - Window management, navigation, menus, settings
3. **Platform Adapter Layer** - Filesystem, downloads, notifications, media playback
4. **Runtime Layer** - Plugin discovery, loading, lifecycle management

## Project Structure

```text
cloudstream-desktop/
├── app/                    # Main application entry point
│   └── src/
│       ├── commonMain/     # Shared application code
│       ├── jvmMain/        # JVM-specific implementation
│       └── jvmTest/        # JVM tests
│
├── library/                # Plugin API (upstream-compatible)
│   └── src/
│
├── shared/                 # Cross-platform business logic
│   └── src/
│
├── desktopApp/             # Desktop-specific implementation
│   └── src/
│
├── platform/               # Platform adapters
│   ├── api/               # Platform abstraction interfaces
│   ├── linux/             # Linux implementations
│   └── windows/           # Windows implementations
│
├── runtime/                # Extension runtime
│
└── docs/
    ├── adr/               # Architecture Decision Records
    └── agents/            # Agent configuration
```

## Technology Stack

| Component | Technology |
|------------|------------|
| Language | Kotlin/JVM |
| UI | Compose Multiplatform |
| Build | Gradle Kotlin DSL |
| Networking | NiceHttp (upstream) |
| Database | SQLite (upstream) |
| Media Playback | libmpv or VLC |
| Testing | JUnit 5, Kotlin Test |
| CI/CD | GitHub Actions |

## Getting Started

### Prerequisites

- JDK 11 or higher
- Gradle 8.x (or Gradle Wrapper)
- Kotlin 2.0.x

### Build

```bash
./gradlew build
```

### Test

```bash
./gradlew test
```

### Run

```bash
./gradlew :desktopApp:run
```

## Documentation

- **DOC.md** - Full architecture specification (1774 lines)
- **GLOSSARY.md** - Domain terminology
- **docs/adr/** - Architecture Decision Records
- **docs/agents/** - Agent configuration

## ADRs

See `docs/adr/` for documented architecture decisions:

- ADR-0001: Record Architecture Decisions
- ADR-0002: Tech Stack Selection
- ADR-0003: UI Architecture Selection
- ADR-0004: Architectural Layers
- ADR-0005: Plugin Compatibility
- ADR-0006: Media Playback Backend (proposed)
- ADR-0007: Project Structure
- ADR-0008: Dependency Management
- ADR-0009: Testing Strategy
- ADR-0010: CI/CD Setup
- ADR-0011: Packaging Strategy

## Roadmap

See `.scratch/engineering-roadmap/map.md` for current work items.

## Upstream Compatibility

This project is built to maintain compatibility with:
- Official CloudStream repository: https://github.com/recloudstream/cloudstream
- Plugin ecosystem
- Extension format

## License

See LICENSE file for details.

---

*This project follows Matt Pocock's engineering pipeline: triage → to-spec → to-tickets → implementation*