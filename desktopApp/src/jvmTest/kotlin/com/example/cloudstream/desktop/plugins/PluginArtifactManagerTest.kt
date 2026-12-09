package com.example.cloudstream.desktop.plugins

import com.example.cloudstream.plugins.PluginListEntry
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files

class PluginArtifactManagerTest {
    @Test
    fun downloadValidatesSha256AndStoresFileAtomically() {
        val body = "not-a-real-plugin-but-a-test-payload".toByteArray()
        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/Example.cs3") { ex ->
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val dir = Files.createTempDirectory("cs-dl").toFile()
            val mgr = PluginArtifactManager(dir)
            val url = "http://127.0.0.1:${server.address.port}/Example.cs3"
            val sha = sha256Bytes(body)
            val entry = PluginListEntry(name = "Example", internalName = "Example", url = url, version = 2, fileHash = sha, fileSize = body.size.toLong())
            val result = mgr.download(entry, "https://repo.example/repo.json")
            assertTrue(result.file.exists())
            assertEquals(sha, result.record.sha256)
            assertEquals("Downloaded (not activated)", result.record.statusLabel)
            assertFalse(File(dir, "Example-2.cs3.tmp").exists())
            // download does not execute artifact; only file exists on disk
            assertTrue(result.file.isFile)

            assertTrue(mgr.remove(result.record))
            assertFalse(result.file.exists())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun downloadFailsOnHashMismatchAndDoesNotLeaveFinalFile() {
        val body = "payload".toByteArray()
        val server = HttpServer.create(InetSocketAddress(0), 0)
        server.createContext("/Bad.cs3") { ex ->
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val dir = Files.createTempDirectory("cs-dl-bad").toFile()
            val mgr = PluginArtifactManager(dir)
            val url = "http://127.0.0.1:${server.address.port}/Bad.cs3"
            val entry = PluginListEntry(name = "Bad", internalName = "Bad", url = url, version = 1, fileHash = "deadbeef")
            assertThrows<IllegalStateException> { mgr.download(entry, "https://repo.example/repo.json") }
            assertFalse(File(dir, "Bad-1.cs3").exists())
        } finally {
            server.stop(0)
        }
    }

    private fun sha256Bytes(bytes: ByteArray): String {
        val f = Files.createTempFile("sha", ".bin").toFile()
        f.writeBytes(bytes)
        return try { PluginArtifactManager.sha256(f) } finally { f.delete() }
    }
}
