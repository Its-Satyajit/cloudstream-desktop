package com.example.cloudstream.plugins

import com.example.cloudstream.watchhistory.WatchHistoryStorage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private class MemStorage(private var value: String? = null) : WatchHistoryStorage {
    override fun read(): String? = value
    override fun write(content: String): Boolean { value = content; return true }
}

class PluginDownloadStoreTest {
    @Test
    fun `upsert find remove and corrupt recovery`() {
        val storage = MemStorage()
        val store = PluginDownloadStore(storage)
        val entry = DownloadedPlugin(internalName = "Demo", name = "Demo", repositoryUrl = "https://example.com/repo.json", filePath = "/tmp/demo.cs3")
        store.upsert(entry)
        assertEquals("/tmp/demo.cs3", store.find("Demo", "https://example.com/repo.json")?.filePath)
        store.remove("Demo", "https://example.com/repo.json")
        assertTrue(store.list().isEmpty())

        storage.write("not-json")
        assertTrue(store.list().isEmpty())
    }
}
