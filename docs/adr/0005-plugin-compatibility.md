# 5. Plugin Compatibility

## Status

Accepted

## Context

CloudStream has an existing ecosystem of plugins that we must preserve. The desktop application needs to be compatible with these plugins to maintain the project's value proposition.

## Decision

We will **preserve existing plugin API binary compatibility** and follow the upstream plugin architecture.

### Key Requirements

**Priority: Critical**
- The library module is the official CloudStream plugin API
- Essential for desktop compatibility with existing plugins
- Binary compatibility must be maintained for stable and prerelease extensions
- API versioning must follow upstream conventions

**Validation**
- `./gradlew checkKotlinAbi` must be used for ABI validation
- Do not modify public plugin interfaces to make desktop integration easier
- New APIs should evaluate upstream contribution opportunities and compatibility guarantees

**Extension Support**
- Content discovery through installed extensions
- Extension repository management
- Extension installation, updates and removal
- Existing compatible CloudStream plugins must work

### Investigation Items

From Section 3.2 of DOC.md:
- Public plugin interfaces
- Provider APIs
- Extractor APIs
- Content models
- Data classes
- Annotations
- Serialization
- Plugin lifecycle
- API versioning
- JVM artifacts
- Android-specific dependencies

## Consequences

### Positive
- Existing plugin ecosystem remains usable
- Lower barrier to adoption
- Maintains project value proposition
- Reduces development burden

### Negative
- Some plugin APIs may have Android-specific dependencies
- May need to handle plugin features that don't apply to desktop
- Compatibility checks required

### Neutral
- Need to investigate platform-specific functionality
- User interface for Android-only features may need adaptation

## References

- UPSTREAM.md: Library/module at https://github.com/recloudstream/cloudstream/tree/master/library
- DOC.md Section 3.2: Plugin API
- DOC.md Section 1.3: Principle #6 "Preserve existing plugin compatibility"

## Related ADRs

- ADR-0004: Architectural Layers (Runtime layer)
- ADR-0006: Media Playback Backend