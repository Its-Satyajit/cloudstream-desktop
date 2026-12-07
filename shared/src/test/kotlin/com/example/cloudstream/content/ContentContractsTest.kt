package com.example.cloudstream.content

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ContentContractsTest {

    @Test
    fun fakeProviderReturnsSearchLoadAndLinks() = runTest {
        val provider = FakeContentProvider()

        val results = provider.search("demo")
        assertEquals(1, results.size)
        assertEquals("demo-1", results[0].id)

        val detail = provider.load(results[0])
        assertEquals("Demo Movie", detail.name)
        assertEquals(2, detail.episodes.size)

        val links = provider.loadLinks(detail.episodes.first().data ?: "")
        assertEquals(1, links.size)
        assertEquals("https://example.com/video.m3u8", links[0].url)
    }
}

private class FakeContentProvider : ContentProvider {
    override val name: String = "fake"

    override suspend fun search(query: String): List<SearchResult> {
        return listOf(
            SearchResult(
                id = "demo-1",
                name = "Demo Movie",
                url = "https://example.com/demo",
                apiName = name,
                type = ContentType.MOVIE
            )
        )
    }

    override suspend fun load(result: SearchResult): MediaDetail {
        return MediaDetail(
            id = result.id,
            name = result.name,
            url = result.url,
            apiName = name,
            type = result.type,
            episodes = listOf(
                EpisodeInfo(id = "ep-1", name = "Episode 1", episode = 1, data = "ep-1-data"),
                EpisodeInfo(id = "ep-2", name = "Episode 2", episode = 2, data = "ep-2-data")
            )
        )
    }

    override suspend fun loadLinks(data: String): List<StreamSource> {
        return listOf(StreamSource(name = "Main", url = "https://example.com/video.m3u8", isM3u8 = true))
    }
}
