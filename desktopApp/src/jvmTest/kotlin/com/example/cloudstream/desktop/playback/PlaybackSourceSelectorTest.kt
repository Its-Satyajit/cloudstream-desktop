package com.example.cloudstream.desktop.playback

import com.example.cloudstream.content.StreamSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class PlaybackSourceSelectorTest {
    private val sources = listOf(
        StreamSource(name = "1080p", url = "https://example.com/1080.m3u8", quality = 1080, isM3u8 = true),
        StreamSource(name = "720p", url = "https://example.com/720.m3u8", quality = 720, isM3u8 = true),
        StreamSource(name = "480p", url = "https://example.com/480.m3u8", quality = 480, isM3u8 = true),
    )

    @Test
    fun `returns null for empty list`() {
        assertNull(PlaybackSourceSelector.select(emptyList(), "1080p"))
    }

    @Test
    fun `prefers matching quality name`() {
        assertEquals("https://example.com/720.m3u8", PlaybackSourceSelector.select(sources, "720p")?.url)
    }

    @Test
    fun `matches numeric quality`() {
        assertEquals("https://example.com/1080.m3u8", PlaybackSourceSelector.select(sources, "1080")?.url)
    }

    @Test
    fun `falls back to first when no preference`() {
        assertEquals("https://example.com/1080.m3u8", PlaybackSourceSelector.select(sources, null)?.url)
    }
}
