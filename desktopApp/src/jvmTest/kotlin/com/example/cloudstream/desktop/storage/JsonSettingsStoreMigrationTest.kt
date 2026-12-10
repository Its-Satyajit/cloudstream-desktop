package com.example.cloudstream.desktop.storage

import com.example.cloudstream.watchhistory.WatchHistoryStorage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * S8: settings store (object payload) v0 -> v1 envelope migration matrix.
 */
class JsonSettingsStoreMigrationTest {

    private class FakeStorage(initial: String? = null) : WatchHistoryStorage {
        var value: String? = initial
        val backups = mutableListOf<String>()
        var writeCount = 0
        var failIo = false

        override fun read(): String? = value

        override fun write(content: String): Boolean {
            if (failIo) return false
            value = content
            writeCount++
            return true
        }

        override fun backupLegacyIfNeeded(legacyContent: String): Boolean {
            if (failIo) return false
            backups += legacyContent
            return true
        }
    }

    private fun dataKeys(value: String?): Set<String> =
        Json.parseToJsonElement(value!!).jsonObject.getValue("data").jsonObject.keys

    @Test
    fun `legacy settings migrate preserving every key`() {
        val legacy = """{"theme":"dark","volume":"7","mpv_path":"/usr/bin/mpv"}"""
        val storage = FakeStorage(legacy)

        val store = JsonSettingsStore(storage)
        assertEquals("dark", store.getString("theme"))
        assertEquals("7", store.getString("volume"))
        assertEquals("/usr/bin/mpv", store.getString("mpv_path"))
        assertEquals(setOf("theme", "volume", "mpv_path"), dataKeys(storage.value))
        assertEquals(listOf(legacy), storage.backups)

        val writesAfterMigration = storage.writeCount
        val reopened = JsonSettingsStore(storage)
        assertEquals(setOf("theme", "volume", "mpv_path"), reopened.keys())
        assertEquals(writesAfterMigration, storage.writeCount)
        assertEquals(1, storage.backups.size)

        reopened.putBoolean("first_run_done", true)
        assertEquals(true, JsonSettingsStore(storage).getBoolean("first_run_done"))
        assertEquals("dark", JsonSettingsStore(storage).getString("theme"))
    }

    @Test
    fun `malformed settings fail closed and preserve the file`() {
        val storage = FakeStorage("{oops")
        val store = JsonSettingsStore(storage)

        assertNull(store.getString("theme"))
        store.putString("theme", "light")
        assertEquals("{oops", storage.value)
        assertTrue(storage.backups.isEmpty())
    }

    @Test
    fun `future settings version fails closed and preserves the file`() {
        val future = """{"schemaVersion":3,"data":{"theme":"dark"}}"""
        val storage = FakeStorage(future)
        val store = JsonSettingsStore(storage)

        assertNull(store.getString("theme"))
        store.putString("theme", "light")
        assertEquals(future, storage.value)
    }

    @Test
    fun `legacy settings object with non-object payload fails closed`() {
        val storage = FakeStorage("""[1,2,3]""")
        val store = JsonSettingsStore(storage)

        assertTrue(store.keys().isEmpty())
        assertEquals("""[1,2,3]""", storage.value)
    }

    @Test
    fun `failed backup keeps original and a retry migrates`() {
        val legacy = """{"theme":"dark"}"""
        val storage = FakeStorage(legacy)
        storage.failIo = true

        val store = JsonSettingsStore(storage)
        assertNull(store.getString("theme"))
        store.putString("extra", "1")
        assertEquals(legacy, storage.value)

        storage.failIo = false
        val retried = JsonSettingsStore(storage)
        assertEquals("dark", retried.getString("theme"))
        assertEquals(setOf("theme"), dataKeys(storage.value))
    }
}
