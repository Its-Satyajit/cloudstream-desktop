# 4. Architectural Layers

## Status

Accepted

## Context

CloudStream Desktop needs a clear architectural structure that separates concerns while maintaining compatibility with the upstream project. We need defined layers that isolate platform-specific functionality from shared business logic.

## Decision

We will organize the codebase into **four distinct architectural layers**:

### A. Upstream Layer
Contains functionality reused from the official project:
- Plugin API
- Shared business logic
- Data models
- Existing repositories
- Networking
- Extractor functionality
- Shared UI components

Goal: Keep this layer as close to upstream as possible.

### B. Desktop Application Layer
Contains desktop-specific application functionality:
- Window management
- Desktop navigation
- Menus
- Keyboard shortcuts
- Desktop-oriented screens
- Application lifecycle
- Desktop settings presentation

### C. Platform Adapter Layer
Provides operating-system-specific implementations:
- Filesystem
- Downloads
- Notifications
- Media playback (libmpv or VLC)
- Native dialogs
- Process management
- Application data directories

### D. Runtime Layer
Provides infrastructure to execute CloudStream extensions:
- Plugin discovery
- Plugin loading
- Classloader management
- Plugin dependency resolution
- Plugin lifecycle
- Compatibility checks
- Error isolation

Critical: The runtime must preserve existing plugin APIs wherever possible.

## Consequences

### Positive
- Clear separation of concerns
- Platform adapters can be swapped
- Desktop layer handles OS-specific UX
- Runtime isolates extension loading
- Upstream layer maximizes code reuse

### Negative
- More complex than flat structure
- Need to manage layer boundaries carefully
- Potential over-engineering

### Neutral
- Layers map to Gradle modules
- Cross-layer dependencies need careful management

## References

- DOC.md Section 5.2: Layer responsibilities
- DOC.md Section 5.1: Architecture overview diagram
- DOC.md Section 3.4: Desktop application starter

## Related ADRs

- ADR-0002: Tech Stack Selection
- ADR-0005: Plugin Compatibility
- ADR-0008: Project Structure