package com.example.cloudstream

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.example.cloudstream.desktop.storage.FileWatchHistoryStorage
import com.example.cloudstream.desktop.ui.ContinueWatchingScreen
import com.example.cloudstream.watchhistory.PersistedWatchHistoryRepository
import com.example.cloudstream.watchhistory.WatchHistoryRepository

@Composable
fun MainScreen(repository: WatchHistoryRepository) {
    MaterialTheme {
        ContinueWatchingScreen(repository = repository)
    }
}

fun main() = application {
    val repository = PersistedWatchHistoryRepository(FileWatchHistoryStorage())
    Window(onCloseRequest = ::exitApplication, title = "CloudStream Desktop") {
        MainScreen(repository)
    }
}
