package com.example.cloudstream.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.cloudstream.desktop.storage.DesktopPaths
import com.example.cloudstream.desktop.storage.JsonSettingsStore

object SettingsKeys {
    const val AUTOPLAY_NEXT = "playback.autoplay_next"
    const val PREFERRED_QUALITY = "playback.preferred_quality"
}

@Composable
fun SettingsScreen(settings: JsonSettingsStore) {
    var autoplayNext by remember { mutableStateOf(settings.getBoolean(SettingsKeys.AUTOPLAY_NEXT, default = false)) }
    var preferredQuality by remember { mutableStateOf(settings.getString(SettingsKeys.PREFERRED_QUALITY) ?: "1080p") }
    var status by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Persisted desktop settings (stored in local app data).",
            style = MaterialTheme.typography.bodyMedium
        )
        Text("App data: ${DesktopPaths.appDataDir().absolutePath}", style = MaterialTheme.typography.bodySmall)
        Text("Settings file: ${DesktopPaths.settingsFile().absolutePath}", style = MaterialTheme.typography.bodySmall)

        HorizontalDivider()

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Autoplay next episode")
                Text("Demo setting for future playback flow.", style = MaterialTheme.typography.bodySmall)
            }
            Switch(
                checked = autoplayNext,
                onCheckedChange = {
                    autoplayNext = it
                    settings.putBoolean(SettingsKeys.AUTOPLAY_NEXT, it)
                    status = "Saved."
                }
            )
        }

        OutlinedTextField(
            value = preferredQuality,
            onValueChange = {
                preferredQuality = it
                settings.putString(SettingsKeys.PREFERRED_QUALITY, it)
                status = "Saved."
            },
            label = { Text("Preferred quality label") },
            singleLine = true
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                autoplayNext = false
                preferredQuality = "1080p"
                settings.clear()
                settings.putBoolean(SettingsKeys.AUTOPLAY_NEXT, autoplayNext)
                settings.putString(SettingsKeys.PREFERRED_QUALITY, preferredQuality)
                status = "Settings reset to defaults."
            }) {
                Text("Reset defaults")
            }
        }

        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
