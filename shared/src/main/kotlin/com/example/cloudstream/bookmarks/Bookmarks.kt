package com.example.cloudstream.bookmarks

import com.example.cloudstream.content.ContentType
import com.example.cloudstream.watchhistory.WatchHistoryStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class BookmarkEntry(
    val id: String,
    val name: String,
    val url: String,
    val apiName: String,
    val posterUrl: String? = null,
    val type: ContentType = ContentType.OTHER,
    val addedAt: Long = System.currentTimeMillis()
)

interface BookmarkRepository {
    val bookmarks: StateFlow<List<BookmarkEntry>>
    suspend fun addBookmark(entry: BookmarkEntry)
    suspend fun removeBookmark(id: String)
    suspend fun isBookmarked(id: String): Boolean
    suspend fun getAll(): List<BookmarkEntry>
    suspend fun clear()
}

class InMemoryBookmarkRepository : BookmarkRepository {
    private val entries = linkedMapOf<String, BookmarkEntry>()
    private val _bookmarks = MutableStateFlow<List<BookmarkEntry>>(emptyList())
    override val bookmarks: StateFlow<List<BookmarkEntry>> = _bookmarks

    override suspend fun addBookmark(entry: BookmarkEntry) {
        entries[entry.id] = entry
        publish()
    }

    override suspend fun removeBookmark(id: String) {
        entries.remove(id)
        publish()
    }

    override suspend fun isBookmarked(id: String): Boolean = entries.containsKey(id)

    override suspend fun getAll(): List<BookmarkEntry> = _bookmarks.value

    override suspend fun clear() {
        entries.clear()
        publish()
    }

    private fun publish() {
        _bookmarks.value = entries.values.sortedByDescending { it.addedAt }.toList()
    }
}

/**
 * File-persisted bookmark repository using the same JSON storage abstraction as watch history.
 */
class PersistedBookmarkRepository(
    private val storage: WatchHistoryStorage,
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
) : BookmarkRepository {
    private val entries = linkedMapOf<String, BookmarkEntry>()
    private val _bookmarks = MutableStateFlow<List<BookmarkEntry>>(emptyList())
    override val bookmarks: StateFlow<List<BookmarkEntry>> = _bookmarks
    private var persistEnabled: Boolean = true

    init {
        loadFromStorage()
    }

    override suspend fun addBookmark(entry: BookmarkEntry) {
        if (!persistEnabled) return
        entries[entry.id] = entry
        persist()
        publish()
    }

    override suspend fun removeBookmark(id: String) {
        if (!persistEnabled) return
        entries.remove(id)
        persist()
        publish()
    }

    override suspend fun isBookmarked(id: String): Boolean = entries.containsKey(id)

    override suspend fun getAll(): List<BookmarkEntry> = _bookmarks.value

    override suspend fun clear() {
        if (!persistEnabled) return
        entries.clear()
        persist()
        publish()
    }

    private fun loadFromStorage() {
        val raw = storage.read() ?: return
        val unwrapped = com.example.cloudstream.storage.VersionedJson.unwrapOrInvalid(raw)
        val dataText = when (unwrapped) {
            is com.example.cloudstream.storage.VersionedJson.UnwrapResult.Invalid -> {
                persistEnabled = false
                return // fail closed: preserve original file
            }
            is com.example.cloudstream.storage.VersionedJson.UnwrapResult.Legacy -> {
                // Recoverable copy first: the original file is only rewritten after it is saved aside.
                if (!storage.backupLegacyIfNeeded(raw)) { persistEnabled = false; return }
                val parsed = runCatching { json.decodeFromString<List<BookmarkEntry>>(unwrapped.data.toString()) }.getOrElse {
                    persistEnabled = false; return
                }
                entries.clear()
                parsed.forEach { entries[it.id] = it }
                publish()
                persist() // migrate idempotently
                return
            }
            is com.example.cloudstream.storage.VersionedJson.UnwrapResult.Versioned -> unwrapped.data.toString()
        }
        val loaded = runCatching { json.decodeFromString<List<BookmarkEntry>>(dataText) }.getOrElse {
            persistEnabled = false
            return
        }
        entries.clear()
        loaded.forEach { entries[it.id] = it }
        publish()
    }

    private fun publish() {
        _bookmarks.value = entries.values.sortedByDescending { it.addedAt }.toList()
    }

    private fun persist() {
        if (!persistEnabled) return
        val payload = json.encodeToJsonElement(
            kotlinx.serialization.builtins.ListSerializer(BookmarkEntry.serializer()),
            entries.values.toList()
        )
        storage.write(com.example.cloudstream.storage.VersionedJson.wrap(payload))
    }
}
