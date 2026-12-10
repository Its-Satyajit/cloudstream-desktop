package com.example.cloudstream.desktop.plugins

import com.example.cloudstream.plugins.PluginListEntry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class PluginArtifactManagerTest {
    @Test
    fun `download verifies sha256 and stages atomically`(@TempDir tempDir: Path) {
        val src = tempDir.resolve("Demo.cs3").toFile()
        src.writeBytes("plugin-bytes".toByteArray())
        val sha = PluginArtifactManager.sha256(src)
        val mgr = PluginArtifactManager(tempDir.resolve("downloads").toFile())
        val entry = PluginListEntry(
            name = "Demo",
            internalName = "Demo",
            url = src.toURI().toString(),
            version = 1,
            fileHash = sha,
        )

        val result = mgr.download(entry, "https://repo.example/list.json")
        assertTrue(result.file.exists())
        assertEquals(sha, result.record.sha256)
        assertEquals("Demo", result.record.internalName)
        assertTrue(!tempDir.resolve("downloads/Demo-1.cs3.tmp").toFile().exists())
    }

    @Test
    fun `download fails closed on sha mismatch`(@TempDir tempDir: Path) {
        val src = tempDir.resolve("Demo.cs3").toFile()
        src.writeBytes("plugin-bytes".toByteArray())
        val mgr = PluginArtifactManager(tempDir.resolve("downloads").toFile())
        val entry = PluginListEntry(
            name = "Demo",
            internalName = "Demo",
            url = src.toURI().toString(),
            version = 1,
            fileHash = "deadbeef",
        )

        assertThrows(IllegalStateException::class.java) {
            mgr.download(entry, "https://repo.example/list.json")
        }
        assertTrue(tempDir.resolve("downloads").toFile().listFiles()?.none { it.name.endsWith(".tmp") } ?: true)
    }
}
