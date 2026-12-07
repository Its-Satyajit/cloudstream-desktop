package com.example.cloudstream.desktop.playback

import com.example.cloudstream.content.StreamSource
import com.example.cloudstream.platform.playback.MediaPlayer
import com.example.cloudstream.platform.playback.PlaybackBackend
import com.example.cloudstream.platform.playback.PlaybackEventListener
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DefaultPlaybackLauncherTest {

    @Test
    fun selectsBackendWithoutStartingNativeRuntimeByDefault() {
        val launcher = DefaultPlaybackLauncher()

        val result = launcher.launch(
            PlaybackLaunchRequest(
                title = "Demo",
                source = StreamSource(name = "Demo HLS", url = "https://example.com/video.m3u8", isM3u8 = true)
            )
        )

        assertEquals(PlaybackBackend.LIBMPV, result.backend)
        assertFalse(result.launched)
        assertTrue(result.message.contains("LIBMPV"))
    }

    @Test
    fun selectsVlcForDrmSource() {
        val launcher = DefaultPlaybackLauncher()

        val result = launcher.launch(
            PlaybackLaunchRequest(
                title = "DRM Demo",
                source = StreamSource(name = "DRM", url = "https://example.com/widevine/stream.mpd")
            )
        )

        assertEquals(PlaybackBackend.VLC, result.backend)
        assertFalse(result.launched)
    }

    @Test
    fun delegatesToInjectedPlayerFactory() {
        val fake = FakeMediaPlayer(loadResult = true)
        val launcher = DefaultPlaybackLauncher(playerFactory = { fake })

        val result = launcher.launch(
            PlaybackLaunchRequest(
                title = "Demo",
                source = StreamSource(name = "Demo", url = "https://example.com/video.mp4")
            )
        )

        assertTrue(result.launched)
        assertEquals("https://example.com/video.mp4", fake.loadedUrl)
        assertTrue(fake.playCalled)
    }

    private class FakeMediaPlayer(private val loadResult: Boolean) : MediaPlayer {
        var loadedUrl: String? = null
        var playCalled: Boolean = false

        override fun loadMedia(url: String, startTime: Long): Boolean {
            loadedUrl = url
            return loadResult
        }
        override fun play() { playCalled = true }
        override fun pause() {}
        override fun stop() {}
        override fun seekTo(position: Long) {}
        override fun getPosition(): Long = 0
        override fun getDuration(): Long = -1
        override fun setPlaybackSpeed(speed: Float) {}
        override fun getPlaybackSpeed(): Float = 1f
        override fun isPlaying(): Boolean = playCalled
        override fun setVideoSurface(surface: Any) {}
        override fun addListener(listener: PlaybackEventListener) {}
        override fun removeListener(listener: PlaybackEventListener) {}
    }
}
