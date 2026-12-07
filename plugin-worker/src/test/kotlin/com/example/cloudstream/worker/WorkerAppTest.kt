package com.example.cloudstream.worker

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToJsonElement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import kotlin.concurrent.thread

class WorkerAppTest {
    private val json = WorkerJson.instance
    private val framing = WorkerFraming(json)

    @Test
    fun handshake_then_shutdown() {
        val clientToWorker = ByteArrayOutputStream()
        // HELLO
        framing.write(clientToWorker, WorkerFrame(requestId = "h1", type = WorkerMessageType.HELLO, payload = json.encodeToJsonElement(HelloPayload(workerVersion = "host-test"))))
        // SHUTDOWN
        framing.write(clientToWorker, WorkerFrame(requestId = "s1", type = WorkerMessageType.SHUTDOWN))

        val workerOut = ByteArrayOutputStream()
        val err = StringBuilder()
        val app = WorkerApp(ByteArrayInputStream(clientToWorker.toByteArray()), workerOut, err, json, framing)
        val code = app.run()

        assertEquals(0, code)
        val responses = readAll(workerOut.toByteArray())
        assertEquals(WorkerMessageType.HELLO_OK, responses[0].type)
        assertEquals("h1", responses[0].requestId)
        assertEquals(WorkerMessageType.SHUTDOWN_OK, responses[1].type)
        assertEquals("s1", responses[1].requestId)
        assertTrue(err.toString().isEmpty() || !err.toString().contains("fatal"), "stderr should not contain fatal errors: $err")
    }

    @Test
    fun unsupported_operation_returns_structured_error() {
        val clientToWorker = ByteArrayOutputStream()
        framing.write(clientToWorker, WorkerFrame(requestId = "h1", type = WorkerMessageType.HELLO))
        framing.write(clientToWorker, WorkerFrame(requestId = "l1", type = WorkerMessageType.LIST_PROVIDERS))
        framing.write(clientToWorker, WorkerFrame(requestId = "s1", type = WorkerMessageType.SHUTDOWN))

        val workerOut = ByteArrayOutputStream()
        val app = WorkerApp(ByteArrayInputStream(clientToWorker.toByteArray()), workerOut, StringBuilder(), json, framing)
        val code = app.run()
        assertEquals(0, code)

        val responses = readAll(workerOut.toByteArray())
        assertEquals(WorkerMessageType.HELLO_OK, responses[0].type)
        assertEquals(WorkerMessageType.ERROR, responses[1].type)
        assertEquals("l1", responses[1].requestId)
        val err = json.decodeFromJsonElement(ErrorPayload.serializer(), responses[1].payload!!)
        assertEquals("NOT_IMPLEMENTED", err.code)
        assertEquals(false, err.fatal)
        assertEquals(WorkerMessageType.SHUTDOWN_OK, responses[2].type)
    }

    @Test
    fun malformed_first_frame_returns_error_and_nonzero() {
        // Send wrong type as first frame
        val clientToWorker = ByteArrayOutputStream()
        framing.write(clientToWorker, WorkerFrame(requestId = "x1", type = WorkerMessageType.LIST_PROVIDERS))

        val workerOut = ByteArrayOutputStream()
        val app = WorkerApp(ByteArrayInputStream(clientToWorker.toByteArray()), workerOut, StringBuilder(), json, framing)
        val code = app.run()
        assertEquals(2, code)
        val responses = readAll(workerOut.toByteArray())
        assertEquals(WorkerMessageType.ERROR, responses[0].type)
        val err = json.decodeFromJsonElement(ErrorPayload.serializer(), responses[0].payload!!)
        assertEquals("PROTOCOL_ERROR", err.code)
        assertEquals(true, err.fatal)
    }

    @Test
    fun eof_before_hello_fails() {
        val workerOut = ByteArrayOutputStream()
        val app = WorkerApp(ByteArrayInputStream(ByteArray(0)), workerOut, StringBuilder(), json, framing)
        val code = app.run()
        assertEquals(2, code)
    }

    private fun readAll(bytes: ByteArray): List<WorkerFrame> {
        val input = ByteArrayInputStream(bytes)
        val out = mutableListOf<WorkerFrame>()
        while (true) {
            val frame = try {
                framing.read(input)
            } catch (_: Throwable) {
                break
            } ?: break
            out += frame
        }
        return out
    }
}
