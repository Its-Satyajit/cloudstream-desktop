package com.example.cloudstream

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.example.cloudstream.desktop.storage.DesktopPaths
import com.example.cloudstream.desktop.storage.FileWatchHistoryStorage
import com.example.cloudstream.desktop.storage.JsonSettingsStore
import com.example.cloudstream.desktop.ui.ContinueWatchingScreen
import com.example.cloudstream.desktop.ui.ExtensionsScreen
import com.example.cloudstream.desktop.ui.HomeScreen
import com.example.cloudstream.desktop.ui.SettingsScreen
import com.example.cloudstream.watchhistory.PersistedWatchHistoryRepository
import com.example.cloudstream.watchhistory.WatchHistoryRepository

private enum class DesktopSection(val label: String) {
    HOME("Home"),
    CONTINUE_WATCHING("Continue Watching"),
    EXTENSIONS("Extensions"),
    SETTINGS("Settings")
}

@Composable
fun MainScreen(repository: WatchHistoryRepository, settings: JsonSettingsStore) {
    var section by remember { mutableStateOf(DesktopSection.CONTINUE_WATCHING) }

    MaterialTheme {
        Row(modifier = Modifier.fillMaxSize()) {
            NavigationRail(modifier = Modifier.fillMaxHeight()) {
                DesktopSection.entries.forEach { item ->
                    NavigationRailItem(
                        selected = section == item,
                        onClick = { section = item },
                        icon = { Text(item.label.take(1)) },
                        label = { Text(item.label) }
                    )
                }
            }
            Column(modifier = Modifier.fillMaxSize()) {
                when (section) {
                    DesktopSection.HOME -> HomeScreen()
                    DesktopSection.CONTINUE_WATCHING -> ContinueWatchingScreen(repository = repository)
                    DesktopSection.EXTENSIONS -> ExtensionsScreen()
                    DesktopSection.SETTINGS -> SettingsScreen(settings = settings)
                }
            }
        }
    }
}

fun main() = application {
    val repository = PersistedWatchHistoryRepository(FileWatchHistoryStorage())
    val settings = JsonSettingsStore(FileWatchHistoryStorage(DesktopPaths.settingsFile()))
    Window(onCloseRequest = ::exitApplication, title = "CloudStream Desktop") {
        MainScreen(repository = repository, settings = settings)
    }
}
