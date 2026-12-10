package com.example.cloudstream.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.cloudstream.bookmarks.BookmarkEntry
import com.example.cloudstream.bookmarks.BookmarkRepository
import com.example.cloudstream.bookmarks.InMemoryBookmarkRepository
import com.example.cloudstream.content.ContentProvider
import com.example.cloudstream.content.DemoContentProvider
import com.example.cloudstream.content.EpisodeInfo
import com.example.cloudstream.content.MediaDetail
import com.example.cloudstream.content.SearchResult
import com.example.cloudstream.content.StreamSource
import com.example.cloudstream.desktop.playback.DefaultPlaybackLauncher
import com.example.cloudstream.desktop.playback.PlaybackLaunchRequest
import com.example.cloudstream.desktop.playback.PlaybackLauncher
import com.example.cloudstream.desktop.playback.PlaybackSourceSelector
import com.example.cloudstream.desktop.storage.JsonSettingsStore
import com.example.cloudstream.watchhistory.InMemoryWatchHistoryRepository
import com.example.cloudstream.watchhistory.MediaType
import com.example.cloudstream.watchhistory.PlaybackPosition
import com.example.cloudstream.watchhistory.WatchHistoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import java.net.HttpURLConnection
import java.net.URI
import java.util.LinkedHashMap

private enum class SearchStatus { IDLE, SEARCHING, READY, ERROR }

private object PosterCache {
    private const val MAX = 64
    private val map = LinkedHashMap<String, ImageBitmap>(32, 0.75f, true)
    @Synchronized fun get(url: String): ImageBitmap? = map[url]
    @Synchronized fun put(url: String, bmp: ImageBitmap) {
        map[url] = bmp
        while (map.size > MAX) {
            val it = map.entries.iterator()
            it.next()
            it.remove()
        }
    }
}

@Composable
fun HomeScreen(
    provider: ContentProvider = DemoContentProvider(),
    playbackLauncher: PlaybackLauncher = DefaultPlaybackLauncher(),
    bookmarks: BookmarkRepository = InMemoryBookmarkRepository(),
    settings: JsonSettingsStore? = null,
    watchHistory: WatchHistoryRepository = InMemoryWatchHistoryRepository()
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var selected by remember { mutableStateOf<MediaDetail?>(null) }
    var selectedEpisode by remember { mutableStateOf<EpisodeInfo?>(null) }
    var sources by remember { mutableStateOf<List<StreamSource>>(emptyList()) }
    var searchStatus by remember { mutableStateOf(SearchStatus.IDLE) }
    var status by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var detailLoading by remember { mutableStateOf(false) }
    var sourcesLoading by remember { mutableStateOf(false) }
    var playbackStatus by remember { mutableStateOf<String?>(null) }
    var searchRequestId by remember { mutableLongStateOf(0L) }
    var detailRequestId by remember { mutableLongStateOf(0L) }

    fun runSearch() {
        val q = normalizeSearchQuery(query)
        val requestId = ++searchRequestId
        searchStatus = SearchStatus.SEARCHING
        error = null
        status = if (q.isEmpty()) "Loading content..." else "Searching for \"$q\"..."
        scope.launch {
            runCatching { provider.search(q) }
                .onSuccess { list ->
                    if (!shouldApplySearchResult(requestId, searchRequestId)) return@onSuccess
                    results = list
                    searchStatus = SearchStatus.READY
                    status = if (list.isEmpty()) {
                        if (q.isEmpty()) "No content available." else "No results for \"$q\"."
                    } else {
                        "${list.size} result(s) from ${provider.name}"
                    }
                }
                .onFailure { t ->
                    if (!shouldApplySearchResult(requestId, searchRequestId)) return@onFailure
                    results = emptyList()
                    searchStatus = SearchStatus.ERROR
                    status = null
                    error = "Search failed. ${t.message?.takeIf { it.isNotBlank() } ?: "Check provider connection and try again."}"
                }
        }
    }

    fun playSource(detail: MediaDetail, source: StreamSource) {
        playbackStatus = "Launching ${source.name}..."
        val result = playbackLauncher.launch(PlaybackLaunchRequest(title = detail.name, source = source))
        playbackStatus = result.message
        if (result.launched) {
            scope.launch {
                runCatching {
                    watchHistory.saveWatchProgress(
                        id = detail.id,
                        title = detail.name,
                        position = PlaybackPosition(position = 0L, duration = 0L),
                        thumbnailUrl = detail.posterUrl,
                        type = when (detail.type) {
                            com.example.cloudstream.content.ContentType.MOVIE -> MediaType.OTHER
                            com.example.cloudstream.content.ContentType.TV_SERIES -> MediaType.OTHER
                            com.example.cloudstream.content.ContentType.ANIME -> MediaType.ANIME
                            else -> MediaType.OTHER
                        }
                    )
                }
            }
        }
    }

    fun loadSourcesFor(detail: MediaDetail, episode: EpisodeInfo?, autoplayOnLoad: Boolean = false) {
        val data = episode?.data
        if (data.isNullOrBlank()) {
            sources = emptyList()
            sourcesLoading = false
            playbackStatus = "No media source is available for this selection."
            return
        }
        sourcesLoading = true
        scope.launch {
            runCatching { provider.loadLinks(data) }
                .onSuccess { loaded ->
                    if (selected?.id == detail.id && selectedEpisode?.id == episode?.id) {
                        val usable = loaded.filter { it.url.isNotBlank() }
                        sources = usable
                        sourcesLoading = false
                        if (loaded.isEmpty()) {
                            playbackStatus = "No playable sources found for this selection."
                        } else if (usable.isEmpty()) {
                            playbackStatus = "All resolved sources had invalid (empty) URLs."
                        } else if (autoplayOnLoad) {
                            val preferred = settings?.getString(SettingsKeys.PREFERRED_QUALITY)
                            val chosen = PlaybackSourceSelector.select(usable, preferred)
                            if (chosen != null) playSource(detail, chosen)
                        }
                    }
                }
                .onFailure { t ->
                    if (selected?.id == detail.id && selectedEpisode?.id == episode?.id) {
                        sources = emptyList()
                        sourcesLoading = false
                        playbackStatus = "Source load failed. ${t.message?.takeIf { it.isNotBlank() } ?: "Try again."}"
                    }
                }
        }
    }

    fun openDetail(result: SearchResult) {
        val requestId = ++detailRequestId
        detailLoading = true
        error = null
        playbackStatus = null
        sources = emptyList()
        selectedEpisode = null
        scope.launch {
            status = "Loading ${result.name}..."
            runCatching { provider.load(result) }
                .onSuccess { detail ->
                    if (requestId != detailRequestId) return@onSuccess
                    selected = detail
                    detailLoading = false
                    status = "Loaded ${detail.name}"
                    val firstEpisode = detail.episodes.firstOrNull()
                    selectedEpisode = firstEpisode
                    val autoplay = settings?.getBoolean(SettingsKeys.AUTOPLAY_NEXT, false) == true
                    loadSourcesFor(detail, firstEpisode, autoplayOnLoad = autoplay)
                }
                .onFailure { t ->
                    if (requestId != detailRequestId) return@onFailure
                    detailLoading = false
                    status = null
                    error = "Could not load details. ${t.message?.takeIf { it.isNotBlank() } ?: "Try again."}"
                }
        }
    }

    fun selectEpisode(detail: MediaDetail, episode: EpisodeInfo) {
        selectedEpisode = episode
        sources = emptyList()
        playbackStatus = null
        loadSourcesFor(detail, episode)
    }

    LaunchedEffect(provider) { runSearch() }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        val wide = maxWidth >= 900.dp
        val showList = wide || selected == null
        val showDetail = wide || selected != null

        Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (showList) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Browse", style = MaterialTheme.typography.headlineMedium)
                    Text("Provider: ${provider.name}", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Search") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { runSearch() })
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { runSearch() }) { Text("Search") }
                        OutlinedButton(onClick = { query = ""; runSearch() }) { Text("Show all") }
                        if (searchStatus == SearchStatus.SEARCHING) {
                            Spacer(Modifier.width(8.dp))
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("Searching...", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    error?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (searchStatus == SearchStatus.SEARCHING) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    HorizontalDivider()

                    when {
                        searchStatus == SearchStatus.SEARCHING && results.isEmpty() -> {
                            EmptyState("Searching the provider...", "Results will appear here.")
                        }
                        searchStatus == SearchStatus.ERROR && results.isEmpty() -> {
                            EmptyState("Couldn't load results", "Check your connection or provider, then try again.")
                        }
                        searchStatus == SearchStatus.READY && results.isEmpty() -> {
                            EmptyState("No results", "Try a different search term.")
                        }
                        searchStatus == SearchStatus.IDLE && results.isEmpty() -> {
                            EmptyState("Search for something", "Enter a title and press Enter or Search.")
                        }
                        else -> {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 220.dp),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(bottom = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(results, key = { "${it.apiName}:${it.id}" }) { item ->
                                    ResultCard(item = item, onClick = { openDetail(item) })
                                }
                            }
                        }
                    }
                }
            }

            if (showDetail) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!wide && selected != null) {
                            OutlinedButton(onClick = { selected = null; selectedEpisode = null; sources = emptyList(); playbackStatus = null; error = null }) {
                                Text("Back to results")
                            }
                        }
                        Text("Details", style = MaterialTheme.typography.headlineSmall)
                    }
                    val detail = selected
                    when {
                        detailLoading && detail == null -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text("Loading details...")
                        }
                        detail == null -> {
                            EmptyState("Nothing selected", "Choose a result to see details and sources.")
                        }
                        else -> {
                            Column(
                                modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                DetailHeader(detail)
                                if (detailLoading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

                                val plot = remember(detail.plot) { htmlToPlainText(detail.plot) }
                                if (!plot.isNullOrBlank()) {
                                    SectionTitle("Overview")
                                    Text(plot, style = MaterialTheme.typography.bodyMedium)
                                }

                                val navigable = hasNavigableEpisodes(detail)
                                if (navigable) {
                                    SectionTitle("Episodes")
                                    EpisodePicker(
                                        detail = detail,
                                        selectedEpisode = selectedEpisode,
                                        onSelect = { selectEpisode(detail, it) }
                                    )
                                } else if (detail.episodes.size == 1) {
                                    // non-episodic/movie: show a small label only when useful
                                    SectionTitle("Media")
                                    Text("Single item", style = MaterialTheme.typography.bodySmall)
                                }

                                SectionTitle("Sources")
                                val preferredQuality = settings?.getString(SettingsKeys.PREFERRED_QUALITY).orEmpty()
                                val autoplay = settings?.getBoolean(SettingsKeys.AUTOPLAY_NEXT, false) == true
                                if (preferredQuality.isNotBlank() || autoplay) {
                                    Text(
                                        "Playback prefs: quality=${preferredQuality.ifBlank { "auto" }}, autoplay=$autoplay",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                if (sourcesLoading) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                        Text("Resolving sources...", style = MaterialTheme.typography.bodySmall)
                                    }
                                } else if (sources.isEmpty()) {
                                    Text("No sources available for this selection.", style = MaterialTheme.typography.bodySmall)
                                } else {
                                    sources.forEach { source ->
                                        Card(modifier = Modifier.fillMaxWidth()) {
                                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Text(sourceLabel(source), style = MaterialTheme.typography.bodyMedium)
                                                Text(source.url, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                Button(onClick = { playSource(detail, source) }) { Text("Open source") }
                                            }
                                        }
                                    }
                                }
                                playbackStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            }

                            HorizontalDivider()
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
                                    onClick = {
                                        val preferred = settings?.getString(SettingsKeys.PREFERRED_QUALITY)
                                        val chosen = PlaybackSourceSelector.select(sources, preferred) ?: sources.firstOrNull()
                                        if (chosen != null) playSource(detail, chosen)
                                    },
                                    enabled = sources.isNotEmpty() && !sourcesLoading,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Open source") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultCard(item: SearchResult, onClick: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column {
            PosterImage(
                url = item.posterUrl,
                contentDescription = item.name,
                modifier = Modifier.fillMaxWidth().aspectRatio(0.75f)
            )
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(item.type.name.replace('_', ' '), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun DetailHeader(detail: MediaDetail) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
        PosterImage(
            url = detail.posterUrl ?: detail.backgroundPosterUrl,
            contentDescription = detail.name,
            modifier = Modifier.width(140.dp).height(210.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            Text(detail.name, style = MaterialTheme.typography.titleLarge)
            val meta = listOfNotNull(
                detail.year?.toString(),
                detail.type.name.replace('_', ' ').takeIf { it.isNotBlank() }
            )
            if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
            Text(detail.apiName, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun EpisodePicker(
    detail: MediaDetail,
    selectedEpisode: EpisodeInfo?,
    onSelect: (EpisodeInfo) -> Unit
) {
    val groups = remember(detail.episodes) { groupEpisodesBySeason(detail.episodes) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        groups.forEach { (season, episodes) ->
            val seasonLabel = season?.let { "Season $it" } ?: "Episodes"
            if (groups.size > 1 || season != null) {
                Text(seasonLabel, style = MaterialTheme.typography.titleSmall)
            }
            episodes.forEach { ep ->
                val selected = ep.id == selectedEpisode?.id
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { onSelect(ep) },
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                episodeLabel(ep),
                                style = if (selected) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium
                            )
                            if (selected) {
                                Text("Selected", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun EmptyState(title: String, message: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(message, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun PosterImage(url: String?, contentDescription: String, modifier: Modifier = Modifier) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = url) {
        value = url?.takeIf { it.isNotBlank() }?.let { loadImageBitmap(it) }
    }
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        val img = bitmap
        if (img != null) {
            Image(bitmap = img, contentDescription = contentDescription, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Text("No image", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private suspend fun loadImageBitmap(url: String): ImageBitmap? {
    PosterCache.get(url)?.let { return it }
    return withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 10000
                setRequestProperty("User-Agent", "CloudStream-Desktop/1.0")
            }
            conn.inputStream.use { input ->
                val bytes = input.readBytes()
                SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap()
            }
        }.getOrNull()?.also { PosterCache.put(url, it) }
    }
}

private fun sourceLabel(source: StreamSource): String {
    val parts = mutableListOf(source.name)
    source.quality?.let { parts += "${it}p" }
    if (source.isM3u8) parts += "HLS"
    if (source.isDash) parts += "DASH"
    return parts.joinToString(" · ")
}
