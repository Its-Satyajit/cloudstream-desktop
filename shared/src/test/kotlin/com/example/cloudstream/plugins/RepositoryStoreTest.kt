package com.example.cloudstream.plugins

import com.example.cloudstream.watchhistory.WatchHistoryStorage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private class InMemoryStorage(private var value: String? = null) : WatchHistoryStorage {
    override fun read(): String? = value
    override fun write(content: String): Boolean { value = content; return true }
}

class RepositoryStoreTest {
    @Test
    fun `add list remove and corrupt recovery`() {
        val storage = InMemoryStorage()
        val store = RepositoryStore(storage)

        val added = store.add("https://example.com/repo.json", "Example")
        assertEquals(1, added.size)
        assertEquals("https://example.com/repo.json", added.first().url)

        val listed = store.list()
        assertEquals("Example", listed.first().name)

        val removed = store.remove("https://example.com/repo.json")
        assertTrue(removed.isEmpty())

        storage.write("{not json")
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun `normalizeRepositoryUrl accepts https and rejects blank`() {
        assertEquals("https://example.com/r.json", normalizeRepositoryUrl("https://example.com/r.json"))
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException::class.java) {
            normalizeRepositoryUrl("   ")
        }
    }
}
