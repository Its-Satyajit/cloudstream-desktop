# Plugin Worker IPC Protocol (M3.3)

## Status

Experimental, versioned protocol for the M3.3 worker process.

This protocol is for **process separation** only. It is **not** a security boundary.

## Transport

- Host launches worker as a separate JVM process.
- **stdin**: host -> worker protocol frames.
- **stdout**: worker -> host protocol frames.
- **stderr**: worker diagnostics/logs only (never protocol frames).

Stdout/stderr separation is required. Any non-protocol stdout output is a protocol violation.

## Framing

Each frame is:

1. 4-byte signed big-endian integer length (`N`)
2. `N` bytes UTF-8 JSON payload (`WorkerFrame`)

Constraints:

- `N > 0`
- `N <= MAX_FRAME_BYTES`
- `MAX_FRAME_BYTES = 4 * 1024 * 1024` (4 MiB)

Decoder behavior:

- EOF while reading length => end of stream (`null` frame).
- Invalid size (`< 0` or `> MAX_FRAME_BYTES`) => error.
- Invalid JSON / schema mismatch => error.
- Unsupported protocol version => error.

## Versioning

- `protocolVersion` is carried in every `WorkerFrame`.
- Current version: `1` (`WorkerProtocol.VERSION`).
- Host and worker must validate version.
- Incompatible version is a fatal handshake/protocol error.
- Compatibility rule (M3.3a): exact version match only.

## Message Envelope

```json
{
  "protocolVersion": 1,
  "requestId": "uuid-or-caller-id",
  "type": "HELLO|...",
  "payload": { }
}
```

Fields:

- `protocolVersion` (int, required): protocol version.
- `requestId` (string, optional): caller-supplied correlation ID. Responses/errors for a request should echo it.
- `type` (enum, required): message type.
- `payload` (object, optional): type-specific JSON payload.

## Message Types

### Handshake / lifecycle

- `HELLO` (host -> worker)
  - Payload: `HelloPayload { workerVersion?: string, pid?: number }`
- `HELLO_OK` (worker -> host)
  - Payload: `HelloPayload { workerVersion?: string, pid?: number }`
- `SHUTDOWN` (host -> worker)
  - Payload: none
- `SHUTDOWN_OK` (worker -> host)
  - Payload: none
- `ERROR` (worker -> host)
  - Payload: `ErrorPayload { code: string, message: string, fatal: boolean }`

### Extension/provider operations (declared; mostly not implemented in M3.3a)

- `LOAD_EXTENSION` -> `EXTENSION_LOADED` or `ERROR`
- `LIST_PROVIDERS` -> `PROVIDERS` or `ERROR`
- `SEARCH` -> `SEARCH_RESULTS` or `ERROR`
- `GET_MAIN_PAGE` -> `MAIN_PAGE_RESULT` or `ERROR`
- `LOAD_DETAILS` -> `DETAILS_RESULT` or `ERROR`
- `LOAD_LINKS` -> `LINKS_RESULT` or `ERROR`
- `CANCEL` -> `ERROR` (not implemented in M3.3a)

M3.3a worker returns `ERROR` with `code="NOT_IMPLEMENTED"` (non-fatal) for extension/provider operations.

## Payload Schemas (M3.3a)

### HelloPayload

```json
{ "workerVersion": "m3.3-dev", "pid": 12345 }
```

### ErrorPayload

```json
{ "code": "NOT_IMPLEMENTED", "message": "...", "fatal": false }
```

### Declared operation payloads (for future slices)

- `LoadExtensionPayload { pluginPath, className?, manifestSidecarPath? }`
- `ExtensionLoadedPayload { pluginClassName, manifestName?, manifestVersion?, providers: ProviderInfo[] }`
- `ProviderInfo { name, mainUrl?, lang? }`
- `SearchPayload { query, providerName?, page }`
- `SearchResultsPayload { items: SearchResultItem[] }`
- `GetMainPagePayload { providerName, page }`
- `MainPageResultPayload { items: SearchResultItem[] }`
- `LoadDetailsPayload { providerName, url }`
- `DetailsResultPayload { name?, url?, plot?, year?, episodeCount? }`
- `LoadLinksPayload { providerName, url }`
- `LinksResultPayload { links: LinkItem[], executed }`

These DTOs are intentionally small and serializable. Real CloudStream runtime objects are not passed over IPC.

## Request/Response Correlation

- Host sets `requestId` on requests.
- Worker echoes `requestId` on the corresponding response/error when available.
- Host should not reuse an in-flight request ID.
- M3.3a host manager uses synchronous request/response (one in-flight request per manager).

## Error Semantics

Common error codes (M3.3a):

- `PROTOCOL_ERROR` (fatal/non-fatal depending on context): invalid handshake/sequence.
- `INCOMPATIBLE_PROTOCOL` (fatal): protocol version mismatch.
- `MALFORMED_REQUEST` (fatal): frame read/decode/size error.
- `INVALID_REQUEST` (non-fatal): unexpected request type.
- `NOT_IMPLEMENTED` (non-fatal): declared operation not implemented in M3.3a.

`fatal=true` means the worker cannot safely continue the connection.

## Cancellation

- `CANCEL` message type is reserved.
- M3.3a does not implement cancellation semantics.
- Future slice must define cancellation target (`requestId`), acknowledgement, and idempotency.

## Shutdown

Expected sequence:

1. Host sends `SHUTDOWN` with requestId.
2. Worker responds `SHUTDOWN_OK`.
3. Worker exits cleanly.
4. Host escalates to process termination only if timeout is exceeded.

Repeated shutdown calls by host are safe (idempotent at manager level).

## Security / Limits

- Protocol validation reduces malformed input risk but is not a sandbox.
- Max frame size bounds memory use for a single frame.
- Worker must not execute untrusted extensions in M3.3a.
- Host must treat worker crashes/timeouts/malformed frames as failure and clean up process.

## M3.3b update

- `LOAD_EXTENSION` is implemented for **controlled test-fixture mode only** when worker is launched with explicit `--fixture-root=<canonical-dir>`.
  - Host stages artifact to a dedicated temp dir and sends absolute staged path.
  - Worker rejects outside-root, symlink, non-jar, missing/oversized, or disabled (no fixture root) requests with structured `ERROR`.
- `LIST_PROVIDERS` returns `PROVIDERS` payload (`ProvidersPayload { providers: ProviderInfo[] }`).
- `SEARCH` executes real provider search in worker and returns `SEARCH_RESULTS`.
- `GET_MAIN_PAGE`, `LOAD_DETAILS`, `LOAD_LINKS` remain `NOT_IMPLEMENTED`.
- `CANCEL` is declared but returns `NOT_IMPLEMENTED` in M3.3b because worker request handling is synchronous (no concurrent dispatcher to process cancel mid-operation).
- Error codes seen in M3.3b include: `EXTENSION_LOAD_DISABLED`, `INVALID_ARTIFACT`, `CLASS_LOADING_FAILURE`, `PLUGIN_LOAD_FAILURE`, `PROVIDER_NOT_FOUND`, `PROVIDER_OPERATION_FAILURE`, plus existing protocol errors.
