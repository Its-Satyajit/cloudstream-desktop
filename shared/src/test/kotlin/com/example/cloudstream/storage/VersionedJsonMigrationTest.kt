package com.example.cloudstream.storage

import com.example.cloudstream.bookmarks.BookmarkEntry
import com.example.cloudstream.bookmarks.PersistedBookmarkRepository
import com.example.cloudstream.plugins.DownloadedPlugin
import com.example.cloudstream.plugins.PluginDownloadStore
import com.example.cloudstream.plugins.RepositoryStore
import com.example.cloudstream.watchhistory.MediaType
import com.example.cloudstream.watchhistory.PersistedWatchHistoryRepository
import com.example.cloudstream.watchhistory.PlaybackPosition
import com.example.cloudstream.watchhistory.WatchHistoryStorage
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private class MemStorage(private var value: String? = null) : WatchHistoryStorage {
    var writes: Int = 0
    var backup: String? = null
    override fun read(): String? = value
    override fun write(content: String): Boolean { writes++; value = content; return true }
    override fun backupLegacyIfNeeded(legacyContent: String): Boolean { if (backup == null) backup = legacyContent; return true }
    fun raw(): String? = value
    fun setRaw(v: String?) { value = v }
}

class VersionedJsonMigrationTest {

    @Test
    fun `repository store migrates legacy array and preserves data`() {
        val storage = MemStorage("""[{"url":"https://example.com/repo.json","name":"Repo","enabled":true,"addedAt":1}]""")
        val store = RepositoryStore(storage)

        val listed = store.list()
        assertEquals(1, listed.size)
        assertEquals("Repo", listed.first().name)
        // migrated to v1 envelope
        val raw = storage.raw().orEmpty()
        assertTrue(raw.contains("\"schemaVersion\":1"))
        assertTrue(raw.contains("\"data\""))
        assertEquals("""[{"url":"https://example.com/repo.json","name":"Repo","enabled":true,"addedAt":1}]""", storage.backup)

        // idempotent: second load keeps data
        val store2 = RepositoryStore(storage)
        assertEquals(1, store2.list().size)
    }

    @Test
    fun `repository store does not overwrite corrupt or future schema`() {
        val corrupt = "{not json"
        val storage = MemStorage(corrupt)
        val store = RepositoryStore(storage)
        assertTrue(store.list().isEmpty())
        // attempt to write should be blocked
        store.add("https://example.com/new.json", "New")
        assertEquals(corrupt, storage.raw())

        val future = """{"schemaVersion":99,"data":[]}"""
        val storage2 = MemStorage(future)
        val store2 = RepositoryStore(storage2)
        assertTrue(store2.list().isEmpty())
        store2.add("https://example.com/new.json", "New")
        assertEquals(future, storage2.raw())
    }

    @Test
    fun `plugin download store migrates legacy and blocks corrupt overwrite`() {
        val storage = MemStorage("""[{"internalName":"Demo","name":"Demo","version":1,"repositoryUrl":"https://r","sourceUrl":"https://r/a.cs3","filePath":"/tmp/a.cs3","sha256":"abc","fileSize":1,"state":"DOWNLOADED","downloadedAt":5,"statusLabel":"Downloaded (not activated)"}]""")
        val store = PluginDownloadStore(storage)
        val listed = store.list()
        assertEquals(1, listed.size)
        assertEquals("Demo", listed.first().internalName)
        assertTrue(storage.raw().orEmpty().contains("\"schemaVersion\":1"))

        val corrupt = MemStorage("[]oops")
        val bad = PluginDownloadStore(corrupt)
        assertTrue(bad.list().isEmpty())
        bad.upsert(DownloadedPlugin(internalName="X", name="X", repositoryUrl="r", filePath="p"))
        assertEquals("[]oops", corrupt.raw())
    }

    @Test
    fun `watch history migrates legacy and preserves entries`() = runBlocking {
        val legacy = """[{"id":"m1","title":"Movie","progress":50,"thumbnailUrl":"","lastWatchedAt":100,"type":"OTHER","positionMs":5000,"durationMs":10000}]"""
        val storage = MemStorage(legacy)
        val repo = PersistedWatchHistoryRepository(storage)
        val items = repo.loadResumeState()
        assertEquals(1, items.size)
        assertEquals("m1", items.first().id)
        assertTrue(storage.raw().orEmpty().contains("\"schemaVersion\":1"))
        assertEquals(legacy, storage.backup)

        // restart reads migrated data
        val repo2 = PersistedWatchHistoryRepository(storage)
        assertEquals(1, repo2.loadResumeState().size)

        // normal operation after migration
        repo2.saveWatchProgress("m2", "Movie 2", PlaybackPosition(1000, 2000), null, MediaType.OTHER)
        val repo3 = PersistedWatchHistoryRepository(storage)
        assertEquals(2, repo3.loadResumeState().size)
    }

    @Test
    fun `bookmark store migrates legacy and blocks future schema`() = runBlocking {
        val legacy = """[{"id":"b1","name":"B","url":"https://e.com/b1","apiName":"Demo","addedAt":1}]"""
        val storage = MemStorage(legacy)
        val repo = PersistedBookmarkRepository(storage)
        assertTrue(repo.isBookmarked("b1"))
        assertTrue(storage.raw().orEmpty().contains("\"schemaVersion\":1"))

        val future = MemStorage("""{"schemaVersion":2,"data":[{"id":"b2","name":"B2","url":"https://e.com/b2","apiName":"Demo","addedAt":1}]}""")
        val repo2 = PersistedBookmarkRepository(future)
        assertFalse(repo2.isBookmarked("b2"))
        // must not overwrite
        repo2.addBookmark(BookmarkEntry(id = "b3", name = "B3", url = "https://e.com/b3", apiName = "Demo"))
        assertFalse(repo2.getAll().any { it.id == "b3" })
    }

    @Test
    fun `bookmark store fails closed on malformed json and keeps original bytes`() = runBlocking {
        val storage = MemStorage("nope")
        val repo = PersistedBookmarkRepository(storage)
        assertTrue(repo.getAll().isEmpty())
        repo.addBookmark(BookmarkEntry(id = "b1", name = "B1", url = "https://e.com/b1", apiName = "Demo"))
        assertEquals("nope", storage.raw())
        assertNull(storage.backup)
    }

    @Test
    fun `bookmark store fails closed on valid json with unknown shape`() = runBlocking {
        val unknown = """{"entries":[],"schemaVersion":"one"}"""
        val storage = MemStorage(unknown)
        val repo = PersistedBookmarkRepository(storage)
        assertTrue(repo.getAll().isEmpty())
        repo.addBookmark(BookmarkEntry(id = "b1", name = "B1", url = "https://e.com/b1", apiName = "Demo"))
        assertEquals(unknown, storage.raw())
    }

    @Test
    fun `repository store fails closed on valid json with unknown shape`() {
        val unknown = """{"repos":[{"url":"https://example.com/repo.json"}]}"""
        val storage = MemStorage(unknown)
        val store = RepositoryStore(storage)
        assertTrue(store.list().isEmpty())
        store.add("https://example.com/new.json", "New")
        assertEquals(unknown, storage.raw())
    }

    @Test
    fun `plugin download store fails closed on valid json with unknown shape`() {
        val unknown = """{"plugins":[],"schemaVersion":1.5}"""
        val storage = MemStorage(unknown)
        val store = PluginDownloadStore(storage)
        assertTrue(store.list().isEmpty())
        store.upsert(DownloadedPlugin(internalName = "X", name = "X", repositoryUrl = "r", filePath = "p"))
        assertEquals(unknown, storage.raw())
    }
}
