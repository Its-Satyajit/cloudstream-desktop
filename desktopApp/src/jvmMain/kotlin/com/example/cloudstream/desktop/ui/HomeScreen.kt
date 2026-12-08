package com.example.cloudstream.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.cloudstream.bookmarks.BookmarkEntry
import com.example.cloudstream.bookmarks.BookmarkRepository
import com.example.cloudstream.bookmarks.InMemoryBookmarkRepository
import com.example.cloudstream.content.ContentProvider
import com.example.cloudstream.content.DemoContentProvider
import com.example.cloudstream.content.MediaDetail
import com.example.cloudstream.content.SearchResult
import com.example.cloudstream.content.StreamSource
import com.example.cloudstream.desktop.playback.DefaultPlaybackLauncher
import com.example.cloudstream.desktop.playback.PlaybackLaunchRequest
import com.example.cloudstream.desktop.playback.PlaybackLauncher
import com.example.cloudstream.desktop.playback.PlaybackSourceSelector
import com.example.cloudstream.desktop.storage.JsonSettingsStore
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    provider: ContentProvider = DemoContentProvider(),
    playbackLauncher: PlaybackLauncher = DefaultPlaybackLauncher(),
    bookmarks: BookmarkRepository = InMemoryBookmarkRepository(),
    settings: JsonSettingsStore? = null
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var selected by remember { mutableStateOf<MediaDetail?>(null) }
    var sources by remember { mutableStateOf<List<StreamSource>>(emptyList()) }
    var status by remember { mutableStateOf<String?>(null) }
    var playbackStatus by remember { mutableStateOf<String?>(null) }

    fun runSearch() {
        scope.launch {
            status = "Searching..."
            runCatching { provider.search(query) }
                .onSuccess {
                    results = it
                    status = "${it.size} result(s) from ${provider.name}"
                }
                .onFailure { status = "Search failed: ${it.message}" }
        }
    }

    fun playSource(detail: MediaDetail, source: StreamSource) {
        val result = playbackLauncher.launch(PlaybackLaunchRequest(title = detail.name, source = source))
        playbackStatus = result.message
    }

    fun openDetail(result: SearchResult) {
        scope.launch {
            status = "Loading ${result.name}..."
            runCatching { provider.load(result) }
                .onSuccess { detail ->
                    selected = detail
                    val firstEpisode = detail.episodes.firstOrNull()?.data
                    val loadedSources = if (firstEpisode != null) provider.loadLinks(firstEpisode) else emptyList()
                    sources = loadedSources
                    playbackStatus = null
                    status = "Loaded ${detail.name}"
                    val autoplay = settings?.getBoolean(SettingsKeys.AUTOPLAY_NEXT, false) == true
                    if (autoplay) {
                        val preferred = settings?.getString(SettingsKeys.PREFERRED_QUALITY)
                        val chosen = PlaybackSourceSelector.select(loadedSources, preferred)
                        if (chosen != null) {
                            playSource(detail, chosen)
                        }
                    }
                }
                .onFailure { status = "Load failed: ${it.message}" }
        }
    }

    LaunchedEffect(provider) { runSearch() }

    Row(modifier = Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(modifier = Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Home / Search", style = MaterialTheme.typography.headlineMedium)
            Text("Provider: ${provider.name}", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { runSearch() }) { Text("Search") }
                Button(onClick = { query = ""; runSearch() }) { Text("Show all") }
            }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            HorizontalDivider()
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                items(results, key = { it.id }) { item ->
                    Card(modifier = Modifier.fillMaxWidth().clickable { openDetail(item) }) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.name, style = MaterialTheme.typography.titleMedium)
                            Text(item.type.name, style = MaterialTheme.typography.bodySmall)
                            Text(item.url, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        Column(modifier = Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Details", style = MaterialTheme.typography.headlineSmall)
            val detail = selected
            if (detail == null) {
                Text("Select a result to load details.")
            } else {
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(detail.name, style = MaterialTheme.typography.titleLarge)
                    detail.year?.let { Text("Year: $it") }
                    htmlToPlainText(detail.plot)?.let { Text(it) }
                    Text("Episodes: ${detail.episodes.size}")
                    detail.episodes.forEach { ep ->
                        val label = listOfNotNull(ep.season?.let { s -> "S$s" }, ep.episode?.let { e -> "E$e" }, ep.name)
                            .joinToString(" ")
                        Text("• $label")
                    }
                    HorizontalDivider()
                    val preferredQuality = settings?.getString(SettingsKeys.PREFERRED_QUALITY).orEmpty()
                    val autoplay = settings?.getBoolean(SettingsKeys.AUTOPLAY_NEXT, false) == true
                    Text("Sources", style = MaterialTheme.typography.titleMedium)
                    if (preferredQuality.isNotBlank() || autoplay) {
                        Text(
                            "Playback prefs: quality=${preferredQuality.ifBlank { "auto" }}, autoplay=$autoplay",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (sources.isEmpty()) Text("No sources loaded.")
                    sources.forEach { source ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("${source.name}: ${source.url}", style = MaterialTheme.typography.bodySmall)
                                Button(onClick = { playSource(detail, source) }) { Text("Open source") }
                            }
                        }
                    }
                }
                HorizontalDivider()
                // Persistent actions: always reachable regardless of content length.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            scope.launch {
                                bookmarks.addBookmark(
                                    BookmarkEntry(
                                        id = detail.id,
                                        name = detail.name,
                                        url = detail.url,
                                        apiName = detail.apiName,
                                        posterUrl = detail.posterUrl,
                                        type = detail.type
                                    )
                                )
                                status = "Bookmarked ${detail.name}"
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Bookmark") }
                    Button(
                        onClick = { sources.firstOrNull()?.let { playSource(detail, it) } },
                        enabled = sources.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    ) { Text("Open source") }
                }
                playbackStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}
