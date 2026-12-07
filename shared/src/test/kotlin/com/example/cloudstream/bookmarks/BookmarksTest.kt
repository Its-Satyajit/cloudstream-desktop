package com.example.cloudstream.bookmarks

import com.example.cloudstream.content.ContentType
import com.example.cloudstream.watchhistory.WatchHistoryStorage
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class MemoryStorage(initial: String? = null) : WatchHistoryStorage {
    private var value: String? = initial
    override fun read(): String? = value
    override fun write(content: String): Boolean { value = content; return true }
}

class BookmarksTest {
    @Test
    fun inMemory_addGetRemoveClear() = runTest {
        val repo = InMemoryBookmarkRepository()
        val entry = BookmarkEntry(id = "1", name = "Show", url = "https://example.com", apiName = "Demo")

        repo.addBookmark(entry)
        assertTrue(repo.isBookmarked("1"))
        assertEquals(listOf("Show"), repo.getAll().map { it.name })

        repo.removeBookmark("1")
        assertFalse(repo.isBookmarked("1"))
        assertTrue(repo.getAll().isEmpty())

        repo.addBookmark(entry)
        repo.clear()
        assertTrue(repo.getAll().isEmpty())
    }

    @Test
    fun persisted_loadsAndSaves() = runTest {
        val storage = MemoryStorage()
        val repo = PersistedBookmarkRepository(storage)
        repo.addBookmark(BookmarkEntry("a", "A", "u", "Demo", type = ContentType.MOVIE, addedAt = 1))
        repo.addBookmark(BookmarkEntry("b", "B", "u2", "Demo", type = ContentType.TV_SERIES, addedAt = 2))

        val reloaded = PersistedBookmarkRepository(storage)
        val all = reloaded.getAll()
        assertEquals(listOf("b", "a"), all.map { it.id }) // sorted desc by addedAt
        assertTrue(reloaded.isBookmarked("a"))

        reloaded.removeBookmark("a")
        val reloaded2 = PersistedBookmarkRepository(storage)
        assertEquals(listOf("b"), reloaded2.getAll().map { it.id })
    }
}
