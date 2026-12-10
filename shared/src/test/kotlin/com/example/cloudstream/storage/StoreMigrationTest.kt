package com.example.cloudstream.storage

import com.example.cloudstream.bookmarks.BookmarkEntry
import com.example.cloudstream.bookmarks.PersistedBookmarkRepository
import com.example.cloudstream.content.ContentType
import com.example.cloudstream.plugins.DownloadedPlugin
import com.example.cloudstream.plugins.PluginDownloadStore
import com.example.cloudstream.plugins.RepositoryStore
import com.example.cloudstream.watchhistory.MediaType
import com.example.cloudstream.watchhistory.PersistedWatchHistoryRepository
import com.example.cloudstream.watchhistory.PlaybackPosition
import com.example.cloudstream.watchhistory.WatchHistoryStorage
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test

/**
 * S8: v0 -> v1 envelope migration matrix for every shared persistent store.
 * Pins the documented contract in docs/storage-schema.md.
 */
class StoreMigrationTest {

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

    private fun dataOf(value: String?): JsonArray {
        val obj = Json.parseToJsonElement(value!!).jsonObject
        assertEquals(1, obj.getValue("schemaVersion").jsonPrimitive.content.toInt())
        return obj.getValue("data").jsonArray
    }

    private fun idsOf(value: String?): List<String> =
        dataOf(value).map { it.jsonObject.getValue("id").jsonPrimitive.content }

    private val watchHistoryLegacyRecords = listOf(
        """{"id":"a","title":"A","progress":50,"thumbnailUrl":"","lastWatchedAt":1000,"type":"ANIME","positionMs":5000,"durationMs":10000}""",
        """{"id":"b","title":"B","progress":10,"thumbnailUrl":"","lastWatchedAt":2000,"type":"OTHER","positionMs":1000,"durationMs":10000}""",
        """{"id":"c","title":"C","progress":0,"thumbnailUrl":"","lastWatchedAt":3000,"type":"MANGA","positionMs":0,"durationMs":0}""",
    )

    private fun watchHistoryLegacy(vararg extraRecords: String): String =
        (watchHistoryLegacyRecords + extraRecords.toList()).joinToString(prefix = "[", postfix = "]")

    @Test
    fun `watch history migrates legacy preserving records`() = runTest {
        val legacy = watchHistoryLegacy()
        val storage = FakeStorage(legacy)

        val repository = PersistedWatchHistoryRepository(storage)
        assertEquals(5000L, repository.getLastWatched("a")?.position)
        assertEquals(10000L, repository.getLastWatched("a")?.duration)
        assertEquals(1000L, repository.getLastWatched("b")?.position)
        assertEquals(listOf("a", "b", "c"), idsOf(storage.value))
        assertEquals(listOf(legacy), storage.backups)

        // Idempotent: reopening an already-versioned store neither re-backs up nor rewrites.
        val writesAfterMigration = storage.writeCount
        val reopened = PersistedWatchHistoryRepository(storage)
        assertEquals(5000L, reopened.getLastWatched("a")?.position)
        assertEquals(1, storage.backups.size)
        assertEquals(writesAfterMigration, storage.writeCount)

        // Normal operations still work after migration and are persisted in the envelope.
        reopened.saveWatchProgress(
            id = "d",
            title = "D",
            position = PlaybackPosition(position = 1000L, duration = 4000L, timestamp = 4000L),
            thumbnailUrl = null,
            type = MediaType.OTHER
        )
        assertEquals(listOf("a", "b", "c", "d"), idsOf(storage.value))
        assertEquals(
            5000L,
            dataOf(storage.value).first { it.jsonObject["id"]!!.jsonPrimitive.content == "a" }
                .jsonObject.getValue("positionMs").jsonPrimitive.content.toLong()
        )
    }

    @Test
    fun `watch history preserves valid records with unknown fields`() = runTest {
        val legacy = watchHistoryLegacy("""{"id":"z","title":"Z","progress":5,"thumbnailUrl":"","futureField":42,"positionMs":1,"durationMs":2}""")
        val storage = FakeStorage(legacy)
        val repository = PersistedWatchHistoryRepository(storage)

        assertEquals(1L, repository.getLastWatched("z")?.position)
        // Record "a" carries positionMs 5000 in the legacy fixture; migration must not rescale it.
        assertEquals(5000L, repository.getLastWatched("a")?.position)
        assertEquals(listOf("a", "b", "c", "z"), idsOf(storage.value))
    }

    @Test
    fun `watch history fails closed on malformed json and preserves file`() = runTest {
        val storage = FakeStorage("not-json{")
        val repository = PersistedWatchHistoryRepository(storage)

        assertTrue(repository.getAllResumeStateIds().isEmpty())
        repository.saveWatchProgress("x", "X", PlaybackPosition(1L, 2L, 3L), null, MediaType.OTHER)
        assertEquals("not-json{", storage.value)
        assertTrue(storage.backups.isEmpty())
    }

    @Test
    fun `watch history fails closed on future version and preserves file`() = runTest {
        val future = """{"schemaVersion":99,"data":[{"id":"a","title":"A","progress":1,"thumbnailUrl":""}]}"""
        val storage = FakeStorage(future)
        val repository = PersistedWatchHistoryRepository(storage)

        assertTrue(repository.getAllResumeStateIds().isEmpty())
        repository.saveWatchProgress("x", "X", PlaybackPosition(1L, 2L, 3L), null, MediaType.OTHER)
        assertEquals(future, storage.value)
    }

    @Test
    fun `watch history fails closed when a legacy record is undecodable`() = runTest {
        // One record missing a required field fails strict decoding; nothing is discarded silently.
        val legacy = """[{"id":"a","title":"A","progress":50,"thumbnailUrl":""},{"id":"b"}]"""
        val storage = FakeStorage(legacy)
        val repository = PersistedWatchHistoryRepository(storage)

        assertTrue(repository.getAllResumeStateIds().isEmpty())
        assertEquals(legacy, storage.value)
    }

    @Test
    fun `watch history keeps original when backup and write fail then migrates on retry`() = runTest {
        val legacy = watchHistoryLegacy()
        val storage = FakeStorage(legacy)
        storage.failIo = true

        val repository = PersistedWatchHistoryRepository(storage)
        assertTrue(repository.getAllResumeStateIds().isEmpty())
        assertEquals(legacy, storage.value)
        repository.saveWatchProgress("x", "X", PlaybackPosition(1L, 2L, 3L), null, MediaType.OTHER)
        assertEquals(legacy, storage.value)

        storage.failIo = false
        val retried = PersistedWatchHistoryRepository(storage)
        assertEquals(setOf("a", "b", "c"), retried.getAllResumeStateIds())
        assertEquals(listOf("a", "b", "c"), idsOf(storage.value))
    }

    @Test
    fun `bookmarks migrate legacy preserving records`() = runTest {
        val legacy = """[{"id":"m1","name":"Movie","url":"https://e.com/m1","apiName":"Demo","posterUrl":"","addedAt":10},
           {"id":"m2","name":"Show","url":"https://e.com/m2","apiName":"Demo","addedAt":20}]"""
        val storage = FakeStorage(legacy)

        val repository = PersistedBookmarkRepository(storage)
        assertTrue(repository.isBookmarked("m1"))
        assertTrue(repository.isBookmarked("m2"))
        assertEquals(setOf("m1", "m2"), idsOf(storage.value).toSet())
        assertEquals(1, storage.backups.size)

        val writesAfterMigration = storage.writeCount
        val reopened = PersistedBookmarkRepository(storage)
        assertTrue(reopened.isBookmarked("m1"))
        assertTrue(reopened.isBookmarked("m2"))
        assertEquals(writesAfterMigration, storage.writeCount)
        assertEquals(1, storage.backups.size)

        reopened.addBookmark(BookmarkEntry(id = "m3", name = "New", url = "https://e.com/m3", apiName = "Demo"))
        assertEquals(3, idsOf(storage.value).size)
    }

    @Test
    fun `bookmarks fail closed on malformed and future version`() = runTest {
        val malformed = FakeStorage("nope")
        val malformedRepo = PersistedBookmarkRepository(malformed)
        assertTrue(malformedRepo.getAll().isEmpty())
        malformedRepo.addBookmark(BookmarkEntry(id = "x", name = "X", url = "u", apiName = "Demo"))
        assertEquals("nope", malformed.value)

        val future = """{"schemaVersion":7,"data":[{"id":"m1","name":"Movie","url":"u","apiName":"Demo"}]}"""
        val futureStorage = FakeStorage(future)
        val futureRepo = PersistedBookmarkRepository(futureStorage)
        assertTrue(futureRepo.getAll().isEmpty())
        futureRepo.addBookmark(BookmarkEntry(id = "x", name = "X", url = "u", apiName = "Demo"))
        assertEquals(future, futureStorage.value)
    }

    @Test
    fun `repositories migrate legacy preserving records`() {
        val legacy = """[{"url":"https://e.com/repo.json","name":"One","enabled":true,"addedAt":10},
           {"url":"https://e.com/two.json","name":"Two","enabled":false,"addedAt":20}]"""
        val storage = FakeStorage(legacy)

        val store = RepositoryStore(storage)
        assertEquals(listOf("https://e.com/two.json", "https://e.com/repo.json"), store.list().map { it.url })
        assertEquals(2, dataOf(storage.value).size)
        assertEquals(1, storage.backups.size)
        assertFalse(store.list().first { it.url == "https://e.com/two.json" }.enabled)

        val writesAfterMigration = storage.writeCount
        assertEquals(2, RepositoryStore(storage).list().size)
        assertEquals(writesAfterMigration, storage.writeCount)

        assertEquals(3, store.add("https://e.com/three.json", "Three").size)
    }

    @Test
    fun `repositories fail closed on malformed and future version`() {
        val malformed = FakeStorage("{oops")
        val malformedStore = RepositoryStore(malformed)
        assertTrue(malformedStore.list().isEmpty())
        malformedStore.add("https://e.com/added.json")
        assertEquals("{oops", malformed.value)

        val future = """{"schemaVersion":42,"data":[{"url":"https://e.com/repo.json"}]}"""
        val futureStorage = FakeStorage(future)
        val futureStore = RepositoryStore(futureStorage)
        assertTrue(futureStore.list().isEmpty())
        futureStore.add("https://e.com/added.json")
        assertEquals(future, futureStorage.value)
    }

    @Test
    fun `plugin downloads migrate legacy preserving records`() {
        val legacy = """[{"internalName":"Demo","name":"Demo","version":11,"repositoryUrl":"https://e.com/repo.json","sourceUrl":"https://e.com/demo.cs3","filePath":"/tmp/demo.cs3","sha256":"aa","fileSize":12,"state":"DOWNLOADED","downloadedAt":10,"statusLabel":"Downloaded (not activated)"}]"""
        val storage = FakeStorage(legacy)

        val store = PluginDownloadStore(storage)
        assertEquals("/tmp/demo.cs3", store.find("Demo", "https://e.com/repo.json")?.filePath)
        assertEquals(11, dataOf(storage.value).first().jsonObject.getValue("version").jsonPrimitive.content.toInt())
        assertEquals(1, storage.backups.size)

        val writesAfterMigration = storage.writeCount
        assertEquals(1, PluginDownloadStore(storage).list().size)
        assertEquals(writesAfterMigration, storage.writeCount)

        store.upsert(
            DownloadedPlugin(
                internalName = "Other",
                name = "Other",
                repositoryUrl = "https://e.com/repo.json",
                filePath = "/tmp/other.cs3"
            )
        )
        assertEquals(2, dataOf(storage.value).size)
    }

    @Test
    fun `plugin downloads fail closed on malformed and future version`() {
        val malformed = FakeStorage("garbage")
        val malformedStore = PluginDownloadStore(malformed)
        assertTrue(malformedStore.list().isEmpty())
        malformedStore.upsert(DownloadedPlugin(internalName = "Demo", name = "Demo", filePath = "/tmp/d.cs3"))
        assertEquals("garbage", malformed.value)

        val future = """{"schemaVersion":5,"data":[{"internalName":"Demo","name":"Demo","filePath":"/tmp/d.cs3"}]}"""
        val futureStorage = FakeStorage(future)
        val futureStore = PluginDownloadStore(futureStorage)
        assertTrue(futureStore.list().isEmpty())
        futureStore.upsert(DownloadedPlugin(internalName = "Demo", name = "Demo", filePath = "/tmp/d.cs3"))
        assertEquals(future, futureStorage.value)
    }

    @Test
    fun `bookmarks migrate empty legacy array`() = runTest {
        val storage = FakeStorage("[]")

        val repository = PersistedBookmarkRepository(storage)
        assertTrue(repository.getAll().isEmpty())
        assertTrue(dataOf(storage.value).isEmpty())
        assertEquals(listOf("[]"), storage.backups)

        val reopened = PersistedBookmarkRepository(storage)
        assertTrue(reopened.getAll().isEmpty())
        assertEquals(1, storage.backups.size)
        repository.addBookmark(BookmarkEntry(id = "m1", name = "Movie", url = "https://e.com/m1", apiName = "Demo"))
        assertEquals(listOf("m1"), idsOf(storage.value))
    }

    @Test
    fun `bookmarks fail closed when a legacy record is undecodable`() = runTest {
        // Second record is missing name/url/apiName: strict decoding fails for the whole store.
        val legacy = """[{"id":"m1","name":"Movie","url":"https://e.com/m1","apiName":"Demo"},{"id":"m2"}]"""
        val storage = FakeStorage(legacy)

        val repository = PersistedBookmarkRepository(storage)
        assertTrue(repository.getAll().isEmpty())
        repository.addBookmark(BookmarkEntry(id = "m3", name = "New", url = "https://e.com/m3", apiName = "Demo"))
        assertEquals(legacy, storage.value)
        assertEquals(listOf(legacy), storage.backups)
    }

    @Test
    fun `bookmarks round trip fields ordering and identifiers`() = runTest {
        val legacy = """[{"id":"m1","name":"Movie","url":"https://e.com/m1","apiName":"Demo","posterUrl":"https://e.com/p1.jpg","type":"MOVIE","addedAt":10},
           {"id":"m2","name":"Show","url":"https://e.com/m2","apiName":"OtherApi","posterUrl":null,"type":"TV_SERIES","addedAt":20}]"""
        val storage = FakeStorage(legacy)

        PersistedBookmarkRepository(storage)
        val data = dataOf(storage.value).map { it.jsonObject }
        // File order is the legacy insertion order; identifiers are untouched.
        assertEquals(listOf("m1", "m2"), data.map { it.getValue("id").jsonPrimitive.content })
        assertEquals("https://e.com/p1.jpg", data[0].getValue("posterUrl").jsonPrimitive.content)
        assertEquals("MOVIE", data[0].getValue("type").jsonPrimitive.content)
        assertEquals("10", data[0].getValue("addedAt").jsonPrimitive.content)

        val writesAfterMigration = storage.writeCount
        val reloaded = PersistedBookmarkRepository(storage).getAll()
        assertEquals(writesAfterMigration, storage.writeCount)
        // Repository view sorts newest first, as before migration.
        assertEquals(listOf("m2", "m1"), reloaded.map { it.id })
        assertEquals("OtherApi", reloaded.first().apiName)
        assertEquals("https://e.com/m2", reloaded.first().url)
        assertNull(reloaded.first().posterUrl)
        assertEquals(ContentType.TV_SERIES, reloaded.first().type)
        assertEquals(20L, reloaded.first().addedAt)
        assertEquals("Movie", reloaded.last().name)
        assertEquals(ContentType.MOVIE, reloaded.last().type)
    }

    @Test
    fun `bookmarks keep original when a valid object has unknown shape`() = runTest {
        val storage = FakeStorage("""{"bookmarks":[{"id":"m1"}]}""")

        val repository = PersistedBookmarkRepository(storage)
        assertTrue(repository.getAll().isEmpty())
        repository.addBookmark(BookmarkEntry(id = "x", name = "X", url = "u", apiName = "Demo"))
        assertEquals("""{"bookmarks":[{"id":"m1"}]}""", storage.value)
    }

    @Test
    fun `watch history keeps millisecond positions across migration and reload`() = runTest {
        val legacy = watchHistoryLegacy(
            """{"id":"one","title":"One ms","progress":1,"thumbnailUrl":"","lastWatchedAt":4000,"type":"OTHER","positionMs":1,"durationMs":10000}""",
            """{"id":"real","title":"Realistic","progress":66,"thumbnailUrl":"","lastWatchedAt":5000,"type":"ANIME","positionMs":2491000,"durationMs":3742000}"""
        )
        val storage = FakeStorage(legacy)

        val repository = PersistedWatchHistoryRepository(storage)
        assertEquals(1L, repository.getLastWatched("one")?.position)
        assertEquals(10000L, repository.getLastWatched("one")?.duration)
        assertEquals(2491000L, repository.getLastWatched("real")?.position)
        assertEquals(3742000L, repository.getLastWatched("real")?.duration)

        val migrated = dataOf(storage.value).associate { element ->
            val obj = element.jsonObject
            // kotlinx.serialization omits defaulted values, so read the field defensively.
            obj.getValue("id").jsonPrimitive.content to (obj["positionMs"]?.jsonPrimitive?.content ?: "0")
        }
        assertEquals(
            mapOf(
                "a" to "5000",
                "b" to "1000",
                "c" to "0",
                "one" to "1",
                "real" to "2491000",
            ),
            migrated
        )
        assertEquals(
            "10000",
            dataOf(storage.value).first { it.jsonObject.getValue("id").jsonPrimitive.content == "one" }
                .jsonObject.getValue("durationMs").jsonPrimitive.content
        )

        val writesAfterMigration = storage.writeCount
        val reopened = PersistedWatchHistoryRepository(storage)
        assertEquals(writesAfterMigration, storage.writeCount)
        assertEquals(1L, reopened.getLastWatched("one")?.position)
        assertEquals(5000L, reopened.getLastWatched("a")?.position)
        assertEquals(2491000L, reopened.getLastWatched("real")?.position)

        reopened.saveWatchProgress(
            id = "live",
            title = "Live",
            position = PlaybackPosition(position = 7000L, duration = 0L, timestamp = 9000L),
            thumbnailUrl = null,
            type = MediaType.OTHER
        )
        val afterWrite = dataOf(storage.value).associate {
            it.jsonObject.getValue("id").jsonPrimitive.content to it.jsonObject.getValue("positionMs").jsonPrimitive.content
        }
        assertEquals("7000", afterWrite["live"])
        assertEquals(7000L, PersistedWatchHistoryRepository(storage).getLastWatched("live")?.position)
    }
}
