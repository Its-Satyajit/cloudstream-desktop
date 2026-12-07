package com.example.cloudstream.desktop.worker

import com.example.cloudstream.worker.HelloPayload
import com.example.cloudstream.worker.WorkerFraming
import com.example.cloudstream.worker.WorkerFrame
import com.example.cloudstream.worker.WorkerJson
import com.example.cloudstream.worker.WorkerMessageType
import com.example.cloudstream.worker.WorkerProtocol
import kotlinx.serialization.json.encodeToJsonElement
import java.io.DataOutputStream
import kotlin.system.exitProcess

/**
 * Controlled worker fixture for host lifecycle tests. Not production code.
 * Behaviors:
 *  - normal: handshake + echo NOT_IMPLEMENTED for ops + shutdown
 *  - no-handshake-exit: exit immediately
 *  - bad-version-hello: respond HELLO_OK with wrong protocol version
 *  - malformed-response: respond to HELLO with invalid JSON bytes
 *  - crash-after-hello: handshake then exit(42) on next request
 *  - hang-after-hello: handshake then block forever on next request
 *  - ignore-shutdown: handshake, reply NOT_IMPLEMENTED to ops, ignore SHUTDOWN
 *  - stderr-noise: handshake and normal behavior but spam stderr
 *  - oversized-frame: after handshake send an oversized length prefix frame
 */
fun main(args: Array<String>) {
    val mode = args.firstOrNull() ?: "normal"
    val json = WorkerJson.instance
    val framing = WorkerFraming(json)
    val input = System.`in`
    val output = System.out

    when (mode) {
        "no-handshake-exit" -> {
            System.err.println("fixture: exiting before handshake")
            exitProcess(7)
        }
        "hang-before-hello" -> {
            System.err.println("fixture: hanging before hello")
            Thread.sleep(Long.MAX_VALUE)
            return
        }
        "bad-version-hello" -> {
            val req = framing.read(input) ?: exitProcess(2)
            // Manually write a frame with wrong protocol version.
            val bad = """{"protocolVersion":999,"requestId":"${req.requestId}","type":"HELLO_OK","payload":{"workerVersion":"bad","pid":${ProcessHandle.current().pid()}}}"""
            val bytes = bad.toByteArray(Charsets.UTF_8)
            val data = DataOutputStream(output)
            data.writeInt(bytes.size)
            data.write(bytes)
            data.flush()
            return
        }
        "malformed-response" -> {
            val req = framing.read(input) ?: exitProcess(2)
            // Write a valid length prefix but invalid JSON payload.
            val bytes = "not-json".toByteArray(Charsets.UTF_8)
            val data = DataOutputStream(output)
            data.writeInt(bytes.size)
            data.write(bytes)
            data.flush()
            return
        }
        "oversized-frame" -> {
            val req = framing.read(input) ?: exitProcess(2)
            // Valid hello response first.
            framing.write(output, WorkerFrame(requestId = req.requestId, type = WorkerMessageType.HELLO_OK,
                payload = json.encodeToJsonElement(HelloPayload(workerVersion = "fixture", pid = ProcessHandle.current().pid()))))
            // Then send oversized frame length.
            val data = DataOutputStream(output)
            data.writeInt(WorkerProtocol.MAX_FRAME_BYTES + 1)
            data.flush()
            // keep process alive briefly
            Thread.sleep(5000)
            return
        }
        "stderr-noise" -> {
            // spam stderr before and during handshake
            repeat(50) { System.err.println("stderr-noise line $it") }
            val req = framing.read(input) ?: exitProcess(2)
            repeat(50) { System.err.println("stderr-noise after-read $it") }
            framing.write(output, WorkerFrame(requestId = req.requestId, type = WorkerMessageType.HELLO_OK,
                payload = json.encodeToJsonElement(HelloPayload(workerVersion = "fixture-noise", pid = ProcessHandle.current().pid()))))
            while (true) {
                repeat(10) { System.err.println("stderr-noise loop $it") }
                val frame = try { framing.read(input) } catch (_: Throwable) { null } ?: break
                if (frame.type == WorkerMessageType.SHUTDOWN) {
                    framing.write(output, WorkerFrame(requestId = frame.requestId, type = WorkerMessageType.SHUTDOWN_OK))
                    return
                }
                framing.write(output, WorkerFrame(requestId = frame.requestId, type = WorkerMessageType.ERROR,
                    payload = json.encodeToJsonElement(com.example.cloudstream.worker.ErrorPayload("NOT_IMPLEMENTED", "fixture", false))))
            }
            return
        }
        "crash-after-hello" -> {
            val req = framing.read(input) ?: exitProcess(2)
            framing.write(output, WorkerFrame(requestId = req.requestId, type = WorkerMessageType.HELLO_OK,
                payload = json.encodeToJsonElement(HelloPayload(workerVersion = "fixture-crash", pid = ProcessHandle.current().pid()))))
            // Read next request then crash hard.
            framing.read(input)
            System.err.println("fixture: crashing now")
            exitProcess(42)
        }
        "hang-after-hello" -> {
            val req = framing.read(input) ?: exitProcess(2)
            framing.write(output, WorkerFrame(requestId = req.requestId, type = WorkerMessageType.HELLO_OK,
                payload = json.encodeToJsonElement(HelloPayload(workerVersion = "fixture-hang", pid = ProcessHandle.current().pid()))))
            // Read next request then hang.
            framing.read(input)
            System.err.println("fixture: hanging now")
            Thread.sleep(Long.MAX_VALUE)
            return
        }
        "ignore-shutdown" -> {
            val req = framing.read(input) ?: exitProcess(2)
            framing.write(output, WorkerFrame(requestId = req.requestId, type = WorkerMessageType.HELLO_OK,
                payload = json.encodeToJsonElement(HelloPayload(workerVersion = "fixture-ignore-shutdown", pid = ProcessHandle.current().pid()))))
            while (true) {
                val frame = try { framing.read(input) } catch (_: Throwable) { null } ?: break
                if (frame.type == WorkerMessageType.SHUTDOWN) {
                    System.err.println("fixture: ignoring shutdown")
                    // ignore and hang
                    Thread.sleep(Long.MAX_VALUE)
                    return
                }
                framing.write(output, WorkerFrame(requestId = frame.requestId, type = WorkerMessageType.ERROR,
                    payload = json.encodeToJsonElement(com.example.cloudstream.worker.ErrorPayload("NOT_IMPLEMENTED", "fixture", false))))
            }
            return
        }
        "normal" -> {
            // Delegate to real worker app
            com.example.cloudstream.worker.main(emptyArray())
            return
        }
        else -> {
            System.err.println("unknown fixture mode: $mode")
            exitProcess(2)
        }
    }
}
