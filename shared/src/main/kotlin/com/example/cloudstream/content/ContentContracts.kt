package com.example.cloudstream.content

import kotlinx.serialization.Serializable

/**
 * Minimal desktop-side content contracts.
 *
 * These are intentionally small and platform-agnostic so desktop UI/services
 * can be wired before full upstream plugin API parity is ported.
 */

@Serializable
enum class ContentType {
    MOVIE,
    TV_SERIES,
    ANIME,
    OTHER
}

@Serializable
data class SearchResult(
    val id: String,
    val name: String,
    val url: String,
    val apiName: String,
    val posterUrl: String? = null,
    val type: ContentType = ContentType.OTHER
)

@Serializable
data class EpisodeInfo(
    val id: String,
    val name: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val posterUrl: String? = null,
    val data: String? = null
)

@Serializable
data class MediaDetail(
    val id: String,
    val name: String,
    val url: String,
    val apiName: String,
    val posterUrl: String? = null,
    val backgroundPosterUrl: String? = null,
    val plot: String? = null,
    val year: Int? = null,
    val type: ContentType = ContentType.OTHER,
    val episodes: List<EpisodeInfo> = emptyList()
)

@Serializable
data class StreamSource(
    val name: String,
    val url: String,
    val quality: Int? = null,
    val referer: String? = null,
    val isM3u8: Boolean = false,
    val isDash: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
)

interface ContentProvider {
    val name: String

    suspend fun search(query: String): List<SearchResult>

    suspend fun load(result: SearchResult): MediaDetail

    suspend fun loadLinks(data: String): List<StreamSource>
}
