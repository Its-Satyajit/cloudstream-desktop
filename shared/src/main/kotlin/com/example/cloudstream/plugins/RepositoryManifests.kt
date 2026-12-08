package com.example.cloudstream.plugins

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Offline-tolerant models for CloudStream repository manifests (cs-repos style).
 *
 * These are intentionally permissive: unknown/missing fields should not break parsing.
 */

@Serializable
data class RepositoryInfo(
    val name: String = "",
    val description: String? = null,
    val iconUrl: String? = null,
    @SerialName("manifestVersion") val manifestVersion: Int? = null,
    @SerialName("pluginLists") val pluginLists: List<String> = emptyList()
)

@Serializable
data class PluginListEntry(
    val name: String = "",
    val internalName: String = "",
    val description: String? = null,
    val url: String = "",
    val iconUrl: String? = null,
    val apiVersion: Int? = null,
    val repositoryUrl: String? = null,
    val fileSize: Long? = null,
    val status: Int? = null,
    val version: Int? = null,
    val language: String? = null,
    val tvTypes: List<String> = emptyList(),
    val authors: List<String> = emptyList(),
    val fileHash: String? = null,
)

/** Entry from upstream cs-repos `repos-db.json` (shortlink/index list). */
@Serializable
data class RepositoryIndexEntry(
    val url: String = "",
    val verified: Boolean = false
)

object RepositoryManifestParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun parseRepositoryInfo(text: String): RepositoryInfo = json.decodeFromString(text)

    fun parsePluginList(text: String): List<PluginListEntry> = json.decodeFromString(text)

    fun parseRepositoryIndex(text: String): List<RepositoryIndexEntry> = json.decodeFromString(text)
}
