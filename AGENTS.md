# Cloudstream Desktop

A desktop application for streaming content.

## Engineering pipeline

Always use the engineering pipeline (triage → to-spec → to-tickets → implementation) for all work. Never skip stages.

Always enable and use gortex context-mode, rea, and rtk for all architectural analysis and reverse engineering tasks.

## Required Tool Configuration

### Context-Mode Tools

Before starting any architectural analysis or reverse engineering work, ensure the following tools are active:

1. **Gortex** - Use `gortex track .` to track the repository
2. **RTK** - Available automatically for Kotlin/Multiplatform analysis
3. **REA** - Available for binary/artifact reverse engineering

### Tool Switching

Switch to full depth for comprehensive analysis:
```bash
gortex instructions switch full
gortex track .
```

### Available Skills

- `gortex-explore` - Explore codebase structures
- `gortex-pr-review` - Review pending changes
- `gortex-architecture-review` - Architectural analysis
- `gortex-impact` - Assess change impact
- `gortex-safe-edit` - Preview edit blast radius

## Agent skills

### Issue tracker

Issues live as markdown files under `.scratch/`. See `docs/agents/issue-tracker.md`.

### Triage labels

Issues use five canonical triage roles (needs-triage, needs-info, ready-for-agent, ready-for-human, wontfix). See `docs/agents/triage-labels.md`.

### Domain docs

Single-context repository. Read `GLOSSARY.md` and `docs/adr/` when exploring. See `docs/agents/domain.md`.