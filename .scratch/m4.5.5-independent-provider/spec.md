# M4.5.5 — Independent Provider Integration (spec)

## Goal
Prove a real third-party DEX provider for an independent content service (not Archive.org) works end-to-end through existing desktop plugin/runtime/playback path.

## Scope (smallest complete)
- Select candidate (DailymotionProvider v4 first; fallback only if blocked by concrete evidence).
- Verify discovery/download/SHA-256/preflight/conversion/load/register/search/details/stream extraction.
- Attempt playback via existing ExternalMpvLauncher; record human-observation gap.
- No new Android stubs, no architecture changes, no unrelated refactors.

## Acceptance
Per user M4.5.5 criteria 1-10; classify each stage VERIFIED/PARTIAL/FAILED/BLOCKED/NOT TESTED. Human A/V confirmation required for full playback acceptance.

## Constraints
Preserve unrelated worktree changes; no destructive git; no frozen-branch edits; no merge to main.
