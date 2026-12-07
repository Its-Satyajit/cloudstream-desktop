package com.example.cloudstream.content

/**
 * Deterministic demo provider used by the desktop shell until real upstream
 * extension loading (Phase 3.3+) is wired.
 */
class DemoContentProvider : ContentProvider {
    override val name: String = "Demo Library"

    private val catalog = listOf(
        MediaDetail(
            id = "demo-1",
            name = "Big Buck Bunny",
            url = "https://example.com/big-buck-bunny",
            apiName = name,
            posterUrl = "https://peach.blender.org/wp-content/uploads/title_anouncement.jpg?x11217",
            plot = "A large rabbit deals with three bullying rodents.",
            year = 2008,
            type = ContentType.MOVIE,
            episodes = listOf(
                EpisodeInfo(id = "demo-1-ep1", name = "Feature", episode = 1, data = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8")
            )
        ),
        MediaDetail(
            id = "demo-2",
            name = "Sintel",
            url = "https://example.com/sintel",
            apiName = name,
            posterUrl = "https://durian.blender.org/wp-content/uploads/2010/05/sintel_poster.jpg",
            plot = "A young woman searches for a dragon she once befriended.",
            year = 2010,
            type = ContentType.MOVIE,
            episodes = listOf(
                EpisodeInfo(id = "demo-2-ep1", name = "Feature", episode = 1, data = "https://bitdash-a.akamaihd.net/content/sintel/hls/playlist.m3u8")
            )
        ),
        MediaDetail(
            id = "demo-3",
            name = "Tears of Steel",
            url = "https://example.com/tears-of-steel",
            apiName = name,
            plot = "A group of warriors and scientists gather at the Oude Kerk to save the world.",
            year = 2012,
            type = ContentType.TV_SERIES,
            episodes = listOf(
                EpisodeInfo(id = "demo-3-s1e1", name = "Part 1", season = 1, episode = 1, data = "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8"),
                EpisodeInfo(id = "demo-3-s1e2", name = "Part 2", season = 1, episode = 2, data = "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8")
            )
        )
    )

    override suspend fun search(query: String): List<SearchResult> {
        val q = query.trim()
        val matches = if (q.isEmpty()) catalog else catalog.filter {
            it.name.contains(q, ignoreCase = true) || (it.plot?.contains(q, ignoreCase = true) == true)
        }
        return matches.map { it.toSearchResult() }
    }

    override suspend fun load(result: SearchResult): MediaDetail {
        return catalog.firstOrNull { it.id == result.id || it.url == result.url }
            ?: error("Demo item not found: ${result.id}")
    }

    override suspend fun loadLinks(data: String): List<StreamSource> {
        if (data.isBlank()) return emptyList()
        return listOf(
            StreamSource(
                name = "$name HLS",
                url = data,
                isM3u8 = data.contains(".m3u8", ignoreCase = true)
            )
        )
    }

    private fun MediaDetail.toSearchResult(): SearchResult = SearchResult(
        id = id,
        name = name,
        url = url,
        apiName = apiName,
        posterUrl = posterUrl,
        type = type
    )
}
