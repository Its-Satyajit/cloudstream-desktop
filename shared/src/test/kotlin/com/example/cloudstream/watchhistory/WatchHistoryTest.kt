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
            duration = 600_000L
        )
        assertEquals(50, position.progress)

        val position2 = PlaybackPosition(
            position = 150_000L,
            duration = 600_000L
        )
        assertEquals(25, position2.progress)
    }

    @Test
    fun `test playback position near completion`() {
        val position = PlaybackPosition(
            position = 540_000L, // 90% of 10 minutes
            duration = 600_000L
        )
        assertTrue(position.isNearCompletion())

        val position2 = PlaybackPosition(
            position = 450_000L, // 75%
            duration = 600_000L
        )
        assertFalse(position2.isNearCompletion())
    }

    @Test
    fun `test ResumeWatchingResult creation`() {
        val position = PlaybackPosition(
            position = 300_000L,
            duration = 600_000L,
            timestamp = 1_000_000L
        )
        val result = ResumeWatchingResult(
            id = "test-id-123",
            title = "Test Video",
            position = position,
            thumbnailUrl = "https://example.com/thumb.jpg",
            type = MediaType.ANIME
        )

        assertEquals("test-id-123", result.id)
        assertEquals("Test Video", result.title)
        assertEquals("https://example.com/thumb.jpg", result.thumbnailUrl)
        assertEquals(MediaType.ANIME, result.type)
    }

    @Test
    fun `test ResumeWatchingResult fromPlaybackPosition`() {
        val position = PlaybackPosition(
            position = 300_000L,
            duration = 600_000L,
            timestamp = 1_000_000L
        )
        val result = ResumeWatchingResult.fromPlaybackPosition(
            id = "test-id-456",
            title = "Anime Episode",
            position = position,
            thumbnailUrl = "https://example.com/anime.jpg",
            type = MediaType.MANGA
        )

        assertEquals("test-id-456", result.id)
        assertEquals("Anime Episode", result.title)
        assertEquals("https://example.com/anime.jpg", result.thumbnailUrl)
        assertEquals(MediaType.MANGA, result.type)
    }

    @Test
    fun `test ResumeWatchingResult near completion`() {
        val position = PlaybackPosition(
            position = 540_000L, // 90%
            duration = 600_000L
        )
        val result = ResumeWatchingResult(
            id = "test-id-789",
            title = "Near Completion Video",
            position = position
        )
        assertTrue(result.isNearCompletion())
    }

    @Test
    fun `test ResumeWatchingResult default values`() {
        val position = PlaybackPosition(
            position = 300_000L,
            duration = 600_000L,
            timestamp = 1_000_000L
        )
        val result = ResumeWatchingResult(
            id = "test-id-default",
            title = "Default Video",
            position = position
        )

        assertEquals("test-id-default", result.id)
        assertEquals("Default Video", result.title)
        assertEquals(MediaType.OTHER, result.type)
        assertEquals(null, result.thumbnailUrl)
    }

    @Test
    fun `test InMemoryWatchHistoryRepository basic operations`() {
        val repository = InMemoryWatchHistoryRepository()

        runTest {
            // Save initial progress
            repository.saveWatchProgress(
                id = "video-1",
                title = "Test Video",
                position = PlaybackPosition(
                    position = 300_000L,
                    duration = 600_000L,
                    timestamp = System.currentTimeMillis()
                ),
                thumbnailUrl = "https://example.com/thumb.jpg"
            )

            val resumeState = repository.loadResumeState()
            assertEquals(1, resumeState.size)
            assertEquals("video-1", resumeState[0].id)
            assertEquals("Test Video", resumeState[0].title)
        }
    }

    @Test
    fun `test InMemoryWatchHistoryRepository multiple videos`() {
        val repository = InMemoryWatchHistoryRepository()

        runTest {
            // Save progress for multiple videos
            repository.saveWatchProgress(
                id = "video-1",
                title = "First Video",
                position = PlaybackPosition(
                    position = 300_000L,
                    duration = 600_000L,
                    timestamp = 1_000_000L
                ),
                thumbnailUrl = "https://example.com/1.jpg"
            )

            repository.saveWatchProgress(
                id = "video-2",
                title = "Second Video",
                position = PlaybackPosition(
                    position = 450_000L,
                    duration = 600_000L,
                    timestamp = 2_000_000L
                ),
                thumbnailUrl = "https://example.com/2.jpg"
            )

            val resumeState = repository.loadResumeState()
            assertEquals(2, resumeState.size)
        }
    }

    @Test
    fun `test InMemoryWatchHistoryRepository update position`() {
        val repository = InMemoryWatchHistoryRepository()

        runTest {
            // Save initial progress
            repository.saveWatchProgress(
                id = "video-update",
                title = "Video to Update",
                position = PlaybackPosition(
                    position = 300_000L,
                    duration = 600_000L,
                    timestamp = 1_000_000L
                ),
                thumbnailUrl = "https://example.com/video.jpg"
            )

            var resumeState = repository.loadResumeState()
            assertEquals(50, resumeState[0].position.progress)

            // Update position
            repository.saveWatchProgress(
                id = "video-update",
                title = "Video to Update",
                position = PlaybackPosition(
                    position = 450_000L,
                    duration = 600_000L,
                    timestamp = 2_000_000L
                ),
                thumbnailUrl = "https://example.com/video.jpg"
            )

            resumeState = repository.loadResumeState()
            assertEquals(1, resumeState.size) // Should still be 1 entry
            assertEquals(75, resumeState[0].position.progress)
        }
    }

    @Test
    fun `test InMemoryWatchHistoryRepository clear`() {
        val repository = InMemoryWatchHistoryRepository()

        runTest {
            repository.saveWatchProgress(
                id = "video-clear",
                title = "Video to Clear",
                position = PlaybackPosition(
                    position = 300_000L,
                    duration = 600_000L,
                    timestamp = 1_000_000L
                ),
                thumbnailUrl = "https://example.com/video.jpg"
            )

            repository.clearHistory()

            val resumeState = repository.loadResumeState()
            assertEquals(0, resumeState.size)
        }
    }

    @Test
    fun `test InMemoryWatchHistoryRepository delete item`() = runTest {
        val repository = InMemoryWatchHistoryRepository()

        repository.saveWatchProgress(
            id = "id1",
            title = "Title 1",
            position = PlaybackPosition(position = 10_000, duration = 100_000)
        )
        repository.saveWatchProgress(
            id = "id2",
            title = "Title 2",
            position = PlaybackPosition(position = 20_000, duration = 100_000)
        )

        repository.deleteItem("id1")

        val ids = repository.getAllResumeStateIds()
        assertEquals(setOf("id2"), ids)
    }

    @Test
    fun `test PersistedWatchHistoryRepository saves and reloads`() = runTest {
        val storage = InMemoryWatchHistoryStorage()
        val repository = PersistedWatchHistoryRepository(storage)

        repository.saveWatchProgress(
            id = "persist-1",
            title = "Persisted Video",
            position = PlaybackPosition(position = 120_000L, duration = 600_000L, timestamp = 5_000L),
            thumbnailUrl = "https://example.com/p.jpg",
            type = MediaType.ANIME
        )

        val reloaded = PersistedWatchHistoryRepository(storage)
        val items = reloaded.loadResumeState()
        assertEquals(1, items.size)
        assertEquals("persist-1", items[0].id)
        assertEquals("Persisted Video", items[0].title)
        assertEquals(20, items[0].position.progress)
        assertEquals(MediaType.ANIME, items[0].type)
    }

    @Test
    fun `test PersistedWatchHistoryRepository delete and clear persist`() = runTest {
        val storage = InMemoryWatchHistoryStorage()
        val repository = PersistedWatchHistoryRepository(storage)

        repository.saveWatchProgress("a", "A", PlaybackPosition(10_000, 100_000, 1))
        repository.saveWatchProgress("b", "B", PlaybackPosition(20_000, 100_000, 2))
        repository.deleteItem("a")

        val afterDelete = PersistedWatchHistoryRepository(storage)
        assertEquals(setOf("b"), afterDelete.getAllResumeStateIds())

        afterDelete.clearHistory()
        val afterClear = PersistedWatchHistoryRepository(storage)
        assertEquals(0, afterClear.loadResumeState().size)
    }
}

private class InMemoryWatchHistoryStorage : WatchHistoryStorage {
    private var value: String? = null
    override fun read(): String? = value
    override fun write(content: String): Boolean {
        value = content
        return true
    }
}
