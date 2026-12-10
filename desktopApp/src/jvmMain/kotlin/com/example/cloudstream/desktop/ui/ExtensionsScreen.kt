package com.example.cloudstream.desktop.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.OutlinedButton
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
import com.example.cloudstream.desktop.plugins.PluginArtifactManager
import com.example.cloudstream.desktop.plugins.RepositoryFetcher
import com.example.cloudstream.desktop.storage.DesktopPaths
import com.example.cloudstream.desktop.storage.FileWatchHistoryStorage
import com.example.cloudstream.plugins.DownloadedPlugin
import com.example.cloudstream.plugins.PluginDownloadStore
import com.example.cloudstream.plugins.PluginListEntry
import com.example.cloudstream.plugins.RepositoryManifestParser
import com.example.cloudstream.plugins.RepositoryStore
import com.example.cloudstream.plugins.StoredRepository
import com.example.cloudstream.worker.runtime.PluginLoadResult
import com.example.cloudstream.worker.runtime.PluginManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class RepoUiState(
    val repo: StoredRepository,
    val refreshing: Boolean = false,
    val error: String? = null,
    val plugins: List<PluginListEntry> = emptyList(),
)

@Composable
fun ExtensionsScreen(
    pluginManager: PluginManager = remember { PluginManager() },
    pluginsDir: File = DesktopPaths.pluginsDir(),
    repositoryStore: RepositoryStore = remember {
        RepositoryStore(FileWatchHistoryStorage(DesktopPaths.repositoriesFile()))
    },
    downloadStore: PluginDownloadStore = remember {
        PluginDownloadStore(FileWatchHistoryStorage(DesktopPaths.pluginDownloadsFile()))
    },
    onActivateDownloaded: (DownloadedPlugin) -> Result<String> = { Result.failure(UnsupportedOperationException("Activation unavailable")) },
) {
    val scope = rememberCoroutineScope()
    val fetcher = remember { RepositoryFetcher() }
    val artifactManager = remember { PluginArtifactManager(DesktopPaths.pluginDownloadsDir()) }

    var results by remember { mutableStateOf<List<PluginLoadResult>>(emptyList()) }
    var status by remember { mutableStateOf("No scan yet.") }
    var pluginPath by remember { mutableStateOf("") }
    var repoUrl by remember { mutableStateOf("") }
    var indexPath by remember { mutableStateOf("upstreams/cs-repos-v4.9.1/repos-db.json") }
    var repos by remember { mutableStateOf(repositoryStore.list().map { RepoUiState(it) }) }
    var downloads by remember { mutableStateOf(downloadStore.list()) }
    var activatingKey by remember { mutableStateOf<String?>(null) }
    var repoStatus by remember { mutableStateOf<String?>(null) }
    var catalogQuery by remember { mutableStateOf("") }
    var selectedPlugin by remember { mutableStateOf<Pair<StoredRepository, PluginListEntry>?>(null) }
    var busyPluginKey by remember { mutableStateOf<String?>(null) }

    fun refreshRepo(repo: StoredRepository) {
        repos = repos.map { if (it.repo.url == repo.url) it.copy(refreshing = true, error = null) else it }
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { fetcher.fetch(repo) } }
                .onSuccess { fetched ->
                    val updated = repositoryStore.updateMetadata(fetched.repository.url, fetched.repository.name, fetched.repository.iconUrl, fetched.repository.description)
                    val updatedRepo = updated.firstOrNull { it.url == fetched.repository.url } ?: fetched.repository
                    repos = repos.map {
                        if (it.repo.url == repo.url) it.copy(repo = updatedRepo, refreshing = false, error = null, plugins = fetched.plugins)
                        else it
                    }
                    repoStatus = "Refreshed ${updatedRepo.name}: ${fetched.plugins.size} plugin(s)."
                }
                .onFailure { t ->
                    repos = repos.map { if (it.repo.url == repo.url) it.copy(refreshing = false, error = t.message ?: "Refresh failed") else it }
                    repoStatus = "Failed to refresh ${repo.name}: ${t.message ?: "unknown error"}"
                }
        }
    }

    fun refreshAll() {
        repos.forEach { refreshRepo(it.repo) }
    }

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
            .onSuccess { saved ->
                repos = saved.map { stored -> repos.find { it.repo.url == stored.url }?.copy(repo = stored) ?: RepoUiState(stored) }
                repoStatus = "Repository saved."
                val added = repoUrl.trim()
                repoUrl = ""
                saved.firstOrNull { it.url.contains(added.removePrefix("https://").removePrefix("http://"), ignoreCase = true) }?.let { refreshRepo(it) }
            }
            .onFailure { repoStatus = it.message ?: "Invalid repository URL." }
    }

    fun removeRepo(url: String) {
        val saved = repositoryStore.remove(url)
        repos = repos.filter { it.repo.url != url }.ifEmpty { saved.map { RepoUiState(it) } }
        repoStatus = "Repository removed."
    }

    fun toggleRepo(url: String, enabled: Boolean) {
        val saved = repositoryStore.setEnabled(url, enabled)
        repos = repos.map { state -> saved.firstOrNull { it.url == state.repo.url }?.let { state.copy(repo = it) } ?: state }
        repoStatus = if (enabled) "Repository enabled." else "Repository disabled."
    }

    fun clearRepos() {
        repositoryStore.clear()
        repos = emptyList()
        repoStatus = "Repositories cleared."
    }

    fun importIndex() {
        runCatching {
            val file = File(indexPath.trim())
            require(file.exists()) { "Index file not found: ${file.path}" }
            val entries = RepositoryManifestParser.parseRepositoryIndex(file.readText())
            repositoryStore.importIndex(entries)
        }.onSuccess { saved ->
            repos = saved.map { stored -> repos.find { it.repo.url == stored.url }?.copy(repo = stored) ?: RepoUiState(stored) }
            repoStatus = "Imported ${repos.size} repository URL(s) from local index."
        }.onFailure { repoStatus = it.message ?: "Failed to import index." }
    }

    fun pluginKey(repoUrl: String, plugin: PluginListEntry): String = "$repoUrl::${plugin.internalName.ifBlank { plugin.url }}"

    fun isDownloaded(repoUrl: String, plugin: PluginListEntry): DownloadedPlugin? =
        downloads.firstOrNull { it.repositoryUrl == repoUrl && it.internalName == plugin.internalName }

    fun downloadPlugin(repo: StoredRepository, plugin: PluginListEntry) {
        val key = pluginKey(repo.url, plugin)
        busyPluginKey = key
        repoStatus = "Downloading ${plugin.name}..."
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { artifactManager.download(plugin, repo.url) } }
                .onSuccess { result ->
                    downloads = downloadStore.upsert(result.record)
                    busyPluginKey = null
                    repoStatus = "Downloaded ${plugin.name} (SHA-256 ${result.record.sha256.take(12)}...). Not activated."
                }
                .onFailure { t ->
                    busyPluginKey = null
                    repoStatus = "Download failed for ${plugin.name}: ${t.message ?: "unknown error"}"
                }
        }
    }

    fun removeDownload(record: DownloadedPlugin) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { artifactManager.remove(record) } }
            downloads = downloadStore.remove(record.internalName, record.repositoryUrl)
            repoStatus = "Removed downloaded artifact for ${record.name}."
        }
    }

    fun activateDownload(record: DownloadedPlugin) {
        val key = pluginKey(record.repositoryUrl, PluginListEntry(name = record.name, internalName = record.internalName, url = record.sourceUrl))
        activatingKey = key
        repoStatus = "Activating ${record.name} (explicit user action)..."
        scope.launch {
            val result = withContext(Dispatchers.IO) { onActivateDownloaded(record) }
            result.onSuccess { msg ->
                repoStatus = msg
                activatingKey = null
            }.onFailure { e ->
                repoStatus = "Activation failed: ${e.message ?: "unknown error"}"
                activatingKey = null
            }
        }
    }

    val allPlugins = repos.flatMap { state -> state.plugins.map { state.repo to it } }
    val filteredPlugins = allPlugins.filter { (_, p) ->
        val q = catalogQuery.trim()
        q.isEmpty() || listOfNotNull(p.name, p.internalName, p.description, p.language).any { it.contains(q, ignoreCase = true) } ||
            p.authors.any { it.contains(q, ignoreCase = true) }
    }

    LazyColumn(modifier = Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Extensions", style = MaterialTheme.typography.headlineMedium)
            Text("Repositories, plugin catalog, and downloaded artifacts. Downloaded community plugins are not activated automatically.", style = MaterialTheme.typography.bodySmall)
        }

        item { HorizontalDivider() }
        item { Text("Repositories", style = MaterialTheme.typography.titleLarge) }
        item {
            OutlinedTextField(value = repoUrl, onValueChange = { repoUrl = it }, label = { Text("Repository manifest URL") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { addRepo() }) { Text("Add repository") }
                OutlinedButton(onClick = { refreshAll() }) { Text("Refresh all") }
                OutlinedButton(onClick = { clearRepos() }) { Text("Clear repos") }
            }
        }
        item { HorizontalDivider() }
        item { Text("Import local index (offline)", style = MaterialTheme.typography.titleMedium) }
        item { OutlinedTextField(value = indexPath, onValueChange = { indexPath = it }, label = { Text("Local cs-repos index JSON path") }, modifier = Modifier.fillMaxWidth(), singleLine = true) }
        item { Button(onClick = { importIndex() }) { Text("Import index file") } }
        repoStatus?.let { msg -> item { Text(msg, style = MaterialTheme.typography.bodySmall) } }

        if (repos.isEmpty()) {
            item { Text("No repositories saved.") }
        } else {
            items(repos, key = { it.repo.url }) { state ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(state.repo.name.ifBlank { state.repo.url }, style = MaterialTheme.typography.titleMedium)
                        Text(state.repo.url, style = MaterialTheme.typography.bodySmall)
                        state.repo.description?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        val statusText = when {
                            state.refreshing -> "Refreshing..."
                            state.error != null -> "Error: ${state.error}"
                            state.plugins.isNotEmpty() -> "Loaded ${state.plugins.size} plugin(s)"
                            else -> "Not refreshed yet"
                        }
                        Text(statusText, style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { refreshRepo(state.repo) }) { Text("Refresh") }
                            OutlinedButton(onClick = { toggleRepo(state.repo.url, !state.repo.enabled) }) { Text(if (state.repo.enabled) "Disable" else "Enable") }
                            OutlinedButton(onClick = { removeRepo(state.repo.url) }) { Text("Remove") }
                        }
                    }
                }
            }
        }

        item { HorizontalDivider() }
        item { Text("Plugin catalog", style = MaterialTheme.typography.titleLarge) }
        item { OutlinedTextField(value = catalogQuery, onValueChange = { catalogQuery = it }, label = { Text("Search/filter plugins") }, modifier = Modifier.fillMaxWidth(), singleLine = true) }
        if (filteredPlugins.isEmpty()) {
            item { Text(if (allPlugins.isEmpty()) "No plugins loaded. Add a repository and refresh." else "No plugins match \"$catalogQuery\".") }
        } else {
            items(filteredPlugins, key = { (repo, p) -> "${repo.url}::${p.internalName}::${p.version ?: 0}" }) { (repo, plugin) ->
                val downloaded = isDownloaded(repo.url, plugin)
                val key = pluginKey(repo.url, plugin)
                Card(modifier = Modifier.fillMaxWidth().clickable { selectedPlugin = repo to plugin }) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(plugin.name.ifBlank { plugin.internalName }, style = MaterialTheme.typography.titleMedium)
                        Text(listOfNotNull(plugin.language?.takeIf { it.isNotBlank() }, plugin.version?.let { "v$it" }, "by ${repo.name}").joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                        plugin.description?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2) }
                        val stateLabel = when {
                            downloaded != null -> "Downloaded (not activated)"
                            else -> "Available"
                        }
                        Text("Status: $stateLabel", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { downloadPlugin(repo, plugin) }, enabled = busyPluginKey != key) {
                                Text(if (downloaded != null) "Re-download" else "Download")
                            }
                            OutlinedButton(onClick = { selectedPlugin = repo to plugin }) { Text("Details") }
                        }
                    }
                }
            }
        }

        val selected = selectedPlugin
        if (selected != null) {
            val (repo, plugin) = selected
            val downloaded = isDownloaded(repo.url, plugin)
            item { HorizontalDivider() }
            item { Text("Plugin details", style = MaterialTheme.typography.titleLarge) }
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(plugin.name.ifBlank { plugin.internalName }, style = MaterialTheme.typography.titleMedium)
                        Text("Internal name: ${plugin.internalName}", style = MaterialTheme.typography.bodySmall)
                        Text("Version: ${plugin.version ?: "unknown"}", style = MaterialTheme.typography.bodySmall)
                        Text("Language: ${plugin.language ?: "unknown"}", style = MaterialTheme.typography.bodySmall)
                        Text("Authors: ${plugin.authors.joinToString().ifBlank { "unknown" }}", style = MaterialTheme.typography.bodySmall)
                        Text("Repository: ${repo.name} (${repo.url})", style = MaterialTheme.typography.bodySmall)
                        Text("Source URL: ${plugin.url}", style = MaterialTheme.typography.bodySmall)
                        Text("File size: ${plugin.fileSize?.toString() ?: "unknown"}", style = MaterialTheme.typography.bodySmall)
                        Text("SHA-256 (manifest): ${plugin.fileHash ?: "not provided"}", style = MaterialTheme.typography.bodySmall)
                        plugin.description?.takeIf { it.isNotBlank() }?.let { Text("Description: $it", style = MaterialTheme.typography.bodySmall) }
                        val stateLabel = if (downloaded != null) "Downloaded (not activated). File: ${downloaded.filePath}" else "Available (not downloaded)"
                        Text("State: $stateLabel", style = MaterialTheme.typography.bodySmall)
                        if (downloaded != null) {
                            Text("Recorded SHA-256: ${downloaded.sha256}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("Trust: unverified community artifact. Not executed or activated by this app.", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { downloadPlugin(repo, plugin) }, enabled = busyPluginKey != pluginKey(repo.url, plugin)) { Text(if (downloaded != null) "Re-download" else "Download") }
                            if (downloaded != null) {
                                OutlinedButton(onClick = { removeDownload(downloaded) }) { Text("Remove download") }
                            }
                        }
                    }
                }
            }
        }

        item { HorizontalDivider() }
        item { Text("Downloaded artifacts", style = MaterialTheme.typography.titleLarge) }
        if (downloads.isEmpty()) {
            item { Text("No downloaded plugin artifacts.") }
        } else {
            items(downloads, key = { "${it.repositoryUrl}::${it.internalName}" }) { record ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(record.name, style = MaterialTheme.typography.titleMedium)
                        Text("Version: ${record.version ?: "unknown"} · ${record.statusLabel}", style = MaterialTheme.typography.bodySmall)
                        Text("Source: ${record.repositoryUrl}", style = MaterialTheme.typography.bodySmall)
                        Text("SHA-256: ${record.sha256}", style = MaterialTheme.typography.bodySmall)
                        Text("File: ${record.filePath}", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val key = pluginKey(record.repositoryUrl, PluginListEntry(name = record.name, internalName = record.internalName, url = record.sourceUrl))
                            Button(onClick = { activateDownload(record) }, enabled = activatingKey != key) {
                                Text(if (activatingKey == key) "Activating..." else "Activate")
                            }
                            OutlinedButton(onClick = { removeDownload(record) }) { Text("Remove") }
                        }
                    }
                }
            }
        }

        item { HorizontalDivider() }
        item { Text("Local plugin files (manual/load)", style = MaterialTheme.typography.titleLarge) }
        item { Text("Plugins directory: ${pluginsDir.absolutePath}", style = MaterialTheme.typography.bodySmall) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { scan() }) { Text("Scan & load") }
                OutlinedButton(onClick = { unload() }) { Text("Unload") }
            }
        }
        item { OutlinedTextField(value = pluginPath, onValueChange = { pluginPath = it }, label = { Text("Plugin .jar/.cs3 path") }, modifier = Modifier.fillMaxWidth(), singleLine = true) }
        item { Button(onClick = { loadPluginFile() }) { Text("Load plugin file") } }
        item { Text(status, style = MaterialTheme.typography.bodySmall) }
        if (results.isEmpty()) {
            item { Text("No local plugin load results.") }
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
                                Text("Failed: ${result.error}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
