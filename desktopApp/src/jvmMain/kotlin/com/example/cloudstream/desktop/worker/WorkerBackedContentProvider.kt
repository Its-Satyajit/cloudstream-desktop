package com.example.cloudstream.desktop.worker

import com.example.cloudstream.content.ContentProvider
import com.example.cloudstream.content.ContentType
import com.example.cloudstream.content.EpisodeInfo
import com.example.cloudstream.content.MediaDetail
import com.example.cloudstream.content.SearchResult
import com.example.cloudstream.content.StreamSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Minimal adapter from WorkerProcessManager (plugin-worker IPC) to desktop ContentProvider.
 * Uses first loaded provider when providerName is null.
 */
class WorkerBackedContentProvider(
    private val worker: WorkerProcessManager,
    private val providerName: String? = null,
    override val name: String = providerName ?: "Worker Provider",
) : ContentProvider {

    override suspend fun search(query: String): List<SearchResult> = withContext(Dispatchers.IO) {
        worker.search(query = query, providerName = providerName).mapIndexedNotNull { idx, item ->
            val url = item.url.trim()
            if (url.isBlank()) return@mapIndexedNotNull null
            val nm = item.name.trim().ifBlank { url }
            SearchResult(
                id = url,
                name = nm,
                url = url,
                apiName = item.apiName?.trim()?.takeIf { it.isNotBlank() } ?: (providerName ?: name),
                type = item.type.toContentType(),
            )
        }
    }

    override suspend fun load(result: SearchResult): MediaDetail = withContext(Dispatchers.IO) {
        val d = worker.loadDetails(url = result.url, providerName = providerName)
        val episodes = d.episodes.mapIndexed { idx, ep ->
            EpisodeInfo(
                id = ep.data ?: "${result.id}-ep-$idx",
                name = ep.name,
                season = ep.season,
                episode = ep.episode,
                data = ep.data ?: d.dataUrl ?: d.url,
            )
        }.ifEmpty {
            val data = d.dataUrl ?: d.url ?: result.url
            listOf(EpisodeInfo(id = result.id, name = d.name ?: result.name, data = data))
        }
        MediaDetail(
            id = result.id,
            name = d.name ?: result.name,
            url = d.url ?: result.url,
            apiName = result.apiName,
            plot = d.plot,
            year = d.year,
            type = d.type.toContentType(),
            episodes = episodes,
        )
    }

    override suspend fun loadLinks(data: String): List<StreamSource> = withContext(Dispatchers.IO) {
        worker.loadLinks(data = data, providerName = providerName).map { link ->
            StreamSource(
                name = link.name ?: name,
                url = link.url,
                quality = link.quality,
                referer = link.referer,
                isM3u8 = link.isM3u8,
                isDash = link.isDash,
                headers = link.headers,
            )
        }
    }
}

private fun String?.toContentType(): ContentType = when (this?.uppercase()) {
    "MOVIE" -> ContentType.MOVIE
    "TVSERIES", "TV_SERIES" -> ContentType.TV_SERIES
    "ANIME" -> ContentType.ANIME
    else -> ContentType.OTHER
}
