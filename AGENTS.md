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

## Working mode

- **Ponytail (default: full):** smallest complete change only. Before coding: does it need to exist (YAGNI)? Prefer stdlib/platform/existing code; no unrequested abstractions/deps/boilerplate. Mark deliberate simplifications with `shortcut: <ceiling>, <upgrade path>`. Switch: `/ponytail lite|full|ultra`. Stop: "stop ponytail" / "normal mode".

## Agent skills

### Issue tracker

Issues live as markdown files under `.scratch/`. See `docs/agents/issue-tracker.md`.

### Triage labels

Issues use five canonical triage roles (needs-triage, needs-info, ready-for-agent, ready-for-human, wontfix). See `docs/agents/triage-labels.md`.

### Domain docs

Single-context repository. Read `GLOSSARY.md` and `docs/adr/` when exploring. See `docs/agents/domain.md`.

<!-- gortex:communities:start -->
## Community Skills

| Area | Description | Explore |
|------|-------------|---------|
| Platform Playback Notifylisteners | 44 symbols | `analyze(operation:"communities", id:"community-13")` |
| Desktop Ui 1 Dirs | 29 symbols | `analyze(operation:"communities", id:"community-30")` |
| Platform Playback Libmpvnative | 29 symbols | `analyze(operation:"communities", id:"community-24")` |
| Platform Playback Mediaplayer | 27 symbols | `analyze(operation:"communities", id:"community-26")` |
| Platform Playback Vlcadapter | 26 symbols | `analyze(operation:"communities", id:"community-28")` |
| Example Cloudstream | 21 symbols | `analyze(operation:"communities", id:"community-0")` |
| Cloudstream Watchhistory 1 Dirs Watchhistoryentry | 20 symbols | `analyze(operation:"communities", id:"community-35")` |
| Platform Filesystem Filesystemadapter | 19 symbols | `analyze(operation:"communities", id:"community-5")` |
| Desktop Ui 2 Dirs | 19 symbols | `analyze(operation:"communities", id:"community-33")` |
| Platform Filesystem Javafileadapter | 17 symbols | `analyze(operation:"communities", id:"community-6")` |
| Platform Playback Mpveventtype | 16 symbols | `analyze(operation:"communities", id:"community-25")` |
| Platform Notifications 1 Dirs | 14 symbols | `analyze(operation:"communities", id:"community-9")` |
| Platform Notifications Shownotificationwithaction | 11 symbols | `analyze(operation:"communities", id:"community-12")` |
| Platform Notifications Notificationadapter | 11 symbols | `analyze(operation:"communities", id:"community-10")` |
| Cloudstream Watchhistory 1 Dirs Savewatchprogress | 11 symbols | `analyze(operation:"communities", id:"community-32")` |
| Platform Notifications Consolenotificationadapter | 11 symbols | `analyze(operation:"communities", id:"community-8")` |
| Platform Api Fileservice | 10 symbols | `analyze(operation:"communities", id:"community-1")` |
| Platform Api Showwithaction | 9 symbols | `analyze(operation:"communities", id:"community-3")` |
| Cloudstream Watchhistory Watchhistoryrepository | 9 symbols | `analyze(operation:"communities", id:"community-31")` |
| Platform Filesystem Fileinfo | 9 symbols | `analyze(operation:"communities", id:"community-7")` |

<!-- gortex:communities:end -->
