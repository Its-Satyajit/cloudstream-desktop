package com.example.cloudstream.desktop.ui

import com.example.cloudstream.content.EpisodeInfo
import com.example.cloudstream.content.MediaDetail

internal fun normalizeSearchQuery(raw: String): String = raw.trim()

internal fun shouldApplySearchResult(requestId: Long, latestRequestId: Long): Boolean = requestId == latestRequestId

internal fun episodeLabel(ep: EpisodeInfo): String {
    val prefix = listOfNotNull(ep.season?.let { "S$it" }, ep.episode?.let { "E$it" }).joinToString("")
    val name = ep.name?.takeIf { it.isNotBlank() }
    return when {
        prefix.isNotBlank() && name != null -> "$prefix · $name"
        prefix.isNotBlank() -> prefix
        name != null -> name
        else -> "Episode"
    }
}

internal fun hasNavigableEpisodes(detail: MediaDetail): Boolean {
    if (detail.episodes.size > 1) return true
    val only = detail.episodes.singleOrNull() ?: return false
    return only.season != null || only.episode != null || detail.episodes.size > 1
}

internal fun groupEpisodesBySeason(episodes: List<EpisodeInfo>): List<Pair<Int?, List<EpisodeInfo>>> {
    return episodes.groupBy { it.season }.entries
        .sortedWith(compareBy(nullsLast()) { it.key })
        .map { (season, eps) -> season to eps.sortedWith(compareBy<EpisodeInfo, Int?>(nullsLast()) { it.episode }.thenBy { it.name.orEmpty() }) }
}
