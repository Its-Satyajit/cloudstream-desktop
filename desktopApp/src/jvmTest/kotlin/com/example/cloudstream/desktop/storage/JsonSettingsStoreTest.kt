package com.example.cloudstream.desktop.storage

import com.example.cloudstream.watchhistory.WatchHistoryStorage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class JsonSettingsStoreTest {

    @Test
    fun storesAndReloadsValues() {
        val storage = InMemoryStorage()
        val store = JsonSettingsStore(storage)

        store.putString("theme", "dark")
        store.putBoolean("notifications", true)

        val reloaded = JsonSettingsStore(storage)
        assertEquals("dark", reloaded.getString("theme"))
        assertEquals(true, reloaded.getBoolean("notifications"))
        assertTrue(reloaded.keys().containsAll(setOf("theme", "notifications")))
    }

    @Test
    fun removeAndClearPersist() {
        val storage = InMemoryStorage()
        val store = JsonSettingsStore(storage)
        store.putString("a", "1")
        store.putString("b", "2")

        store.remove("a")
        val afterRemove = JsonSettingsStore(storage)
        assertNull(afterRemove.getString("a"))
        assertEquals("2", afterRemove.getString("b"))

        afterRemove.clear()
        val afterClear = JsonSettingsStore(storage)
        assertTrue(afterClear.keys().isEmpty())
    }
}

private class InMemoryStorage : WatchHistoryStorage {
    private var value: String? = null
    override fun read(): String? = value
    override fun write(content: String): Boolean {
        value = content
        return true
    }
}
