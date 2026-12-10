// CloudStream Desktop - Watch History Module
// Ported from upstream: com.lagradost.cloudstream3.utils

package com.example.cloudstream.watchhistory

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Media types for watch history entries
 */
@Serializable
enum class MediaType {
    ANIME,
    MANGA,
    OTHER
}

/**
 * Tracks watch progress position
 */
class PlaybackPosition(
    val position: Long,
    val duration: Long,
    val timestamp: Long = System.currentTimeMillis()
) {
    /**
     * Calculate progress as percentage (0-100)
     */
    val progress: Int
        get() {
            if (duration <= 0) return 0
            return ((position.toDouble() / duration.toDouble()) * 100).toInt().coerceIn(0, 100)
        }

    /**
     * Check if position is near completion (90%+)
     */
    fun isNearCompletion(threshold: Int = 90): Boolean {
        return progress >= threshold
    }
}

/**
 * Result of attempting to resume watching
 */
class ResumeWatchingResult(
    val id: String,
    val title: String,
    val position: PlaybackPosition,
    val thumbnailUrl: String? = null,
    val type: MediaType = MediaType.OTHER
) {
    /**
     * Check if the item is near completion
     */
    fun isNearCompletion(): Boolean = position.isNearCompletion()

    /**
     * Create from PlaybackPosition
     */
    companion object {
        fun fromPlaybackPosition(
            id: String,
            title: String,
            position: PlaybackPosition,
            thumbnailUrl: String? = null,
            type: MediaType = MediaType.OTHER
        ): ResumeWatchingResult {
            return ResumeWatchingResult(id, title, position, thumbnailUrl, type)
        }
    }
}

/**
 * Represents a watch history entry
 * Based on upstream WatchHistoryService data
 */
@Serializable
data class WatchHistoryEntry(
    val id: String,
    val title: String,
    val progress: Int,
    val totalEpisodes: Int? = null,
    val thumbnailUrl: String,
    val lastWatchedAt: Long? = null,
    val type: MediaType = MediaType.OTHER,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
) {
    /**
     * Check if this entry is in progress (watched but not completed)
     */
    fun getInProgress(): Boolean {
        return progress > 0 && progress < 100
    }
}

/**
 * Service for managing watch history
 */
class WatchHistoryService {
    private val history = mutableListOf<WatchHistoryEntry>()

    /**
     * Add an entry to watch history
     */
    fun add(entry: WatchHistoryEntry) {
        // Remove existing entry with same ID if present
        history.removeAll { it.id == entry.id }
        history.add(entry)
    }

    /**
     * Get all watch history entries
     */
    fun getAll(): List<WatchHistoryEntry> {
        return history.toList()
    }

    /**
     * Get entries that are in progress (not completed)
     */
    fun getInProgress(): List<WatchHistoryEntry> {
        return history.filter { it.getInProgress() }
    }

    /**
     * Clear all watch history
     */
    fun clear() {
        history.clear()
    }
}

interface WatchHistoryRepository {
    val resumeState: StateFlow<List<ResumeWatchingResult>>
    suspend fun saveWatchProgress(
        id: String,
        title: String,
        position: PlaybackPosition,
        thumbnailUrl: String? = null,
        type: MediaType = MediaType.OTHER
    )
    suspend fun loadResumeState(): List<ResumeWatchingResult>
    suspend fun getAllResumeStateIds(): Set<String>
    suspend fun getLastWatched(id: String): PlaybackPosition?
    suspend fun deleteItem(id: String)
    suspend fun clearHistory()
}

interface WatchHistoryStorage {
    fun read(): String?
    fun write(content: String): Boolean
    /** Best-effort backup before destructive migration. Default no-op for in-memory/fake stores. */
    fun backupLegacyIfNeeded(legacyContent: String): Boolean = true
}

/**
 * In-memory repository for watch history with coroutine support
 */
class InMemoryWatchHistoryRepository : WatchHistoryRepository {
    private val watchHistoryEntries = mutableListOf<WatchHistoryEntry>()
    private val _resumeState = MutableStateFlow<List<ResumeWatchingResult>>(emptyList())
    
    override val resumeState: StateFlow<List<ResumeWatchingResult>> = _resumeState
    
    /**
     * Save watch progress for a media item
     */
    override suspend fun saveWatchProgress(
        id: String,
        title: String,
        position: PlaybackPosition,
        thumbnailUrl: String?,
        type: MediaType
    ) {
        val resumeResult = ResumeWatchingResult.fromPlaybackPosition(
            id, title, position, thumbnailUrl, type
        )
        
        val entry = WatchHistoryEntry(
            id = id,
            title = title,
            progress = position.progress,
            totalEpisodes = null,
            thumbnailUrl = thumbnailUrl ?: "",
            lastWatchedAt = position.timestamp,
            type = type,
            positionMs = position.position,
            durationMs = position.duration
        )
        
        // Update history
        watchHistoryEntries.removeAll { it.id == id }
        watchHistoryEntries.add(entry)
        
        // Update resume state
        val currentState = _resumeState.value.toMutableList()
        currentState.removeAll { it.id == id }
        currentState.add(resumeResult)
        _resumeState.value = currentState.toList()
    }
    
    /**
     * Load all continue watching items
     */
    override suspend fun loadResumeState(): List<ResumeWatchingResult> {
        return _resumeState.value
    }
    
    /**
     * Load all resume state IDs
     */
    override suspend fun getAllResumeStateIds(): Set<String> {
        return _resumeState.value.map { it.id }.toSet()
    }
    
    /**
     * Get last watched position for an item
     */
    override suspend fun getLastWatched(id: String): PlaybackPosition? {
        val entry = watchHistoryEntries.find { it.id == id } ?: return null
        // durationMs == 0 means the duration is unknown (live/unfinished stream), not completed.
        return PlaybackPosition(entry.positionMs, entry.durationMs, entry.lastWatchedAt ?: System.currentTimeMillis())
    }
    
    /**
     * Remove a single item from continue watching/history.
     */
    override suspend fun deleteItem(id: String) {
        watchHistoryEntries.removeAll { it.id == id }
        _resumeState.value = _resumeState.value.filterNot { it.id == id }
    }

    /**
     * Clear all history
     */
    override suspend fun clearHistory() {
        watchHistoryEntries.clear()
        _resumeState.value = emptyList()
    }
}

/**
 * File-persisted repository for watch history.
 * Stores entries as JSON via [WatchHistoryStorage].
 */
class PersistedWatchHistoryRepository(
    private val storage: WatchHistoryStorage,
    private val json: Json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
) : WatchHistoryRepository {
    private val watchHistoryEntries = mutableListOf<WatchHistoryEntry>()
    private val _resumeState = MutableStateFlow<List<ResumeWatchingResult>>(emptyList())
    private var persistEnabled: Boolean = true

    override val resumeState: StateFlow<List<ResumeWatchingResult>> = _resumeState

    init {
        loadFromStorage()
    }

    override suspend fun saveWatchProgress(
        id: String,
        title: String,
        position: PlaybackPosition,
        thumbnailUrl: String?,
        type: MediaType
    ) {
        val entry = WatchHistoryEntry(
            id = id,
            title = title,
            progress = position.progress,
            totalEpisodes = null,
            thumbnailUrl = thumbnailUrl ?: "",
            lastWatchedAt = position.timestamp,
            type = type,
            positionMs = position.position,
            durationMs = position.duration
        )
        watchHistoryEntries.removeAll { it.id == id }
        watchHistoryEntries.add(entry)
        persist()
        publishResumeState()
    }

    override suspend fun loadResumeState(): List<ResumeWatchingResult> {
        return _resumeState.value
    }

    override suspend fun getAllResumeStateIds(): Set<String> {
        return _resumeState.value.map { it.id }.toSet()
    }

    override suspend fun getLastWatched(id: String): PlaybackPosition? {
        val entry = watchHistoryEntries.find { it.id == id } ?: return null
        // durationMs == 0 means the duration is unknown (live/unfinished stream), not completed.
        return PlaybackPosition(entry.positionMs, entry.durationMs, entry.lastWatchedAt ?: System.currentTimeMillis())
    }

    override suspend fun deleteItem(id: String) {
        watchHistoryEntries.removeAll { it.id == id }
        persist()
        publishResumeState()
    }

    override suspend fun clearHistory() {
        watchHistoryEntries.clear()
        persist()
        publishResumeState()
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
                if (!storage.backupLegacyIfNeeded(raw)) { persistEnabled = false; return }
                val parsed = runCatching { json.decodeFromString<List<WatchHistoryEntry>>(unwrapped.data.toString()) }.getOrElse {
                    persistEnabled = false; return
                }
                watchHistoryEntries.clear()
                watchHistoryEntries.addAll(parsed)
                publishResumeState()
                persist() // migrate idempotently
                return
            }
            is com.example.cloudstream.storage.VersionedJson.UnwrapResult.Versioned -> unwrapped.data.toString()
        }
        val loaded = runCatching { json.decodeFromString<List<WatchHistoryEntry>>(dataText) }.getOrElse {
            persistEnabled = false
            return
        }
        watchHistoryEntries.clear()
        watchHistoryEntries.addAll(loaded)
        publishResumeState()
    }

    private fun publishResumeState() {
        _resumeState.value = watchHistoryEntries
            .sortedByDescending { it.lastWatchedAt ?: 0L }
            .map { entry ->
                val duration = if (entry.durationMs > 0L) entry.durationMs else 1L
                val position = PlaybackPosition(entry.positionMs, duration, entry.lastWatchedAt ?: System.currentTimeMillis())
                ResumeWatchingResult.fromPlaybackPosition(
                    id = entry.id,
                    title = entry.title,
                    position = position,
                    thumbnailUrl = entry.thumbnailUrl,
                    type = entry.type
                )
            }
    }

    private fun persist() {
        if (!persistEnabled) return
        val payload = json.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(WatchHistoryEntry.serializer()), watchHistoryEntries.toList())
        storage.write(com.example.cloudstream.storage.VersionedJson.wrap(payload))
    }
}
