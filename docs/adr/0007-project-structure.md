# 7. Project Structure

## Status

Proposed

## Context

CloudStream Desktop needs a clear project structure that supports multiplatform development while maintaining clear boundaries between layers.

## Decision

**TBD - Follow DOC.md Section 6**

From SECTION 6. PROPOSED PROJECT STRUCTURE of DOC.md:

```text
cloudstream-desktop/
│
├── app/
│   └── src/
│       ├── commonMain/
│       ├── jvmMain/
│       └── jvmTest/
│
├── desktop/
│   ├── ui/
│   │   ├── src/
│   │   ├── screens/
│   │   ├── components/
│   │   └── navigation/
│   │
│   └── packaging/
│       ├── linux/
│       └── windows/
│
├── platform/
│   ├── api/
│   ├── linux/
│   └── windows/
│
├── runtime/
```

## Consequences

### Benefits
- Clear module boundaries
- Standard Kotlin Multiplatform structure
- Easier to manage as project grows

### Considerations
- May not create every module immediately
- Target structure, not immediate requirement
- Aligns with architectural layers (ADR-0004)

## References

- UPSTREAM.md: Gradle project structure analysis
- DOC.md Section 6: Proposed Project Structure
- DOC.md Section 3.1: Main application directory structure

## Related ADRs

- ADR-0004: Architectural Layers
- ADR-0002: Tech Stack Selection