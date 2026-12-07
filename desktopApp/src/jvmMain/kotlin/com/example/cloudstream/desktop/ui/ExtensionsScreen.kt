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
import androidx.compose.material3.OutlinedTextField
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
import com.example.cloudstream.desktop.storage.FileWatchHistoryStorage
import com.example.cloudstream.plugins.RepositoryManifestParser
import com.example.cloudstream.plugins.RepositoryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ExtensionsScreen(
    pluginManager: PluginManager = remember { PluginManager() },
    pluginsDir: File = DesktopPaths.pluginsDir(),
    repositoryStore: RepositoryStore = remember {
        RepositoryStore(FileWatchHistoryStorage(DesktopPaths.repositoriesFile()))
    }
) {
    val scope = rememberCoroutineScope()
    var results by remember { mutableStateOf<List<PluginLoadResult>>(emptyList()) }
    var status by remember { mutableStateOf("No scan yet.") }
    var pluginPath by remember { mutableStateOf("") }
    var repoUrl by remember { mutableStateOf("") }
    var indexPath by remember { mutableStateOf("upstreams/cs-repos-v4.9.1/repos-db.json") }
    var repos by remember { mutableStateOf(repositoryStore.list()) }
    var repoStatus by remember { mutableStateOf<String?>(null) }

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

    fun loadPluginFile() {
        scope.launch {
            val file = File(pluginPath.trim())
            status = "Loading ${file.absolutePath}..."
            val result = withContext(Dispatchers.IO) { pluginManager.loadFile(file) }
            results = results + result
            status = when (result) {
                is PluginLoadResult.Success -> "Loaded ${result.loaded.manifestName ?: file.name}."
                is PluginLoadResult.Failure -> "Failed: ${result.error}"
            }
        }
    }

    fun addRepo() {
        runCatching { repositoryStore.add(repoUrl) }
            .onSuccess {
                repos = it
                repoStatus = "Repository saved locally."
                repoUrl = ""
            }
            .onFailure { repoStatus = it.message ?: "Invalid repository URL." }
    }

    fun removeRepo(url: String) {
        repos = repositoryStore.remove(url)
        repoStatus = "Repository removed."
    }

    fun toggleRepo(url: String, enabled: Boolean) {
        repos = repositoryStore.setEnabled(url, enabled)
        repoStatus = if (enabled) "Repository enabled." else "Repository disabled."
    }

    fun clearRepos() {
        repos = repositoryStore.clear()
        repoStatus = "Repositories cleared."
    }

    fun importIndex() {
        runCatching {
            val file = File(indexPath.trim())
            require(file.exists()) { "Index file not found: ${file.path}" }
            val entries = RepositoryManifestParser.parseRepositoryIndex(file.readText())
            repositoryStore.importIndex(entries)
        }.onSuccess {
            repos = it
            repoStatus = "Imported ${it.size} repository URL(s) from local index."
        }.onFailure { repoStatus = it.message ?: "Failed to import index." }
    }

    LazyColumn(modifier = Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Extensions", style = MaterialTheme.typography.headlineMedium)
            Text("Plugins directory: ${pluginsDir.absolutePath}", style = MaterialTheme.typography.bodySmall)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { scan() }) { Text("Scan & load") }
                Button(onClick = { unload() }) { Text("Unload") }
            }
        }
        item {
            OutlinedTextField(
                value = pluginPath,
                onValueChange = { pluginPath = it },
                label = { Text("Plugin .jar/.cs3 path (or companion .jar with sibling .cs3 manifest)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
        }
        item { Button(onClick = { loadPluginFile() }) { Text("Load plugin file") } }
        item { Text(status, style = MaterialTheme.typography.bodySmall) }
        item { HorizontalDivider() }
        item { Text("Repositories", style = MaterialTheme.typography.titleLarge) }
        item {
            Text(
                "Local repository URL list (remote fetch/download is a follow-up).",
                style = MaterialTheme.typography.bodySmall
            )
        }
        item {
            OutlinedTextField(
                value = repoUrl,
                onValueChange = { repoUrl = it },
                label = { Text("Repository manifest URL") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { addRepo() }) { Text("Add repository") }
                Button(onClick = { clearRepos() }) { Text("Clear repos") }
            }
        }
        item { HorizontalDivider() }
        item { Text("Import local index (offline)", style = MaterialTheme.typography.titleMedium) }
        item {
            OutlinedTextField(
                value = indexPath,
                onValueChange = { indexPath = it },
                label = { Text("Local cs-repos index JSON path") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
        }
        item {
            Button(onClick = { importIndex() }) { Text("Import index file") }
        }
        repoStatus?.let { msg ->
            item { Text(msg, style = MaterialTheme.typography.bodySmall) }
        }
        if (repos.isEmpty()) {
            item { Text("No repositories saved.") }
        } else {
            items(repos, key = { it.url }) { repo ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(repo.name.ifBlank { repo.url }, style = MaterialTheme.typography.titleMedium)
                            Text(repo.url, style = MaterialTheme.typography.bodySmall)
                            Text(if (repo.enabled) "Enabled" else "Disabled", style = MaterialTheme.typography.bodySmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { toggleRepo(repo.url, !repo.enabled) }) {
                                Text(if (repo.enabled) "Disable" else "Enable")
                            }
                            Button(onClick = { removeRepo(repo.url) }) { Text("Remove") }
                        }
                    }
                }
            }
        }

        item { HorizontalDivider() }
        item { Text("Loaded plugins", style = MaterialTheme.typography.titleLarge) }
        if (results.isEmpty()) {
            item { Text("No plugins loaded. Place CloudStream plugin JARs in the plugins directory.") }
        } else {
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
