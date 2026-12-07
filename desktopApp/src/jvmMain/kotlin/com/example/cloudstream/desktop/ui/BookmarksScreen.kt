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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.cloudstream.bookmarks.BookmarkRepository
import kotlinx.coroutines.launch

@Composable
fun BookmarksScreen(repository: BookmarkRepository) {
    val bookmarks by repository.bookmarks.collectAsState()
    val scope = rememberCoroutineScope()

    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Bookmarks", style = MaterialTheme.typography.headlineMedium)
        Text("${bookmarks.size} saved item(s)", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { scope.launch { repository.clear() } }, enabled = bookmarks.isNotEmpty()) {
                Text("Clear all")
            }
        }
        if (bookmarks.isEmpty()) {
            Text("No bookmarks yet. Save items from Home to see them here.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
                items(bookmarks, key = { it.id }) { item ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.name, style = MaterialTheme.typography.titleMedium)
                            Text(item.type.name, style = MaterialTheme.typography.bodySmall)
                            Text(item.apiName, style = MaterialTheme.typography.bodySmall)
                            Button(onClick = { scope.launch { repository.removeBookmark(item.id) } }) {
                                Text("Remove")
                            }
                        }
                    }
                }
            }
        }
    }
}
