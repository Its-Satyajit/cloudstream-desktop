// CloudStream Desktop - Watch History Module
// Ported from upstream: com.lagradost.cloudstream3.utils

package com.example.cloudstream.watchhistory

import kotlinx.serialization.Serializable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.datetime.Instant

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
    val type: MediaType = MediaType.OTHER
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

/**
 * In-memory repository for watch history with coroutine support
 */
class InMemoryWatchHistoryRepository {
    private val watchHistoryEntries = mutableListOf<WatchHistoryEntry>()
    private val _resumeState = MutableStateFlow<List<ResumeWatchingResult>>(emptyList())
    
    val resumeState: StateFlow<List<ResumeWatchingResult>> = _resumeState
    
    /**
     * Save watch progress for a media item
     */
    suspend fun saveWatchProgress(
        id: String,
        title: String,
        position: PlaybackPosition,
        thumbnailUrl: String? = null,
        type: MediaType = MediaType.OTHER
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
            type = type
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
    suspend fun loadResumeState(): List<ResumeWatchingResult> {
        return _resumeState.value
    }
    
    /**
     * Load all resume state IDs
     */
    suspend fun getAllResumeStateIds(): Set<String> {
        return _resumeState.value.map { it.id }.toSet()
    }
    
    /**
     * Get last watched position for an item
     */
    suspend fun getLastWatched(id: String): PlaybackPosition? {
        val entry = watchHistoryEntries.find { it.id == id } ?: return null
        val position = entry.lastWatchedAt ?: return null
        val duration = entry.totalEpisodes?.toLong()?.let { it * 60000 } ?: return null // Assume 1 min per episode
        return PlaybackPosition(position, duration, position)
    }
    
    /**
     * Remove a single item from continue watching/history.
     */
    suspend fun deleteItem(id: String) {
        watchHistoryEntries.removeAll { it.id == id }
        _resumeState.value = _resumeState.value.filterNot { it.id == id }
    }

    /**
     * Clear all history
     */
    suspend fun clearHistory() {
        watchHistoryEntries.clear()
        _resumeState.value = emptyList()
    }
}