package com.example.cloudstream.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.cloudstream.desktop.plugins.PluginLoadResult
import com.example.cloudstream.desktop.plugins.PluginManager
import com.example.cloudstream.desktop.storage.DesktopPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ExtensionsScreen(
    pluginManager: PluginManager = remember { PluginManager() },
    pluginsDir: File = DesktopPaths.pluginsDir()
) {
    val scope = rememberCoroutineScope()
    var results by remember { mutableStateOf<List<PluginLoadResult>>(emptyList()) }
    var status by remember { mutableStateOf("No scan yet.") }

    fun scan() {
        scope.launch {
            status = "Scanning ${pluginsDir.absolutePath}..."
            val loaded = withContext(Dispatchers.IO) { pluginManager.loadAll(pluginsDir) }
            results = loaded
            val ok = loaded.count { it is PluginLoadResult.Success }
            val failed = loaded.count { it is PluginLoadResult.Failure }
            status = "Found ${loaded.size} plugin JAR(s): $ok loaded, $failed failed."
        }
    }

    fun unload() {
        pluginManager.unloadAll()
        results = emptyList()
        status = "Unloaded plugins."
    }

    Column(modifier = Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Extensions", style = MaterialTheme.typography.headlineMedium)
        Text("Plugins directory: ${pluginsDir.absolutePath}", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { scan() }) { Text("Scan & load") }
            Button(onClick = { unload() }) { Text("Unload") }
        }
        Text(status, style = MaterialTheme.typography.bodySmall)
        HorizontalDivider()
        if (results.isEmpty()) {
            Text("No plugins loaded. Place CloudStream plugin JARs in the plugins directory.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                items(results) { result ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            when (result) {
                                is PluginLoadResult.Success -> {
                                    val p = result.loaded
                                    Text(p.manifestName ?: p.file.name, style = MaterialTheme.typography.titleMedium)
                                    Text("Class: ${p.className}", style = MaterialTheme.typography.bodySmall)
                                    Text("Version: ${p.manifestVersion ?: "unknown"}", style = MaterialTheme.typography.bodySmall)
                                    Text("File: ${p.file.name}", style = MaterialTheme.typography.bodySmall)
                                }
                                is PluginLoadResult.Failure -> {
                                    Text(result.file.name, style = MaterialTheme.typography.titleMedium)
                                    Text("Failed: ${result.error}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                    result.className?.let { Text("Class: $it", style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
