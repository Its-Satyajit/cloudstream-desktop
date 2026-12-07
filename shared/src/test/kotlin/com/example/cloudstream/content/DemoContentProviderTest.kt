package com.example.cloudstream.content

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DemoContentProviderTest {
    private val provider = DemoContentProvider()

    @Test
    fun search_returnsAllWhenQueryBlank() = runTest {
        val results = provider.search("")

        assertEquals(3, results.size)
        assertTrue(results.any { it.name == "Big Buck Bunny" })
    }

    @Test
    fun search_filtersByName() = runTest {
        val results = provider.search("sintel")

        assertEquals(listOf("Sintel"), results.map { it.name })
    }

    @Test
    fun load_returnsDetailWithEpisodes() = runTest {
        val result = provider.search("tears").single()
        val detail = provider.load(result)

        assertEquals("Tears of Steel", detail.name)
        assertEquals(2, detail.episodes.size)
        assertEquals(ContentType.TV_SERIES, detail.type)
    }

    @Test
    fun loadLinks_returnsPlayableSource() = runTest {
        val links = provider.loadLinks("https://example.com/video.m3u8")

        assertEquals(1, links.size)
        assertEquals(true, links.single().isM3u8)
    }
}
