# S5/S11 Specification: Compatibility Diagnostics & Batched Plugin Validation

## Context
- **Preceding work:** S3 (external mpv session) is PARTIAL (manual GUI E2E outstanding). S8 DONE.
- **Existing evidence:** `.scratch/plugin-compat-test/report.md`, `.scratch/plugin-compat-test/m46-compatibility-matrix.md`, `.scratch/plugin-compat-test/m46-root-cause-and-decision.md`, `test-plugins.local.md` (local reference, ignored by git).
- **Architecture:** Sandboxed worker (`LINUX_BUBBLEWRAP_RESOURCE_LIMITED`), restricted public proxy (unix socket, `--unshare-net`), opt-in DEX conversion via pinned dex2jvm (`6041373...`). No sandbox/proxy weakening permitted.

## Goals
1. **Productize diagnostics** — user-facing, secret-free output explaining *why* a plugin failed and what action is possible.
2. **Reproducible fixtures** — deterministic test fixtures for preflight, load, search, details, links stages.
3. **Batched validation pipeline** — controlled, reproducible per-plugin runs against `test-plugins.local.md` reference list.
4. **Strict taxonomy** — every provider result classified with exact evidence, no fabrication.

## Non-Goals
- No GUI/A-V playback verification (separate slice).
- No sandbox/proxy weakening.
- No Android UI stubs or `requiresResources` support.
- No commits of `test-plugins.local.md` or downloaded artifacts.

## Compatibility States (Taxonomy)

| State | Definition |
|-------|------------|
| `PASS` | Tested capability demonstrably works (load/register/search/details/links) under valid test environment. |
| `PARTIAL` | Some capabilities work, others demonstrably do not (e.g., search works, details fails). |
| `BLOCKED_ENVIRONMENT` | Network, proxy, CAPTCHA, geo, DRM, or missing tooling prevents a valid conclusion. |
| `BLOCKED_ANDROID` | Required Android-specific APIs/runtime semantics unavailable (preflight `android_api_refs`, `requiresResources`). |
| `FAIL` | Reproducible provider/integration failure demonstrated under valid test environment. |
| `NOT_TESTED` | No sufficient evidence exists. |

**Critical rules:**
- `BLOCKED_ENVIRONMENT` ≠ `FAIL`. A 403, CAPTCHA, service outage, or missing dependency is `BLOCKED_ENVIRONMENT`, not `FAIL`.
- `FAIL` requires reproducible failure under a valid test environment with captured evidence (stack trace, log, bytecode reference).
- `NOT_TESTED` is the default when evidence is absent — never assume.

## Evidence Requirements (Per Provider)

| Field | Required | Description |
|-------|----------|-------------|
| `provider` | Yes | Plugin class name (e.g., `recloudstream.DailymotionPlugin`) |
| `repo` | Yes | Repository source (e.g., `recloudstream/extensions`) |
| `version` | Yes | Extension version string |
| `artifact_sha256` | Yes | SHA-256 of `.cs3` file |
| `artifact_size` | Yes | Size in bytes |
| `manifest` | Yes | Parsed manifest fields (`name`, `pluginClassName`, `requiresResources`, etc.) |
| `dex_count` | Yes | Number of DEX files |
| `dex_versions` | Yes | DEX version strings |
| `android_refs` | Yes | List of Android API references found (or empty) |
| `native_refs` | Yes | List of native method references found (or empty) |
| `dynamic_refs` | Yes | List of dynamic loading references found (or empty) |
| `preflight_status` | Yes | `ACCEPTED` / `REJECTED` with reasons |
| `capability_results` | Yes | Per-capability: `metadata_fetch`, `load`, `provider_registration`, `search`, `details`, `links`, `playback` → `PASS`/`FAIL`/`BLOCKED_ENVIRONMENT`/`BLOCKED_ANDROID`/`INCONCLUSIVE`/`NOT_TESTED` |
| `test_date` | Yes | ISO 8601 date of test run |
| `test_environment` | Yes | `worker_launcher`, `proxy_mode`, `dex2jvm_sha`, `unshare_net` boolean |
| `command` | Yes | Exact reproducible command or test procedure |
| `outcome` | Yes | `PASS`/`PARTIAL`/`BLOCKED_ENVIRONMENT`/`BLOCKED_ANDROID`/`FAIL`/`INCONCLUSIVE`/`NOT_TESTED` |
| `evidence` | Yes | Redacted logs, stack traces, bytecode refs — no secrets/cookies/tokens/signed URLs |
| `reproduced` | Yes | Boolean: independently reproduced? |

## Diagnostic Output (User-Facing)

**Requirements:**
- No secrets, cookies, tokens, signed URLs, internal IPs.
- Clear actionability: "Plugin blocked because it requires Android UI APIs (Activity/Dialog). This is not supported on desktop." vs "Plugin failed to load details — possible site change or network issue. Try again later."
- Machine-readable JSON output for tooling.
- Human-readable summary with emoji/status icons.

**Example:**
```
✅ DailymotionProvider v4 — PASS (worker path)
   load/register/search/details/links all succeeded.
   Evidence: sha256=9036..., dex=26036, preflight=ACCEPTED

⚠️ InternetArchiveProvider v1 — PARTIAL
   search/details PASS; 0 links returned for test query.
   Evidence: sha256=54f3..., preflight=ACCEPTED

❌ YoutubeProvider v1 — FAIL (runtime compat)
   load/register PASS; search fails: "downloader is null".
   Root cause: missing NewPipe extractor downloader wiring in desktop worker.
   Evidence: sha256=a246..., stack: WorkerCallException@Search

🔒 CineStream — BLOCKED_ANDROID
   Preflight rejected: Android API refs (Activity, Dialog, ClipboardManager, ...).
   This plugin requires Android UI/runtime not available on desktop.
   Evidence: android_api_refs=[Landroid/app/Activity;, ...]
```

## Implementation Tickets

### S5a: Preflight Report Serialization & Diagnostics API
- Add JSON serialization to `DexPreflightReport` (`@Serializable`).
- Create `CompatibilityDiagnostics` data class + serializer.
- Implement `DiagnosticRenderer` → human-readable + JSON output.
- Add redaction rules: strip URLs matching `token|key|sig|auth|cookie`, IPs, signed URLs.

### S5b: Capability Test Fixtures (Deterministic)
- Unit tests for `DexCompatibilityPreflight` using fake DEX byte arrays (string table, refs).
- Test preflight classification logic for each reason code.
- Test `DiagnosticRenderer` output formatting and redaction.
- No network/plugin execution — pure logic tests.

### S5c: Batched Validation Harness (Reproducible)
- Kotlin script/executable: `runCompatibilityBatch(repoList, pluginFilter, outputDir)`.
- Reads `test-plugins.local.md` (local file, not committed).
- Per plugin: download → stage → preflight → (if ACCEPTED) load/register → search → details → links.
- Captures evidence per capability, writes JSON + human report.
- Uses existing sandboxed worker + restricted proxy + pinned dex2jvm.
- Gated by env var `CS_COMPAT_BATCH=1` (not default).

### S5d: Integration Test — Representative Fixtures
- Add 3 fixture plugins to test resources (small, pre-downloaded, no network):
  1. Minimal ACCEPTED plugin (no Android refs, simple HTTP).
  2. Plugin with `android_api_refs` (BLOCKED_ANDROID).
  3. Plugin with `requiresResources=true` (BLOCKED_ANDROID).
- Integration test runs harness against fixtures, validates classification.

### S5e: Documentation & Roadmap Sync
- Write `docs/specs/S5-S11-compatibility-diagnostics.md` (this file).
- Update `ROADMAP.md`: S5a–S5e statuses, evidence commands, S11 batch linkage.
- Ensure S3 remains PARTIAL (manual GUI E2E), S8 DONE.

## Verification Commands

```bash
# Unit tests (deterministic, no network)
./gradlew :plugin-worker:test --tests "com.example.cloudstream.plugins.dex.*" --no-configuration-cache

# Integration test with fixtures
./gradlew :plugin-worker:test --tests "com.example.cloudstream.plugins.dex.CompatibilityBatchIntegrationTest" --no-configuration-cache

# Batched validation (gated, requires network + test-plugins.local.md)
CS_COMPAT_BATCH=1 ./gradlew :plugin-worker:runCompatibilityBatch --no-configuration-cache

# Verify redaction works
echo '{"url": "https://example.com/video?token=secret&sig=abc"}' | ./gradlew :plugin-worker:runRedactionTest --no-configuration-cache
```

## Acceptance Criteria

| Ticket | Criteria |
|--------|----------|
| S5a | `DexPreflightReport` + `CompatibilityDiagnostics` serializable to JSON; `DiagnosticRenderer` produces human + JSON output; redaction strips secrets. |
| S5b | All preflight reason codes tested; classification logic covered; renderer output matches spec; redaction test passes. |
| S5c | Harness runs end-to-end on fixture plugins; produces JSON + human report per plugin; respects gating env var. |
| S5d | 3 fixture plugins in test resources; integration test classifies them correctly (PASS, BLOCKED_ANDROID×2). |
| S5e | Spec document committed; ROADMAP.md updated with exact test commands and results; S3/S8 status preserved. |

## Dependencies
- Requires: S3 (worker IPC path), existing sandboxed worker, pinned dex2jvm.
- Blocks: S6 (upstream parity) needs diagnostic evidence; S7 (Android boundary) uses preflight taxonomy.

## Security Constraints
- No artifact download in default build/test.
- `test-plugins.local.md` and downloaded `.cs3` files never committed (`.gitignore`).
- Worker isolation preserved: `LINUX_BUBBLEWRAP_RESOURCE_LIMITED`, restricted proxy, `--unshare-net`.
- No Android stubs, no `requiresResources` support.
- Diagnostic output redacts: tokens, cookies, auth headers, signed URLs, internal IPs.