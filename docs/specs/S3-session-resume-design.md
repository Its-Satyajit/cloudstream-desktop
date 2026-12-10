# S3 — Session/Resume Design Specification

## Overview

This specification defines the architecture for external mpv session management, IPC transport, and watch-history integration. The goal is to enable reliable playback position tracking, resume capability, and proper lifecycle management when using external mpv processes.

## Architecture

### High-Level Components

```
┌─────────────────────────────────────────────────────────────────┐
│                      PlaybackLauncher                           │
│  (ExternalMpvLauncher implements this)                          │
└──────────────────────────┬──────────────────────────────────────┘
                           │
         ┌─────────────────┼─────────────────┐
         ▼                 ▼                 ▼
┌─────────────────┐ ┌───────────────┐ ┌───────────────┐
│   MpvIpcTransport│ │ MpvSession    │ │WatchHistoryRepo│
│  (Unix socket)   │ │ (Lifecycle)   │ │ (Persistence)  │
└────────┬────────┘ └───────┬───────┘ └───────┬───────┘
         │                  │                 │
         ▼                  ▼                 ▼
    ┌─────────┐       ┌───────────┐     ┌───────────┐
    │ mpv     │       │  Session  │     │  File/    │
    │ process │◄──────│  State    │────►│  Storage  │
    └─────────┘       └───────────┘     └───────────┘
```

### Component Responsibilities

| Component | Responsibility |
|-----------|----------------|
| `MpvIpcTransport` | Low-level Unix socket communication, JSON framing, request/response correlation, event dispatch |
| `MpvSession` | High-level session lifecycle: spawn, connect, observe, persist, terminate, cleanup |
| `WatchHistoryRepository` | Persist/resume playback position; already exists, will be integrated |
| `ExternalMpvLauncher` | Orchestrates the above; implements `PlaybackLauncher` interface |

## IPC Transport Design

### Protocol

mpv's JSON IPC protocol (Unix domain socket):
- Each message is a single-line JSON object terminated by `\n`
- Commands: `{"command": [...], "request_id": <int>}`
- Responses: `{"request_id": <int>, "error": "success", "data": ...}`
- Events: `{"event": "property-change", "name": "...", "data": ...}`

### Message Framing

```
Read buffer accumulates bytes
Split on '\n' → complete JSON lines
Parse each line independently
Handle partial line at buffer end (keep for next read)
```

### Request/Response Correlation

```kotlin
class MpvIpcTransport {
    private val pendingRequests = mutableMapOf<Int, CompletableDeferred<JsonElement>>()
    private var nextRequestId = AtomicInteger(1)
    
    suspend fun sendCommand(command: List<Any>): Result<JsonElement> {
        val id = nextRequestId.getAndIncrement()
        val json = JsonObject().apply {
            add("command", JsonArray(command.map { JsonPrimitive(it.toString()) }))
            add("request_id", JsonPrimitive(id))
        }
        send(json.toString() + "\n")
        return pendingRequests[id]?.await() ?: Result.failure(...)
    }
    
    private fun handleResponse(json: JsonObject) {
        val id = json.get("request_id").asInt
        pendingRequests.remove(id)?.complete(json.get("data"))
    }
}
```

### Event Handling

Property-change and lifecycle events are delivered asynchronously, independently of command responses:

```kotlin
sealed interface MpvEvent {
    data class PropertyChange(val name: String, val data: JsonElement) : MpvEvent
    data class Lifecycle(val event: String) : MpvEvent  // "start-file", "end-file", "shutdown"
}

val events: Channel<MpvEvent> = Channel(UNLIMITED)
```

### Error Handling

| Failure Mode | Handling |
|--------------|----------|
| Socket connection timeout | Retry with exponential backoff (max 3 attempts), then fail launch |
| Malformed JSON line | Log (redacted), skip line, continue parsing |
| Unexpected socket closure | Emit `MpvEvent.Lifecycle("shutdown")`, trigger session termination |
| Command timeout | Complete pending request with timeout error, keep connection alive |
| Process crash | Detect via `waitFor()`, emit shutdown event, cleanup resources |

## Session Lifecycle

### States

```
CREATED → CONNECTING → CONNECTED → PLAYING → TERMINATED
                    ↘ FAILED ↗
```

### State Transitions

| From | To | Trigger |
|------|-----|---------|
| CREATED | CONNECTING | `launch()` called, process spawned |
| CONNECTING | CONNECTED | IPC socket connected, initial commands acknowledged |
| CONNECTING | FAILED | Connection timeout, process exited early |
| CONNECTED | PLAYING | `time-pos` > 0 observed |
| PLAYING | TERMINATED | `end-file` event, process exit, `close()` called |
| * | FAILED | Any unrecoverable error |
| FAILED | TERMINATED | Cleanup complete |

### Session Data

```kotlin
data class SessionState(
    val id: String,                    // UUID
    val request: PlaybackLaunchRequest,
    val process: Process?,
    val socketPath: String?,
    var status: SessionStatus,
    var positionMs: Long = 0,
    var durationMs: Long = 0,
    var lastPersistedPositionMs: Long = 0,
    var observedProperties: Map<String, JsonElement> = emptyMap(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
```

## Watch-History Integration

### Persistence Triggers

| Trigger | Condition | Action |
|---------|-----------|--------|
| Periodic | Every 10s during playback | `saveWatchProgress(position, duration)` |
| Seek | User seeks > 5s from last persisted | Immediate persist |
| Pause | `pause` property changes to `true` | Immediate persist |
| End-of-file | `eof-reason` event received | Final persist with completion check |
| Process exit | Clean shutdown | Final persist |
| App shutdown | `close()` called | Final persist for active session |

### Completion Logic

```kotlin
fun isCompleted(positionMs: Long, durationMs: Long): Boolean {
    if (durationMs <= 0) return false  // Unknown duration (live/unfinished)
    return (positionMs.toDouble() / durationMs) >= 0.90  // 90% threshold
}
```

### Resume Logic

```kotlin
fun computeResumePosition(saved: PlaybackPosition, isLive: Boolean): Long {
    if (isLive) return 0L
    if (saved.duration <= 0) return 0L  // Unknown duration
    if (saved.position >= saved.duration) return 0L  // Already completed
    if (saved.position < 60_000) return 0L  // Less than 1min watched
    return saved.position
}
```

## Failure Handling

### Process Crash

1. Detect via `process.waitFor()` returning unexpectedly
2. Read stderr for diagnostics (redacted)
3. Emit `SessionStatus.FAILED` with error details
4. Persist last known position
5. Clean up socket file

### IPC Disconnection

1. Detect socket closure (read returns -1)
2. If process still alive: attempt reconnection (max 3×, 500ms intervals)
3. If reconnection fails: terminate process, mark session FAILED
4. Persist last known position

### Application Shutdown

1. `ExternalMpvLauncher.close()` called
2. Send `{"command": ["quit"]}` via IPC if connected
3. Wait for process exit (2s timeout)
4. Force kill if needed
5. Persist active session position
6. Delete socket file

## Non-Goals

- Embedded libmpv (JNI) — deferred to later slice
- Subtitle/audio track selection via IPC — out of scope
- Playlist/queue management — single-item playback only
- DRM/decryption proxy — not needed for external mpv
- Windows named pipes — Unix sockets only for S3; Windows deferred to S10

## Acceptance Criteria

### IPC Transport

- [ ] Connects to mpv Unix socket within 2s
- [ ] Sends commands with request IDs, correlates responses
- [ ] Handles fragmented TCP reads (partial JSON lines)
- [ ] Handles multiple JSON messages per read
- [ ] Parses property-change events independently
- [ ] Times out commands after 5s
- [ ] Recovers from malformed JSON lines
- [ ] Cleans up socket file on close

### Session Lifecycle

- [ ] Spawns mpv process with correct args (IPC socket, headers, title)
- [ ] Transitions through states correctly
- [ ] Observes `time-pos`, `duration`, `pause`, `eof-reason`
- [ ] Persists position every 10s during playback
- [ ] Persists on pause, seek, end-of-file, shutdown
- [ ] Resumes from saved position on relaunch
- [ ] Handles unknown-duration streams (live) correctly
- [ ] Marks completion at 90% threshold
- [ ] Cleans up process, socket, resources on termination

### Watch-History Integration

- [ ] `saveWatchProgress` called with correct position/duration
- [ ] `getLastWatched` returns saved position for resume
- [ ] Completion threshold respected (90%)
- [ ] Live streams never marked complete
- [ ] Repeated sessions don't duplicate history entries

### UI Integration

- [ ] Continue Watching screen reflects actual playback progress
- [ ] Errors surfaced without sensitive data (URLs with tokens redacted)
- [ ] Loading states shown during connection

## Test Strategy

### Fake mpv IPC Server Fixture

A controllable test double that:
- Listens on a Unix socket
- Implements mpv JSON IPC protocol
- Can simulate: normal playback, seeking, pausing, end-of-file, crashes
- Can inject: fragmented messages, out-of-order responses, malformed JSON
- Provides deterministic synchronization (no sleeps)

### Test Cases

| Category | Tests |
|----------|-------|
| Connection | Successful connect, connection timeout, process exits before connect |
| Messaging | Single command/response, fragmented messages, multiple messages/read, malformed JSON |
| Commands | Out-of-order responses, command timeout, unknown command error |
| Properties | Position updates, duration updates, pause/resume, eof-reason |
| Persistence | Periodic save, seek-triggered save, pause-triggered save, final save on EOF |
| Resume | Resume from saved position, unknown duration, live stream, completed media |
| Failure | Process crash, IPC disconnect, reconnection, app shutdown cleanup |
| Integration | End-to-end launch → play → persist → resume → play |

## Implementation Order

1. **A. MpvIpcTransport** — Core IPC with framing, request correlation, event channel
2. **B. MpvSession** — Session state machine, process management, observation loop
3. **C. Watch-history integration** — Periodic/triggered persistence, resume logic
4. **D. ExternalMpvLauncher integration** — Wire session into launcher, UI callbacks
5. **Tests** — Fake mpv server, deterministic test suite

## Files to Create/Modify

### New Files
- `desktopApp/src/jvmMain/kotlin/com/example/cloudstream/desktop/playback/ipc/MpvIpcTransport.kt`
- `desktopApp/src/jvmMain/kotlin/com/example/cloudstream/desktop/playback/ipc/MpvMessageParser.kt`
- `desktopApp/src/jvmMain/kotlin/com/example/cloudstream/desktop/playback/session/MpvSession.kt`
- `desktopApp/src/jvmMain/kotlin/com/example/cloudstream/desktop/playback/session/MpvSessionManager.kt`
- `desktopApp/src/jvmTest/kotlin/com/example/cloudstream/desktop/playback/ipc/FakeMpvIpcServer.kt`
- `desktopApp/src/jvmTest/kotlin/com/example/cloudstream/desktop/playback/session/MpvSessionTest.kt`

### Modified Files
- `desktopApp/src/jvmMain/kotlin/com/example/cloudstream/desktop/playback/ExternalMpvLauncher.kt` — Refactor to use MpvSession
- `desktopApp/src/jvmMain/kotlin/com/example/cloudstream/desktop/ui/HomeScreen.kt` — Connect session lifecycle to UI

## Dependencies

- `kotlinx-coroutines` (already present)
- `kotlinx-serialization-json` (already present)
- `kotlinx-io` (for socket framing) — **new dependency needed**
- `okio` (alternative for socket framing) — consider if kotlinx-io not available

---

*This specification is the authoritative reference for S3 implementation. Update it if design decisions change during implementation.*