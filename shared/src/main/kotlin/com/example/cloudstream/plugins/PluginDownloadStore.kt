package com.example.cloudstream.plugins

import com.example.cloudstream.storage.VersionedJson
import com.example.cloudstream.watchhistory.WatchHistoryStorage
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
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
    private var writeEnabled: Boolean = true

    fun list(): List<DownloadedPlugin> {
        val raw = storage.read() ?: return emptyList()
        val unwrapped = VersionedJson.unwrapOrInvalid(raw)
        val dataText = when (unwrapped) {
            is VersionedJson.UnwrapResult.Invalid -> {
                writeEnabled = false
                return emptyList() // fail closed: preserve original file
            }
            is VersionedJson.UnwrapResult.Legacy -> {
                if (!storage.backupLegacyIfNeeded(raw)) { writeEnabled = false; return emptyList() }
                val parsed = runCatching { json.decodeFromString<List<DownloadedPlugin>>(unwrapped.data.toString()) }.getOrElse {
                    writeEnabled = false; return emptyList()
                }
                persist(parsed.sortedByDescending { it.downloadedAt })
                return parsed.sortedByDescending { it.downloadedAt }
            }
            is VersionedJson.UnwrapResult.Versioned -> unwrapped.data.toString()
        }
        return runCatching { json.decodeFromString<List<DownloadedPlugin>>(dataText) }.getOrElse {
            writeEnabled = false
            emptyList()
        }.sortedByDescending { it.downloadedAt }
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
        if (!writeEnabled) return
        val payload = json.encodeToJsonElement(ListSerializer(DownloadedPlugin.serializer()), items)
        storage.write(VersionedJson.wrap(payload))
    }
}
