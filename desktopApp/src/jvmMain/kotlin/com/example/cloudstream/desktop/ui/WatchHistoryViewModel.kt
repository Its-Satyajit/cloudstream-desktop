package com.example.cloudstream.desktop.ui

import com.example.cloudstream.watchhistory.InMemoryWatchHistoryRepository
import com.example.cloudstream.watchhistory.ResumeWatchingResult
import com.example.cloudstream.watchhistory.WatchHistoryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * State for the continue watching screen.
 */
data class WatchHistoryState(
    val items: List<ResumeWatchingResult> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

/**
 * ViewModel for the continue watching screen.
 * Uses MVI-style state exposure (ADR-0003).
 */
class WatchHistoryViewModel(
    private val repository: WatchHistoryRepository = InMemoryWatchHistoryRepository(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
) {

    private val _state = MutableStateFlow(WatchHistoryState())
    val state: StateFlow<WatchHistoryState> = _state.asStateFlow()

    /**
     * Intent: Load continue watching items.
     */
    fun loadContinueWatching() {
        _state.value = _state.value.copy(isLoading = true, error = null)
        scope.launch {
            try {
                val items = repository.loadResumeState()
                _state.value = _state.value.copy(items = items, isLoading = false, error = null)
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    isLoading = false,
                    error = t.message ?: "Failed to load watch history"
                )
            }
        }
    }

    /**
     * Intent: Delete an item from continue watching.
     */
    fun deleteItem(itemId: String) {
        scope.launch {
            try {
                repository.deleteItem(itemId)
                _state.value = _state.value.copy(
                    items = _state.value.items.filterNot { it.id == itemId },
                    error = null
                )
            } catch (t: Throwable) {
                _state.value = _state.value.copy(error = t.message ?: "Failed to delete item")
            }
        }
    }

    /**
     * Intent: Clear all continue watching history.
     */
    fun clearAllHistory() {
        scope.launch {
            try {
                repository.clearHistory()
                _state.value = _state.value.copy(items = emptyList(), error = null)
            } catch (t: Throwable) {
                _state.value = _state.value.copy(error = t.message ?: "Failed to clear watch history")
            }
        }
    }

    fun refresh() {
        loadContinueWatching()
    }
}
