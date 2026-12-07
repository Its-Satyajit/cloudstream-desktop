package com.example.cloudstream.plugins

import com.example.cloudstream.watchhistory.WatchHistoryStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RepositoryStoreTest {
    private class MemoryStorage(private var value: String? = null) : WatchHistoryStorage {
        override fun read(): String? = value
        override fun write(content: String): Boolean {
            value = content
            return true
        }
    }

    @Test
    fun addListRemoveAndClear() {
        val store = RepositoryStore(MemoryStorage())

        val afterAdd = store.add("https://example.com/repo.json", "Example")
        assertEquals(1, afterAdd.size)
        assertEquals("Example", afterAdd.single().name)

        val afterSecond = store.add("https://example.com/other.json")
        assertEquals(2, afterSecond.size)
        assertTrue(afterSecond.any { it.url == "https://example.com/other.json" })

        val afterRemove = store.remove("https://example.com/repo.json")
        assertEquals(1, afterRemove.size)
        assertEquals("https://example.com/other.json", afterRemove.single().url)

        val cleared = store.clear()
        assertTrue(cleared.isEmpty())
    }

    @Test
    fun addRejectsBlankAndDedupesByUrl() {
        val store = RepositoryStore(MemoryStorage())
        assertFailsWith<IllegalArgumentException> { store.add("   ") }

        store.add("https://example.com/repo.json", "First")
        val updated = store.add("https://EXAMPLE.com/repo.json", "Renamed")

        assertEquals(1, updated.size)
        assertEquals("Renamed", updated.single().name)
    }

    @Test
    fun persistsAcrossInstances() {
        val storage = MemoryStorage()
        RepositoryStore(storage).add("https://example.com/repo.json", "Example")

        val loaded = RepositoryStore(storage).list()

        assertEquals(1, loaded.size)
        assertEquals("https://example.com/repo.json", loaded.single().url)
    }

    @Test
    fun importIndex_addsUniqueUrlsAndSkipsBlanks() {
        val storage = MemoryStorage()
        val store = RepositoryStore(storage)
        store.add("https://example.com/existing.json", "Existing")

        val repos = store.importIndex(
            listOf(
                RepositoryIndexEntry(url = "https://example.com/existing.json", verified = true),
                RepositoryIndexEntry(url = "https://example.com/new.json", verified = false),
                RepositoryIndexEntry(url = "  ", verified = false),
            )
        )

        assertEquals(2, repos.size)
        assertTrue(repos.any { it.url == "https://example.com/existing.json" && it.name == "Existing" })
        assertTrue(repos.any { it.url == "https://example.com/new.json" })
        val reloaded = RepositoryStore(storage).list()
        assertEquals(2, reloaded.size)
    }

    @Test
    fun setEnabled_togglesAndPersists() {
        val storage = MemoryStorage()
        val store = RepositoryStore(storage)
        store.add("https://example.com/repo.json", "Repo")

        val disabled = store.setEnabled("https://example.com/repo.json", false)
        assertFalse(disabled.single().enabled)

        val reloaded = RepositoryStore(storage).list()
        assertFalse(reloaded.single().enabled)
    }
}
