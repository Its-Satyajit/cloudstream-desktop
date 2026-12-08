package com.example.cloudstream.worker

import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class WorkerDexFailureTest {
    private val json = WorkerJson.instance
    private val framing = WorkerFraming(json)

    @Test
    fun corruptDex_returnsStructuredError_andWorkerStaysUsable() {
        val root = kotlin.io.path.createTempDirectory("m442-worker").toFile()
        try {
            val cs3 = java.io.File(root, "bad.cs3").apply { writeBytes(byteArrayOf(0x00, 0x01, 0x02)) }
            val inp = ByteArrayOutputStream().also { b ->
                framing.write(b, WorkerFrame(requestId = "h1", type = WorkerMessageType.HELLO, payload = json.encodeToJsonElement(HelloPayload(workerVersion = "host-test"))))
                framing.write(b, WorkerFrame(requestId = "l1", type = WorkerMessageType.LOAD_EXTENSION, payload = json.encodeToJsonElement(LoadExtensionPayload(pluginPath = cs3.absolutePath))))
                framing.write(b, WorkerFrame(requestId = "p1", type = WorkerMessageType.LIST_PROVIDERS))
                framing.write(b, WorkerFrame(requestId = "s1", type = WorkerMessageType.SHUTDOWN))
            }.toByteArray()

            val out = ByteArrayOutputStream()
            val app = WorkerApp(
                input = ByteArrayInputStream(inp),
                output = out,
                err = StringBuilder(),
                json = json,
                framing = framing,
                fixtureRoot = root,
                dexConfig = WorkerDexConfig(enabled = true, converterCommand = listOf("/nope/missing-java", "-jar", "/nope/missing.jar"), converterVersion = "test"),
            )
            val code = app.run()
            val frames = readAll(out.toByteArray())

            assertEquals(WorkerMessageType.HELLO_OK, frames[0].type)
            val errFrame = frames.first { it.requestId == "l1" }
            assertEquals(WorkerMessageType.ERROR, errFrame.type)
            val payload = json.decodeFromJsonElement<ErrorPayload>(errFrame.payload!!)
            assertTrue(payload.code == "DEX_PREFLIGHT_REJECTED" || payload.code == "DEX_CONVERSION_FAILED")
            assertEquals(WorkerMessageType.PROVIDERS, frames.first { it.requestId == "p1" }.type)
            assertEquals(WorkerMessageType.SHUTDOWN_OK, frames.last().type)
            assertEquals(0, code)

            // no converted jar left behind
            val leftovers = root.walkTopDown().filter { it.isFile && it.extension == "jar" }.toList()
            assertTrue(leftovers.isEmpty(), "leftover jars: $leftovers")
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun missingConverterJar_failsClosed() {
        val root = kotlin.io.path.createTempDirectory("m442-worker2").toFile()
        try {
            // minimal valid-ish zip? no - use corrupt; but also test missing converter by using a "valid" dex-ish path is hard.
            // This case: converter command points to missing jar, preflight will reject corrupt bytes first.
            // So test missing-converter with a real cs3 fixture if present, else skip.
            val spikeCs3 = java.io.File("/tmp/cs-dex2jvm-spike/artifacts/InternetArchiveProvider.cs3")
            if (!spikeCs3.isFile) return
            val cs3 = java.io.File(root, spikeCs3.name).also { spikeCs3.copyTo(it) }
            val inp = ByteArrayOutputStream().also { b ->
                framing.write(b, WorkerFrame(requestId = "h1", type = WorkerMessageType.HELLO))
                framing.write(b, WorkerFrame(requestId = "l1", type = WorkerMessageType.LOAD_EXTENSION, payload = json.encodeToJsonElement(LoadExtensionPayload(pluginPath = cs3.absolutePath))))
                framing.write(b, WorkerFrame(requestId = "s1", type = WorkerMessageType.SHUTDOWN))
            }.toByteArray()
            val out = ByteArrayOutputStream()
            val code = WorkerApp(ByteArrayInputStream(inp), out, StringBuilder(), json, framing, root,
                dexConfig = WorkerDexConfig(enabled = true, converterCommand = listOf("java", "-jar", "/nope/missing-dex2jvm.jar"), converterVersion = "test")
            ).run()
            val frames = readAll(out.toByteArray())
            val errFrame = frames.first { it.requestId == "l1" }
            assertEquals(WorkerMessageType.ERROR, errFrame.type)
            val payload = json.decodeFromJsonElement<ErrorPayload>(errFrame.payload!!)
            assertEquals("DEX_CONVERSION_FAILED", payload.code)
            assertEquals(0, code)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun dexDisabled_rejectsCs3() {
        val root = kotlin.io.path.createTempDirectory("m442-worker3").toFile()
        try {
            val cs3 = java.io.File(root, "x.cs3").apply { writeBytes(byteArrayOf(1,2,3)) }
            val inp = ByteArrayOutputStream().also { b ->
                framing.write(b, WorkerFrame(requestId = "h1", type = WorkerMessageType.HELLO))
                framing.write(b, WorkerFrame(requestId = "l1", type = WorkerMessageType.LOAD_EXTENSION, payload = json.encodeToJsonElement(LoadExtensionPayload(pluginPath = cs3.absolutePath))))
                framing.write(b, WorkerFrame(requestId = "s1", type = WorkerMessageType.SHUTDOWN))
            }.toByteArray()
            val out = ByteArrayOutputStream()
            WorkerApp(ByteArrayInputStream(inp), out, StringBuilder(), json, framing, root,
                dexConfig = WorkerDexConfig(enabled = false)
            ).run()
            val frames = readAll(out.toByteArray())
            val errFrame = frames.first { it.requestId == "l1" }
            val payload = json.decodeFromJsonElement<ErrorPayload>(errFrame.payload!!)
            assertTrue(payload.code == "UNSUPPORTED_ARTIFACT_FORMAT" || payload.code == "INVALID_ARTIFACT")
        } finally {
            root.deleteRecursively()
        }
    }

    private fun readAll(bytes: ByteArray): List<WorkerFrame> {
        val input = ByteArrayInputStream(bytes)
        val out = mutableListOf<WorkerFrame>()
        while (true) {
            val frame = try { framing.read(input) } catch (_: Throwable) { null } ?: break
            out.add(frame)
        }
        return out
    }
}
