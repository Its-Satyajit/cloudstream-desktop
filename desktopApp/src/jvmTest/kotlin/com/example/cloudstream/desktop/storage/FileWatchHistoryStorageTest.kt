package com.example.cloudstream.desktop.storage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class FileWatchHistoryStorageTest {

    @Test
    fun `write then read round trips and leaves no temp file`(@TempDir tempDir: Path) {
        val file = tempDir.resolve("watch-history.json").toFile()
        val store = FileWatchHistoryStorage(file = file)

        assertTrue(store.write("""{"ok":true}"""))
        assertEquals("""{"ok":true}""", store.read())
        assertFalse(tempDir.resolve("watch-history.json.tmp").toFile().exists())
    }

    @Test
    fun `read missing returns null and corrupt bytes do not crash`(@TempDir tempDir: Path) {
        val missing = tempDir.resolve("missing.json").toFile()
        val storeMissing = FileWatchHistoryStorage(file = missing)
        assertNull(storeMissing.read())

        val corrupt = tempDir.resolve("corrupt.json").toFile()
        corrupt.writeBytes(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00))
        val storeCorrupt = FileWatchHistoryStorage(file = corrupt)
        // read returns a string or null; must not throw
        runCatching { storeCorrupt.read() }.getOrElse { error("read must not throw on corrupt bytes: $it") }
    }

    @Test
    fun `overwrite replaces content`(@TempDir tempDir: Path) {
        val file = tempDir.resolve("watch-history.json").toFile()
        val store = FileWatchHistoryStorage(file = file)

        assertTrue(store.write("first"))
        assertTrue(store.write("second"))
        assertEquals("second", store.read())
    }
}
