# CloudStream Desktop Glossary

Domain terms and concepts for the CloudStream Desktop project.

## Core Concepts

### CloudStream
An open-source media streaming application that supports various anime/manga streaming services through a plugin/extension ecosystem. Originally Android-based, being ported to desktop platforms.

### Extension
A user-installed module that provides content from a specific streaming service. Extensions are written by third parties and loaded dynamically at runtime.

### Plugin
The legacy term for what are now called extensions. Maintains backward compatibility considerations.

### Extractor
Code that parses video page HTML to extract the actual video source URL. This is service-specific logic that varies per extension.

## Architectural Roles

### Repository (in 3.x repo sense)
A GitHub organization or project that serves a specific purpose:
- `recloudstream/cloudstream` - Main application
- Extensions repository - Extension hosting
- Library - Plugin API

### Module
A code unit within a repository:
- `app` - Main application
- `library` - Plugin API
- `shared` - Cross-platform shared code
- `desktopApp` - Desktop-specific entry point

## Architecture Patterns

### Upstream-First
The desktop implementation should follow upstream architectural decisions closely, adopting changes from the main CloudStream project with minimal divergence.

### Adapter-Based Porting
Platform-specific functionality should be wrapped in adapters that isolate desktop-specific code from shared business logic.

### Multiplatform Kotlin
Kotlin Multiplatform (Kotlin/JVM + Compose Multiplatform) used for shared code with platform-specific UI presentations.

## Technology Stack

### Compose Multiplatform
Jetpack Compose for desktop UI, following upstream's move from MVVM to MVI architecture.

### NiceHttp
HTTP client library for networking, preferred where compatible with upstream.

### LibMPV or VLC
Media playback backend for cross-platform video rendering.

### UniFile
Filesystem abstraction for cross-platform file operations.

## Key Terms to Avoid

### Rust
Previously considered but rejected in favor of Kotlin/JVM for direct reuse of upstream business logic.

### MVVM
Upstream is moving toward MVI; use MVI for UI state management.

## Status Definitions (Triage Labels)

- **needs-triage**: Maintainer needs to evaluate this issue
- **needs-info**: Waiting on reporter for more information
- **ready-for-agent**: Fully specified, ready for an AFK agent
- **ready-for-human**: Requires human implementation
- **wontfix**: Will not be actioned

## ADR Status Labels

When documenting ADRs, use this convention:
- **Accepted**: Decision implemented and stable
- **Superseded**: Replaced by a later decision
- **Deprecated**: No longer recommended but not removed