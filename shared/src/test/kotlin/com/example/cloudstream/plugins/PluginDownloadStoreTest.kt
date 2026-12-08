package com.example.cloudstream.plugins

import com.example.cloudstream.watchhistory.WatchHistoryStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PluginDownloadStoreTest {
    private class MemoryStorage(private var value: String? = null) : WatchHistoryStorage {
        override fun read(): String? = value
        override fun write(content: String): Boolean { value = content; return true }
    }

    @Test
    fun upsertFindRemoveAndPersist() {
        val storage = MemoryStorage()
        val store = PluginDownloadStore(storage)
        val rec = DownloadedPlugin(internalName = "Example", name = "Example", version = 1, repositoryUrl = "https://repo", sourceUrl = "https://repo/a.cs3", filePath = "/tmp/a.cs3", sha256 = "abc", fileSize = 10)
        store.upsert(rec)
        assertEquals("abc", store.find("Example", "https://repo")?.sha256)
        assertEquals(1, PluginDownloadStore(storage).list().size)

        val updated = rec.copy(version = 2, sha256 = "def")
        store.upsert(updated)
        val list = store.list()
        assertEquals(1, list.size)
        assertEquals(2, list.single().version)

        store.remove("Example", "https://repo")
        assertNull(store.find("Example", "https://repo"))
        assertTrue(store.list().isEmpty())
    }
}
