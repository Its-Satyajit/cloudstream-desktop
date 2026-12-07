// CloudStream Desktop - Watch History Module
// Ported from upstream: com.lagradost.cloudstream3.utils

package com.example.cloudstream.watchhistory

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/**
 * Represents the current playback position for a media item
 * Based on upstream PosDur class
 */
@Serializable
data class PlaybackPosition(
    val duration: Long = 0L,      // Total media duration in milliseconds
    val position: Long = 0L       // Current position in milliseconds
) {
    /**
     * Get progress as a float between 0.0 and 1.0
     * Ported from: ResultEpisode.getWatchProgress()
     */
    fun getWatchProgress(): Float {
        if (duration <= 0) return 0f
        val positionSeconds = position / 1000.0
        val durationSeconds = duration / 1000.0
        return (positionSeconds / durationSeconds).coerceIn(0f, 1f)
    }
    
    /**
     * Check if media should be shown in continue watching list
     * From upstream: if (ep.getWatchProgress() > 0.9)
     */
    fun shouldShowInContinueWatching(): Boolean {
        return getWatchProgress() >= 0.1f // Show if watched at least 10%
    }
}

/**
 * ResumeWatchingResult - Information needed for TV/Android TV continue watching
 * Based on upstream DataStoreHelper.ResumeWatchingResult
 */
@Serializable
data class ResumeWatchingResult(
    val name: String,
    val url: String,
    val apiName: String,
    val type: String? = null,
    val posterUrl: String? = null,
    val watchPos: PlaybackPosition? = null,
    val id: Int? = null,
    val parentId: Int? = null,
    val episode: Int? = null,
    val season: Int? = null,
    val isFromDownload: Boolean = false,
    val quality: String? = null,
    val posterHeaders: Map<String, String>? = null
) {
    /**
     * Create a unique identifier for this media item
     * Used for tracking continue watching entries
     */
    fun createMediaId(): String {
        return "${id}|${apiName}|${url}"
    }
    
    companion object {
        /**
         * Create a ResumeWatchingResult from watch position data
         */
        fun create(
            name: String,
            url: String,
            apiName: String,
            id: Int?,
            parentId: Int? = null,
            episode: Int? = null,
            season: Int? = null,
            watchPos: PlaybackPosition? = null
        ): ResumeWatchingResult {
            return ResumeWatchingResult(
                name = name,
                url = url,
                apiName = apiName,
                id = id,
                parentId = parentId,
                episode = episode,
                season = season,
                watchPos = watchPos,
                type = null,
                posterUrl = null,
                isFromDownload = false,
                quality = null,
                posterHeaders = null
            )
        }
    }
}

/**
 * WatchHistoryRepository - Manages continue watching data
 * This is a simplified version for Desktop; full implementation will depend on
 * the platform adapter layer
 */
interface WatchHistoryRepository {
    /**
     * Get all entries to show in continue watching list
     */
    suspend fun getAllResumeStateIds(): List<ResumeWatchingResult>
    
    /**
     * Get the last watched time for a specific media item
     */
    suspend fun getLastWatched(id: Int): PlaybackPosition?
    
    /**
     * Save watch progress for a media item
     */
    suspend fun saveWatchProgress(id: Int, position: PlaybackPosition)
    
    /**
     * Clear watch history for a media item
     */
    suspend fun clearHistory(id: Int)
}

/**
 * Default implementation placeholder
 * Will be implemented by platform-specific adapters
 */
class InMemoryWatchHistoryRepository : WatchHistoryRepository {
    private val history = mutableMapOf<Int, PlaybackPosition>()
    
    override suspend fun getAllResumeStateIds(): List<ResumeWatchingResult> {
        return emptyList() // Not implemented yet
    }
    
    override suspend fun getLastWatched(id: Int): PlaybackPosition? {
        return history[id]
    }
    
    override suspend fun saveWatchProgress(id: Int, position: PlaybackPosition) {
        history[id] = position
    }
    
    override suspend fun clearHistory(id: Int) {
        history.remove(id)
    }
}

/**
 * Extension function to check if progress is near completion
 * Ported from upstream logic
 */
fun Float.isNearCompletion(threshold: Float = 0.9f): Boolean {
    return this >= threshold
}