package com.example.cloudstream.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.cloudstream.content.ContentProvider
import com.example.cloudstream.content.MediaDetail
import com.example.cloudstream.content.StreamSource
import com.example.cloudstream.desktop.playback.PlaybackLaunchRequest
import com.example.cloudstream.desktop.playback.PlaybackLauncher
import com.example.cloudstream.watchhistory.InMemoryWatchHistoryRepository
import com.example.cloudstream.watchhistory.ResumeWatchingResult
import com.example.cloudstream.watchhistory.WatchHistoryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContinueWatchingScreen(
    repository: WatchHistoryRepository = InMemoryWatchHistoryRepository(),
    provider: ContentProvider,
    playbackLauncher: PlaybackLauncher
) {
    val viewModel = remember(repository) { WatchHistoryViewModel(repository) }
    val state by viewModel.state.collectAsState()

    // Coroutine scope for resume operations
    val scope = remember { CoroutineScope(SupervisorJob() + Dispatchers.IO) }

    LaunchedEffect(Unit) {
        viewModel.loadContinueWatching()
    }

    fun onResumeClick(item: ResumeWatchingResult) {
        scope.launch {
            // Load media detail to get stream sources
            val detail = provider.load(com.example.cloudstream.content.SearchResult(
                id = item.id,
                name = item.title,
                url = item.id, // Use ID as URL for loading
                apiName = "",
                posterUrl = item.thumbnailUrl,
                type = com.example.cloudstream.content.ContentType.OTHER
            ))
            
            // Load links to get stream sources
            val sources = provider.loadLinks(detail.episodes.firstOrNull()?.data ?: detail.id)
            val source = sources.firstOrNull() ?: return@launch
            
            // Get resume position from watch history
            val sessionManager = playbackLauncher as? com.example.cloudstream.desktop.playback.session.MpvSessionManager
            val resumePos = sessionManager?.getResumePosition(item.id) ?: 0L
            
            // Launch playback with resume position
            playbackLauncher.launch(PlaybackLaunchRequest(
                title = item.title,
                source = source,
                resumePositionMs = resumePos
            ))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Continue Watching") },
                navigationIcon = {
                    IconButton(onClick = { /* TODO: Navigate back */ }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refresh() }) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh"
                        )
                    }
                }
            )
        }
    ) { paddingValues ->
        when {
            state.isLoading -> {
                Box(
                    modifier = Modifier.fillMaxSize().padding(paddingValues),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            state.error != null -> {
                ErrorContent(
                    message = state.error ?: "Unknown error",
                    onRetry = { viewModel.loadContinueWatching() },
                    modifier = Modifier.padding(paddingValues)
                )
            }

            state.items.isEmpty() -> {
                EmptyContent(modifier = Modifier.padding(paddingValues))
            }

            else -> {
                ContinueWatchingList(
                    items = state.items,
                    onDelete = { itemId -> viewModel.deleteItem(itemId) },
                    onResume = ::onResumeClick,
                    modifier = Modifier.padding(paddingValues)
                )
            }
        }
    }
}

@Composable
private fun ContinueWatchingList(
    items: List<ResumeWatchingResult>,
    onDelete: (String) -> Unit,
    onResume: ((ResumeWatchingResult) -> Unit)?,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(items, key = { it.id }) { item ->
            ContinueWatchingItem(
                item = item,
                onClick = { onResume?.invoke(item) },
                onMore = { onDelete(item.id) }
            )
        }
    }
}

@Composable
private fun ContinueWatchingItem(
    item: ResumeWatchingResult,
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(96.dp).background(Color.LightGray),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Poster",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2
                )

                Spacer(modifier = Modifier.height(8.dp))

                val progress = (item.position.progress / 100f).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = MaterialTheme.colorScheme.primary
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = "${item.position.progress}% watched • ${item.type.name.lowercase()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IconButton(onClick = onMore) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "More options"
                )
            }
        }
    }
}

@Composable
private fun EmptyContent(modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Default.VideoLibrary,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(64.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = "No items in Continue Watching\n\nWatch something and items will appear here!",
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ErrorContent(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(12.dp))
            androidx.compose.material3.Button(onClick = onRetry) {
                Text("Retry")
            }
        }
    }
}
