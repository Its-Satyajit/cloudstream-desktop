package com.example.cloudstream.plugins

import com.example.cloudstream.watchhistory.WatchHistoryStorage
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class StoredRepository(
    val url: String,
    val name: String = "",
    val enabled: Boolean = true,
    val addedAt: Long = System.currentTimeMillis()
)

class RepositoryStore(
    private val storage: WatchHistoryStorage,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
) {
    fun list(): List<StoredRepository> {
        val raw = storage.read() ?: return emptyList()
        return runCatching { json.decodeFromString<List<StoredRepository>>(raw) }.getOrElse { emptyList() }
            .sortedByDescending { it.addedAt }
    }

    fun add(url: String, name: String = ""): List<StoredRepository> {
        val normalized = url.trim()
        require(normalized.isNotBlank()) { "Repository URL cannot be blank" }
        val existing = list().filterNot { it.url.equals(normalized, ignoreCase = true) }
        val entry = StoredRepository(url = normalized, name = name.trim().ifBlank { normalized })
        val updated = listOf(entry) + existing
        persist(updated)
        return updated
    }

    fun importIndex(entries: List<RepositoryIndexEntry>): List<StoredRepository> {
        val current = list().toMutableList()
        entries.forEach { entry ->
            val url = entry.url.trim()
            if (url.isBlank()) return@forEach
            if (current.any { it.url.equals(url, ignoreCase = true) }) return@forEach
            current.add(
                StoredRepository(
                    url = url,
                    name = url.substringAfterLast('/').ifBlank { url },
                    enabled = true
                )
            )
        }
        val updated = current.sortedByDescending { it.addedAt }
        persist(updated)
        return updated
    }

    fun remove(url: String): List<StoredRepository> {
        val updated = list().filterNot { it.url.equals(url.trim(), ignoreCase = true) }
        persist(updated)
        return updated
    }

    fun setEnabled(url: String, enabled: Boolean): List<StoredRepository> {
        val updated = list().map {
            if (it.url.equals(url.trim(), ignoreCase = true)) it.copy(enabled = enabled) else it
        }
        persist(updated)
        return updated
    }

    fun clear(): List<StoredRepository> {
        persist(emptyList())
        return emptyList()
    }

    private fun persist(repos: List<StoredRepository>) {
        storage.write(json.encodeToString(repos))
    }
}
