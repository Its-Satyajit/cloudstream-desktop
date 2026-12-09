package com.example.cloudstream.plugins

import com.example.cloudstream.watchhistory.WatchHistoryStorage
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class DownloadedPluginState {
    DOWNLOADED,
    INVALID,
}

@Serializable
data class DownloadedPlugin(
    val internalName: String,
    val name: String,
    val version: Int? = null,
    val repositoryUrl: String = "",
    val sourceUrl: String = "",
    val filePath: String = "",
    val sha256: String = "",
    val fileSize: Long = 0L,
    val state: DownloadedPluginState = DownloadedPluginState.DOWNLOADED,
    val downloadedAt: Long = System.currentTimeMillis(),
    val statusLabel: String = "Downloaded (not activated)",
)

class PluginDownloadStore(
    private val storage: WatchHistoryStorage,
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
) {
    fun list(): List<DownloadedPlugin> {
        val raw = storage.read() ?: return emptyList()
        return runCatching { json.decodeFromString<List<DownloadedPlugin>>(raw) }.getOrElse { emptyList() }
            .sortedByDescending { it.downloadedAt }
    }

    fun upsert(entry: DownloadedPlugin): List<DownloadedPlugin> {
        val updated = list().filterNot { sameIdentity(it, entry) } + entry
        persist(updated.sortedByDescending { it.downloadedAt })
        return list()
    }

    fun remove(internalName: String, repositoryUrl: String): List<DownloadedPlugin> {
        val updated = list().filterNot { it.internalName == internalName && it.repositoryUrl == repositoryUrl }
        persist(updated)
        return list()
    }

    fun find(internalName: String, repositoryUrl: String): DownloadedPlugin? {
        return list().firstOrNull { it.internalName == internalName && it.repositoryUrl == repositoryUrl }
    }

    private fun sameIdentity(a: DownloadedPlugin, b: DownloadedPlugin): Boolean {
        return a.internalName == b.internalName && a.repositoryUrl == b.repositoryUrl
    }

    private fun persist(items: List<DownloadedPlugin>) {
        storage.write(json.encodeToString(items))
    }
}
