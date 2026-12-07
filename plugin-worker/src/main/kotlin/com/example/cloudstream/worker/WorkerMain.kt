package com.example.cloudstream.worker

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicReference

/**
 * Minimal M3.3 worker process entry point.
 *
 * Protocol: length-prefixed JSON frames over stdin/stdout.
 * All diagnostic logs go to stderr. stdout is protocol-only.
 */
fun main() {
    val app = WorkerApp(
        input = System.`in`,
        output = System.out,
        err = System.err,
        json = WorkerJson.instance,
    )
    val code = app.run()
    if (code != 0) kotlin.system.exitProcess(code)
}

object WorkerJson {
    val instance: Json = Json {
        ignoreUnknownKeys = false
        explicitNulls = false
        encodeDefaults = true
        classDiscriminator = "kind"
    }
}

enum class WorkerState { NOT_STARTED, STARTING, RUNNING, STOPPING, TERMINATED, FAILED }

class WorkerApp(
    private val input: InputStream,
    private val output: OutputStream,
    private val err: Appendable = System.err,
    private val json: Json = WorkerJson.instance,
    private val framing: WorkerFraming = WorkerFraming(json),
) {
    private val stateRef = AtomicReference(WorkerState.NOT_STARTED)

    val state: WorkerState get() = stateRef.get()

    fun run(): Int {
        if (!stateRef.compareAndSet(WorkerState.NOT_STARTED, WorkerState.STARTING)) {
            return 2
        }
        try {
            // Expect HELLO as the first frame.
            val hello = readFrameOrNull() ?: run {
                log("worker: no HELLO received (EOF)")
                stateRef.set(WorkerState.FAILED)
                return 2
            }
            val helloResponse = handleHello(hello)
            writeFrame(helloResponse)
            if (helloResponse.type == WorkerMessageType.ERROR) {
                stateRef.set(WorkerState.FAILED)
                return 2
            }
            stateRef.set(WorkerState.RUNNING)

            while (true) {
                val frame = try {
                    readFrameOrNull()
                } catch (t: Throwable) {
                    log("worker: framing/read error: ${t.message}")
                    val code = if (t.message?.contains("Unsupported protocol version") == true) "INCOMPATIBLE_PROTOCOL" else "MALFORMED_REQUEST"
                    // Try to emit a fatal error; stream may be desynced so exit afterward.
                    runCatching {
                        writeFrame(errorFrame(null, code, "Frame read error: ${t.message}", fatal = true))
                    }
                    stateRef.set(WorkerState.FAILED)
                    return 2
                } ?: run {
                    log("worker: stdin closed")
                    stateRef.set(WorkerState.TERMINATED)
                    return 0
                }

                val response = handleFrame(frame)
                writeFrame(response)
                if (response.type == WorkerMessageType.SHUTDOWN_OK) {
                    stateRef.set(WorkerState.TERMINATED)
                    return 0
                }
                if (response.type == WorkerMessageType.ERROR && response.payload?.let { isFatal(it) } == true) {
                    stateRef.set(WorkerState.FAILED)
                    return 2
                }
            }
        } catch (t: Throwable) {
            log("worker: fatal: ${t.message}")
            stateRef.set(WorkerState.FAILED)
            return 1
        }
    }

    private fun handleHello(frame: WorkerFrame): WorkerFrame {
        if (frame.type != WorkerMessageType.HELLO) {
            return errorFrame(frame.requestId, "PROTOCOL_ERROR", "Expected HELLO as first frame, got ${frame.type}", fatal = true)
        }
        // Version is already validated by WorkerFraming.decode; be explicit anyway.
        if (frame.protocolVersion != WorkerProtocol.VERSION) {
            return errorFrame(frame.requestId, "INCOMPATIBLE_PROTOCOL", "Unsupported protocol version ${frame.protocolVersion}", fatal = true)
        }
        val helloPayload = HelloPayload(workerVersion = "m3.3-dev", pid = ProcessHandle.current().pid())
        return WorkerFrame(
            requestId = frame.requestId,
            type = WorkerMessageType.HELLO_OK,
            payload = json.encodeToJsonElement(helloPayload)
        )
    }

    private fun handleFrame(frame: WorkerFrame): WorkerFrame {
        if (frame.protocolVersion != WorkerProtocol.VERSION) {
            return errorFrame(frame.requestId, "INCOMPATIBLE_PROTOCOL", "Unsupported protocol version ${frame.protocolVersion}", fatal = true)
        }
        return when (frame.type) {
            WorkerMessageType.HELLO -> errorFrame(frame.requestId, "PROTOCOL_ERROR", "HELLO already completed", fatal = false)
            WorkerMessageType.SHUTDOWN -> {
                stateRef.set(WorkerState.STOPPING)
                WorkerFrame(requestId = frame.requestId, type = WorkerMessageType.SHUTDOWN_OK, payload = null)
            }
            WorkerMessageType.LOAD_EXTENSION,
            WorkerMessageType.LIST_PROVIDERS,
            WorkerMessageType.SEARCH,
            WorkerMessageType.GET_MAIN_PAGE,
            WorkerMessageType.LOAD_DETAILS,
            WorkerMessageType.LOAD_LINKS,
            WorkerMessageType.CANCEL -> {
                // M3.3a: lifecycle/protocol skeleton only. No extension loading or provider execution.
                errorFrame(
                    frame.requestId,
                    "NOT_IMPLEMENTED",
                    "Operation ${frame.type} is not implemented in M3.3a worker skeleton",
                    fatal = false
                )
            }
            WorkerMessageType.HELLO_OK,
            WorkerMessageType.EXTENSION_LOADED,
            WorkerMessageType.PROVIDERS,
            WorkerMessageType.SEARCH_RESULTS,
            WorkerMessageType.MAIN_PAGE_RESULT,
            WorkerMessageType.DETAILS_RESULT,
            WorkerMessageType.LINKS_RESULT,
            WorkerMessageType.SHUTDOWN_OK,
            WorkerMessageType.ERROR -> {
                errorFrame(frame.requestId, "INVALID_REQUEST", "Unexpected request type from host: ${frame.type}", fatal = false)
            }
        }
    }

    private fun isFatal(payload: JsonElement): Boolean {
        return runCatching { json.decodeFromJsonElement<ErrorPayload>(payload).fatal }.getOrDefault(false)
    }

    private fun errorFrame(requestId: String?, code: String, message: String, fatal: Boolean): WorkerFrame {
        return WorkerFrame(
            requestId = requestId,
            type = WorkerMessageType.ERROR,
            payload = json.encodeToJsonElement(ErrorPayload(code = code, message = message, fatal = fatal))
        )
    }

    private fun readFrameOrNull(): WorkerFrame? = framing.read(input)

    private fun writeFrame(frame: WorkerFrame) {
        synchronized(output) {
            framing.write(output, frame)
        }
    }

    private fun log(message: String) {
        runCatching {
            err.append(message).append('\n')
            if (err is java.io.Flushable) (err as java.io.Flushable).flush()
        }
    }
}
