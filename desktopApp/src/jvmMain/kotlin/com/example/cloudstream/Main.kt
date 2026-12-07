// CloudStream Desktop - Application Entry Point
// Layer 4: Desktop App

package com.example.cloudstream

import androidx.compose.desktop.ui.tooling.preview.Preview
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.desktop.ui.apps.DesktopApplication
import com.example.cloudstream.desktop.ui.ContinueWatchingScreen
import com.example.cloudstream.platform.PlatformApi

/**
 * Main entry point for CloudStream Desktop.
 * 
 * This application follows the 4-layer architecture:
 * - Layer 1: Plugin API (library/)
 * - Layer 2: Shared Code (shared/)
 * - Layer 3: Platform Adapters (platform/)
 * - Layer 4: Desktop App (desktopApp/)
 */
@Composable
@Preview
fun MainScreen() {
    MaterialTheme {
        ContinueWatchingScreen()
    }
}

fun main() = DesktopApplication(
    app = {
        MainScreen()
    },
    title = "CloudStream Desktop",
    width = 1200,
    height = 800
)