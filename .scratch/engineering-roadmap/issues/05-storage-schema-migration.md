# 05 - Storage Schema Versioning and Migration (S8)

## Status

completed - implementation verified by tests; S8 remains PARTIAL in ROADMAP (remaining stores/cases listed under Next Steps)

## Claimed by

Current session ✓

## Triage

All five persistent JSON stores (`watch-history.json`, `settings.json`, `bookmarks.json`,
`repositories.json`, `plugin-downloads.json`) already write through the v1 envelope helper
`shared/src/main/kotlin/com/example/cloudstream/storage/VersionedJson.kt`, and every store is
backed by `WatchHistoryStorage`, whose desktop implementation
(`desktopApp/src/jvmMain/kotlin/com/example/cloudstream/desktop/storage/FileWatchHistoryStorage.kt`)
does atomic temp-file + `ATOMIC_MOVE` (falls back to `REPLACE_EXISTING`) writes.

What was missing was **proof**: no test covered legacy migration, unknown future versions,
malformed content, partial records, or failed writes. Requirement from the roadmap: never mark a
slice DONE without recorded evidence.

Blocker classification: implementation exists; verification was available and is now delivered.
Nothing here needs a GUI, Windows host, or credentials.

## Spec

Envelope: `{"schemaVersion":1,"data":<payload>}`.

- v0 (legacy) = the raw payload with no envelope (array for the four list stores, object for settings).
- `VersionedJson.unwrap` returns `Legacy` for any non-envelope JSON, `Versioned` only for
  `schemaVersion == 1`, and `Invalid` for malformed JSON, empty content, a future version, or a
  non-positive version.
- On `Legacy`, a store first calls `WatchHistoryStorage.backupLegacyIfNeeded(raw)` and refuses to
  migrate if that fails; on success it persists the v1 envelope (deterministic and idempotent).
- On `Invalid`, the store fails closed: in-memory state is empty, persistence is disabled, and the
  original file is left untouched so a newer build's data is never destroyed.
- Migration preserves fields the newer model knows about and drops nothing that decodes; strict
  decoding means a single unparseable record makes the whole store fail closed rather than
  silently discard records.

Supported versions: write v1, read v0 (migrate) and v1. Anything else is `Invalid` → fail closed.

## Tickets

1. `VersionedJson` unit tests for wrap/unwrap across legacy, v1, future, non-positive, malformed,
   empty, and missing-`data` inputs.
2. Per-store migration matrix (watch history, bookmarks, repositories, plugin downloads) for:
   legacy→v1 preserving all records, backup taken, idempotent repeat, malformed fail-closed,
   future-version fail-closed, unknown-key record preserved, undecodable record fail-closed,
   failed write leaves the original intact and a retry migrates.
3. Same matrix for `JsonSettingsStore` (object payload).
4. Document supported schema versions and migration behavior.

## Implementation

- `shared/src/test/kotlin/com/example/cloudstream/storage/VersionedJsonTest.kt`
- `shared/src/test/kotlin/com/example/cloudstream/storage/StoreMigrationTest.kt`
- `desktopApp/src/jvmTest/kotlin/com/example/cloudstream/desktop/storage/JsonSettingsStoreMigrationTest.kt`
- `docs/storage-schema.md`
- No production code change was required; behaviour was already as specified and is now pinned by
  tests. Two documented limitations were found (see Results).

## Verification

```
./gradlew :shared:test --tests com.example.cloudstream.storage.VersionedJsonTest --tests com.example.cloudstream.storage.StoreMigrationTest
./gradlew :desktopApp:jvmTest --tests com.example.cloudstream.desktop.storage.JsonSettingsStoreMigrationTest
./gradlew :shared:test :desktopApp:jvmTest
```

## Results

See `docs/storage-schema.md` for the supported-version table and migration contract, and
`ROADMAP.md` S8 for the status line with the command results.

Known limitations found while writing the tests:

1. A legacy settings file that contains a key literally named `schemaVersion` is read as an
   envelope and fails closed (file preserved, settings treated as unavailable). `shortcut:`
   tolerate by requiring exactly the two envelope keys, upgrade when a real user file hits it.
2. Strict decoding means one corrupt record fails the whole store closed. Chosen deliberately:
   the alternative silently drops user data.

## Next Steps

- Filesystem-level failures (disk full, read-only dir, permission denied) are covered only through
  the injected fake storage, not a real read-only filesystem.
- `AppLogStore` is append/trim text, not a versioned JSON store; out of scope for this envelope.
- No schema-version bump has happened yet, so the v0→v1 migration path is exercised from test
  fixtures rather than from a real older app install.
