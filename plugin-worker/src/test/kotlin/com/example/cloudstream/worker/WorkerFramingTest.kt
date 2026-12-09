package com.example.cloudstream.worker

import kotlinx.serialization.json.JsonNull
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class WorkerFramingTest {
    private val framing = WorkerFraming()

    @Test
    fun roundTrip_frame() {
        val frame = WorkerFrame(requestId = "r1", type = WorkerMessageType.HELLO, payload = JsonNull)
        val out = ByteArrayOutputStream()
        framing.write(out, frame)
        val decoded = framing.read(ByteArrayInputStream(out.toByteArray()))
        assertEquals(frame.requestId, decoded?.requestId)
        assertEquals(frame.type, decoded?.type)
    }

    @Test
    fun read_eof_returnsNull() {
        val decoded = framing.read(ByteArrayInputStream(ByteArray(0)))
        assertNull(decoded)
    }

    @Test
    fun read_rejectsOversizedFrame() {
        val out = ByteArrayOutputStream()
        java.io.DataOutputStream(out).writeInt(WorkerProtocol.MAX_FRAME_BYTES + 1)
        assertThrows(IllegalArgumentException::class.java) {
            framing.read(ByteArrayInputStream(out.toByteArray()))
        }
    }

    @Test
    fun decode_rejectsWrongVersion() {
        val bytes = """{"protocolVersion":999,"type":"HELLO"}""".toByteArray()
        assertThrows(IllegalArgumentException::class.java) {
            framing.decode(bytes)
        }
    }
}
