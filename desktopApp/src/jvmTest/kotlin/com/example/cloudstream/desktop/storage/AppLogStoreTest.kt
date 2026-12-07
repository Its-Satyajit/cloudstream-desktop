package com.example.cloudstream.desktop.storage

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class AppLogStoreTest {
    @Test
    fun appendReadAndClearRoundTrip() {
        val dir = createTempDirectory(prefix = "cloudstream-logs-test").toFile()
        try {
            val file = File(dir, "app.log")
            val store = AppLogStore(file = file, maxLines = 10)

            store.append("started")
            store.append("boom", level = "ERROR")

            val lines = store.readRecent()
            assertEquals(2, lines.size)
            assertTrue(lines[0].contains("[INFO] started"))
            assertTrue(lines[1].contains("[ERROR] boom"))

            store.clear()
            assertTrue(store.readRecent().isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun trimsToMaxLines() {
        val dir = createTempDirectory(prefix = "cloudstream-logs-trim").toFile()
        try {
            val file = File(dir, "app.log")
            val store = AppLogStore(file = file, maxLines = 3)

            repeat(5) { i -> store.append("line-$i") }

            val lines = store.readRecent()
            assertEquals(3, lines.size)
            assertTrue(lines.first().contains("line-2"))
            assertTrue(lines.last().contains("line-4"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
