// CloudStream Desktop - Unit Tests for Watch History
// Testing the Continue Watching feature implementation

package com.example.cloudstream.watchhistory

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant

class WatchHistoryTest {
    
    @Test
    fun `test PlaybackPosition creation`() {
        val position = PlaybackPosition(
            position = 300_000L, // 5 minutes in ms
            duration = 600_000L,  // 10 minutes
            timestamp = 1_000_000L
        )
        
        assertEquals(300_000L, position.position)
        assertEquals(600_000L, position.duration)
        assertEquals(1_000_000L, position.timestamp)
    }
    
    @Test
    fun `test progress percentage calculation`() {
        val position = PlaybackPosition(
            position = 300_000L,
            duration = 1000_000L,
            timestamp = 1_000L
        )
        
        assertEquals(0.3f, position.getProgressPercentage(), 0.01f)
        
        // 100% when position equals duration
        val completePosition = PlaybackPosition(
            position = 1_000_000L,
            duration = 1_000_000L,
            timestamp = 1_000L
        )
        assertEquals(1.0f, completePosition.getProgressPercentage(), 0.01f)
    }
    
    @Test
    fun `test playback position near completion`() {
        // Near completion (90%+)
        val nearComplete = PlaybackPosition(
            position = 950_000L,
            duration = 1_000_000L,
            timestamp = 1_000L
        )
        assertTrue(nearComplete.isNearCompletion)
        
        // Not near completion (50%)
        val notComplete = PlaybackPosition(
            position = 500_000L,
            duration = 1_000_000L,
            timestamp = 1_000L
        )
        assertFalse(notComplete.isNearCompletion)
    }
    
    @Test
    fun `test ResumeWatchingResult creation`() {
        val resumeResult = ResumeWatchingResult(
            id = 1,
            title = "Test Video",
            watchPos = PlaybackPosition(
                position = 300_000L,
                duration = 600_000L,
                timestamp = System.currentTimeMillis()
            )
        )
        
        assertEquals(1, resumeResult.id)
        assertEquals("Test Video", resumeResult.title)
        assertEquals(300_000L, resumeResult.watchPos?.position)
    }
    
    @Test
    fun `test ResumeWatchingResult fromPlaybackPosition`() {
        val position = PlaybackPosition(
            position = 300_000L,
            duration = 600_000L,
            timestamp = System.currentTimeMillis()
        )
        
        val result = ResumeWatchingResult(
            id = 123,
            title = "Sample Video",
            watchPos = position
        )
        
        assertTrue(result.shouldResume)
        assertEquals(300_000L, result.getResumePosition())
    }
    
    @Test
    fun `test ResumeWatchingResult near completion`() {
        // Near completion - should not resume
        val nearCompleteResult = ResumeWatchingResult(
            id = 1,
            title = "Almost Done",
            watchPos = PlaybackPosition(
                position = 950_000L,
                duration = 1_000_000L,
                timestamp = System.currentTimeMillis()
            )
        )
        
        assertFalse(nearCompleteResult.shouldResume)
        
        // Completed video
        val completedResult = ResumeWatchingResult(
            id = 2,
            title = "Completed Video",
            watchPos = PlaybackPosition(
                position = 1_000_000L,
                duration = 1_000_000L,
                timestamp = System.currentTimeMillis()
            )
        )
        
        assertFalse(completedResult.shouldResume)
    }
    
    @Test
    fun `test InMemoryWatchHistoryRepository basic operations`() = runTest {
        val repository = InMemoryWatchHistoryRepository()
        
        // Save watch progress
        val position1 = PlaybackPosition(
            position = 100_000L,
            duration = 200_000L,
            timestamp = System.currentTimeMillis()
        )
        repository.saveWatchProgress(1, position1)
        
        // Retrieve
        val retrieved = repository.getLastWatched(1)
        assertEquals(100_000L, retrieved?.position)
        
        // Get all resume states
        val all = repository.getAllResumeStateIds()
        assertEquals(1, all.size)
        assertEquals(1, all.first().id)
    }
    
    @Test
    fun `test InMemoryWatchHistoryRepository update position`() = runTest {
        val repository = InMemoryWatchHistoryRepository()
        
        // Initial position
        val position1 = PlaybackPosition(
            position = 100_000L,
            duration = 200_000L,
            timestamp = 1_000L
        )
        repository.saveWatchProgress(1, position1)
        
        // Updated position (2 minutes later)
        val position2 = PlaybackPosition(
            position = 200_000L,
            duration = 200_000L,
            timestamp = 2_000L
        )
        repository.saveWatchProgress(1, position2)
        
        // Should have updated position
        val retrieved = repository.getLastWatched(1)
        assertEquals(200_000L, retrieved?.position)
        assertEquals(2_000L, retrieved?.timestamp)
        
        // Should still have only one entry
        val all = repository.getAllResumeStateIds()
        assertEquals(1, all.size)
    }
    
    @Test
    fun `test InMemoryWatchHistoryRepository multiple videos`() = runTest {
        val repository = InMemoryWatchHistoryRepository()
        
        // Add multiple videos
        repeat(5) { id ->
            repository.saveWatchProgress(
                id,
                PlaybackPosition(
                    position = 100_000L * id,
                    duration = 200_000L,
                    timestamp = System.currentTimeMillis()
                )
            )
        }
        
        val all = repository.getAllResumeStateIds()
        assertEquals(5, all.size)
        
        // Verify each entry has correct ID
        val ids = all.map { it.id }.sorted()
        assertEquals(listOf(0, 1, 2, 3, 4), ids)
    }
    
    @Test
    fun `test ResumeWatchingResult default values`() {
        val result = ResumeWatchingResult(
            id = 1,
            title = "Test",
            watchPos = null
        )
        
        assertFalse(result.shouldResume)
        assertEquals(0L, result.getResumePosition())
    }
}