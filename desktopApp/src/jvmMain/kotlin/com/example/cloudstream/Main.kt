package com.example.cloudstream

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.example.cloudstream.desktop.ui.ContinueWatchingScreen

@Composable
fun MainScreen() {
    MaterialTheme {
        ContinueWatchingScreen()
    }
}

fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "CloudStream Desktop") {
        MainScreen()
    }
}
