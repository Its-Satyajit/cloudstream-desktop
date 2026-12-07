package com.example.cloudstream.desktop.ui

import com.example.cloudstream.watchhistory.InMemoryWatchHistoryRepository
import com.example.cloudstream.watchhistory.MediaType
import com.example.cloudstream.watchhistory.PlaybackPosition
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WatchHistoryViewModelTest {

    @Test
    fun loadContinueWatching_populatesStateFromRepository() = runTest {
        val repo = InMemoryWatchHistoryRepository()
        repo.saveWatchProgress(
            id = "id1",
            title = "Title",
            position = PlaybackPosition(position = 30_000, duration = 120_000),
            thumbnailUrl = "thumb",
            type = MediaType.OTHER
        )

        val vm = WatchHistoryViewModel(repository = repo, scope = this)
        vm.loadContinueWatching()
        advanceUntilIdle()

        val state = vm.state.value
        assertFalse(state.isLoading)
        assertEquals(1, state.items.size)
        assertEquals("Title", state.items.first().title)
    }

    @Test
    fun deleteItem_removesItemFromState() = runTest {
        val repo = InMemoryWatchHistoryRepository()
        repo.saveWatchProgress(
            id = "id1",
            title = "Title 1",
            position = PlaybackPosition(position = 30_000, duration = 120_000),
            thumbnailUrl = null,
            type = MediaType.OTHER
        )
        repo.saveWatchProgress(
            id = "id2",
            title = "Title 2",
            position = PlaybackPosition(position = 10_000, duration = 120_000),
            thumbnailUrl = null,
            type = MediaType.OTHER
        )

        val vm = WatchHistoryViewModel(repository = repo, scope = this)
        vm.loadContinueWatching()
        advanceUntilIdle()

        vm.deleteItem("id1")
        advanceUntilIdle()

        assertEquals(listOf("id2"), vm.state.value.items.map { it.id })
    }

    @Test
    fun clearAllHistory_clearsState() = runTest {
        val repo = InMemoryWatchHistoryRepository()
        repo.saveWatchProgress(
            id = "id1",
            title = "Title",
            position = PlaybackPosition(position = 30_000, duration = 120_000),
            thumbnailUrl = null,
            type = MediaType.OTHER
        )

        val vm = WatchHistoryViewModel(repository = repo, scope = this)
        vm.loadContinueWatching()
        advanceUntilIdle()

        vm.clearAllHistory()
        advanceUntilIdle()

        assertEquals(emptyList<String>(), vm.state.value.items.map { it.id })
    }
}
