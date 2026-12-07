package com.example.cloudstream.worker

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream

class WorkerFraming(
    private val json: Json = Json { ignoreUnknownKeys = false; explicitNulls = false; encodeDefaults = true },
    private val maxFrameBytes: Int = WorkerProtocol.MAX_FRAME_BYTES,
) {
    fun encode(frame: WorkerFrame): ByteArray {
        val bytes = json.encodeToString(frame).toByteArray(Charsets.UTF_8)
        require(bytes.size <= maxFrameBytes) { "Frame too large: ${bytes.size} > $maxFrameBytes" }
        return bytes
    }

    fun decode(bytes: ByteArray): WorkerFrame {
        require(bytes.size <= maxFrameBytes) { "Frame too large: ${bytes.size} > $maxFrameBytes" }
        val frame = json.decodeFromString<WorkerFrame>(bytes.toString(Charsets.UTF_8))
        require(frame.protocolVersion == WorkerProtocol.VERSION) {
            "Unsupported protocol version: ${frame.protocolVersion}"
        }
        return frame
    }

    fun write(out: OutputStream, frame: WorkerFrame) {
        val bytes = encode(frame)
        val data = DataOutputStream(out)
        data.writeInt(bytes.size)
        data.write(bytes)
        data.flush()
    }

    fun read(input: InputStream): WorkerFrame? {
        val data = DataInputStream(input)
        val size = try {
            data.readInt()
        } catch (_: EOFException) {
            return null
        }
        if (size < 0 || size > maxFrameBytes) {
            throw IllegalArgumentException("Invalid frame size: $size")
        }
        val bytes = ByteArray(size)
        data.readFully(bytes)
        return decode(bytes)
    }
}
