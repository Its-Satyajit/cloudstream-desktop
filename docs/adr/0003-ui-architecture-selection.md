# 3. UI Architecture Selection

## Status

Accepted

## Context

CloudStream Desktop needs a UI architecture that works well on desktop platforms while maintaining compatibility with the upstream Android application. The upstream project is migrating from MVVM to MVI (Model-View-Intent) pattern.

## Decision

We will adopt the **MVI (Model-View-Intent) architecture pattern** for the desktop UI, following upstream's direction.

### Rationale

From Section 2.3 of DOC.md:
- Upstream is moving toward MVI instead of older MVVM design
- MVI provides immutable UI state
- Shared ViewModels capability
- Reusable UI components
- Platform-specific presentation support

## Consequences

### Positive
- Aligns with upstream migration path
- Immutable state reduces UI bugs
- Better testability
- Predictable state flow
- Easier to maintain consistency across platforms

### Implementation
- Use StateFlow or similar for immutable state streams
- Single source of truth per screen
- Events as one-time actions
- Intent as user actions triggering state changes
- View renders state

### Negative
- MVI has learning curve for team
- More boilerplate than simple state management
- Need to carefully design state boundaries

## References

- UPSTREAM.md: MVI migration docs
- DOC.md Section 2.3: "Why Compose Multiplatform?"
- DOC.md Section 5.1: Proposed architecture layers

## Related ADRs

- ADR-0002: Tech Stack Selection
- ADR-0004: Migration Strategy
- ADR-0007: Dependency Management