package com.example.cloudstream.platform.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MediaPlayerFactoryTest {

    @Test
    fun `selects VLC for DRM urls`() {
        assertEquals(PlaybackBackend.VLC, MediaPlayerFactory.selectBackend("https://example.com/widevine/stream.mpd"))
        assertEquals(PlaybackBackend.VLC, MediaPlayerFactory.selectBackend("https://example.com/playready/video"))
        assertEquals(PlaybackBackend.VLC, MediaPlayerFactory.selectBackend("https://example.com/fairplay/master.m3u8"))
    }

    @Test
    fun `selects libmpv for normal urls`() {
        assertEquals(PlaybackBackend.LIBMPV, MediaPlayerFactory.selectBackend("https://example.com/video.mp4"))
        assertEquals(PlaybackBackend.LIBMPV, MediaPlayerFactory.selectBackend("/home/user/movie.mkv"))
    }

    @Test
    fun `isDrmUrl detects drm markers`() {
        assertTrue(MediaPlayerFactory.isDrmUrl("https://cdn.example.com/WIDEVINE/manifest.mpd"))
        assertFalse(MediaPlayerFactory.isDrmUrl("https://cdn.example.com/video.mp4"))
    }

    @Test
    fun `createForUrl uses selected backend factory`() {
        val libmpv = FakeMediaPlayer("libmpv")
        val vlc = FakeMediaPlayer("vlc")

        val chosenLibmpv = MediaPlayerFactory.createForUrl(
            url = "https://example.com/video.mp4",
            libmpv = { libmpv },
            vlc = { vlc }
        )
        val chosenVlc = MediaPlayerFactory.createForUrl(
            url = "https://example.com/widevine/stream",
            libmpv = { libmpv },
            vlc = { vlc }
        )

        assertEquals("libmpv", (chosenLibmpv as FakeMediaPlayer).name)
        assertEquals("vlc", (chosenVlc as FakeMediaPlayer).name)
    }
}

private class FakeMediaPlayer(val name: String) : MediaPlayer {
    override fun loadMedia(url: String, startTime: Long): Boolean = true
    override fun play() {}
    override fun pause() {}
    override fun stop() {}
    override fun seekTo(position: Long) {}
    override fun getPosition(): Long = 0L
    override fun getDuration(): Long = -1L
    override fun setPlaybackSpeed(speed: Float) {}
    override fun getPlaybackSpeed(): Float = 1.0f
    override fun isPlaying(): Boolean = false
    override fun setVideoSurface(surface: Any) {}
    override fun addListener(listener: PlaybackEventListener) {}
    override fun removeListener(listener: PlaybackEventListener) {}
}
