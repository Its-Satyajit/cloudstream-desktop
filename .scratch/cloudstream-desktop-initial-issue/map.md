# CloudStream Desktop - Engineering Pipeline Map

## Notes / Decisions-so-far / Fog

### Current Status
- Repository initialized as specification space
- DOC.md (1774 lines) contains comprehensive architecture
- Issue tracking set up under `.scratch/`
- GLOSSARY.md created with domain terms
- docs/adr/ initialized with ADR-0001

### Key Decisions Made
1. **Kotlin/JVM over Rust** - Chosen for upstream alignment
2. **Local Markdown issue tracker** - No Git repo yet
3. **Single-context domain docs** - Not a monorepo

### Investigation Areas
- Upstream repository audit needed
- ADR conversion from DOC.md needed
- Project structure initialization needed

---

## Child tickets

- [ ] 01-refactor-specification-into-adrs.md - Convert DOC.md to structured ADRs
- [ ] 02-initialize-kotlin-jvm-project.md - Create Gradle Kotlin DSL structure
- [ ] 03-audit-upstream-repository.md - Clone and analyze CloudStream upstream

## Status: claimed

## Next actions

1. Start with ADR conversion (01)
2. Then audit upstream (03)
3. Then initialize project structure (02)