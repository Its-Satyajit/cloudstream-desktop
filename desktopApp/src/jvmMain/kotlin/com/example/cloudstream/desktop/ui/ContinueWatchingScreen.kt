// CloudStream Desktop - Continue Watching Screen
// Compose Multiplatform UI implementation
// Follows MVI pattern from ADR-0003

package com.example.cloudstream.desktop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.cloudstream.watchhistory.ResumeWatchingResult

/**
 * Continue Watching Screen
 * Desktop implementation following MVI pattern
 * 
 * Based on upstream logic from:
 * - AppContextUtils.addProgramsToContinueWatching()
 * - ResultFragment logic for watch progress
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContinueWatchingScreen(
    viewModel: WatchHistoryViewModel = remember { WatchHistoryViewModel() }
) {
    val state by viewModel.state.collectAsState()
    
    // Load continue watching items on composition
    LaunchedEffect(Unit) {
        viewModel.loadContinueWatching()
    }
    
    Scaffold(
        topBar = {
            SmallTopAppBar(
                title = { Text("Continue Watching") },
                navigationIcon = {
                    IconButton(onClick = { /* TODO: Navigate back */ }) {
                        Icon(
                            imageVector = Icons.Default.ArrowBack,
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
        if (state.isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else if (state.error != null) {
            ErrorContent(
                message = state.error ?: "Unknown error",
                onRetry = { viewModel.loadContinueWatching() },
                modifier = Modifier.padding(paddingValues)
            )
        } else if (state.items.isEmpty()) {
            EmptyContent(
                modifier = Modifier.padding(paddingValues)
            )
        } else {
            ContinueWatchingList(
                items = state.items,
                onDelete = { itemId -> viewModel.deleteItem(itemId) },
                modifier = Modifier.padding(paddingValues)
            )
        }
    }
}

/**
 * List of continue watching items
 */
@Composable
private fun ContinueWatchingList(
    items: List<ResumeWatchingResult>,
    onDelete: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(items, key = { it.id ?: it.hashCode() }) { item ->
            ContinueWatchingItem(
                item = item,
                onClick = { /* TODO: Navigate to media */ },
                onMore = { onDelete(item.id ?: 0) }
            )
        }
    }
}

/**
 * Individual continue watching item
 */
@Composable
private fun ContinueWatchingItem(
    item: ResumeWatchingResult,
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Poster placeholder (will be replaced with actual image loading)
            Box(
                modifier = Modifier
                    .size(120.dp)
                    .background(Color.LightGray),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Poster",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
            }
            
            // Content info
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2
                )
                
                Spacer(modifier = Modifier.height(4.dp))
                
                // Watch progress bar
                val progress = item.watchPos?.getWatchProgress()?.let { it.coerceIn(0f, 1f) } ?: 0f
                LinearProgressIndicator(
                    progress = progress,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp),
                    color = MaterialTheme.colorScheme.primary
                )
                
                Spacer(modifier = Modifier.height(4.dp))
                
                // Episode/season info
                Text(
                    text = buildString {
                        if (item.season != null) append("Season ${item.season} • ")
                        if (item.episode != null) append("Episode ${item.episode}")
                    }.takeIf { it.isNotBlank() } ?: "Unknown",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            
            // More options menu
            IconButton(onClick = onMore) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "More options"
                )
            }
        }
    }
}

/**
 * Empty state content
 */
@Composable
private fun EmptyContent(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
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
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Error state content
 */
@Composable
private fun ErrorContent(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Default.Error,
                contentDescription = "Error",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(48.dp)
            )
            
            Spacer(modifier = Modifier.height(16.dp))
            
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 32.dp)
            )
            
            Spacer(modifier = Modifier.height(16.dp))
            
            Button(onClick = onRetry) {
                Text("Retry")
            }
        }
    }
}