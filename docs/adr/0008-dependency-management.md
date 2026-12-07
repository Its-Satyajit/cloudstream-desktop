# 8. Dependency Management Strategy

## Status

Proposed

## Context

CloudStream Desktop has numerous dependencies listed in DOC.md Section 4. We need a strategy for managing these dependencies while preserving compatibility and avoiding unnecessary duplication.

## Decision

**TBD - Follow upstream conventions and evaluate per-dependency**

From SECTION 2.1 TECHNOLOGY STACK of DOC.md:

| Component | Recommended Technology |
|---|---|
| Dependency injection | Follow upstream conventions; evaluate Koin or existing DI |
| Serialization | Reuse compatible upstream serialization |
| Networking | NiceHttp where compatible |
| HTML parsing | Existing upstream dependencies |
| Database | Reuse upstream data layer where possible |

### Critical Dependencies to Investigate (Section 4)

**Priority: High**
- **NiceHttp** (4.1): Networking
- **anime-db** (4.2): Data/cache
- **cs-repos** (4.5): Repository metadata

**Priority: Medium**
- **libass** (4.6): Subtitle rendering
- **UniFile** (4.7): File abstraction
- **NewPipeExtractor** (4.9): Video extraction

**Priority: Optional**
- **Aria2cStream** (4.10): Download management
- **torrentserver** (4.11): Torrent support

## Consequences

### Strategy
1. **Reuse before rewriting** (DOC.md Section 1.3, Principle 1)
2. Evaluate each dependency independently
3. Determine platform compatibility (Linux/Windows)
4. Check JVM compatibility where needed
5. Avoid duplicating existing upstream functionality

### Investigation Items

For each dependency:
- [ ] Purpose and current usage
- [ ] Platform compatibility
- [ ] Build requirements
- [ ] JVM compatibility
- [ ] Native compilation needs
- [ ] Active maintenance status
- [ ] Licensing considerations

## References

- UPSTREAM.md: Dependency audit scope
- DOC.md Section 4: Technical Dependencies
- DOC.md Section 1.3: Engineering philosophy

## Related ADRs

- ADR-0002: Tech Stack Selection
- ADR-0004: Architectural Layers (Upstream layer)