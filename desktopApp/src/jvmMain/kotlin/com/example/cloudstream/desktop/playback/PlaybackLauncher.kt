package com.example.cloudstream.desktop.playback

import com.example.cloudstream.content.StreamSource
import com.example.cloudstream.platform.playback.MediaPlayer
import com.example.cloudstream.platform.playback.MediaPlayerFactory
import com.example.cloudstream.platform.playback.PlaybackBackend

data class PlaybackLaunchRequest(
    val title: String,
    val source: StreamSource,
    val resumePositionMs: Long = 0L
)

data class PlaybackLaunchResult(
    val backend: PlaybackBackend,
    val source: StreamSource,
    val message: String,
    val launched: Boolean
)

fun interface PlaybackLauncher {
    fun launch(request: PlaybackLaunchRequest): PlaybackLaunchResult
}

/**
 * Selects a playback backend from the source URL and optionally delegates to a
 * real MediaPlayer factory. Native playback is intentionally not started by
 * default because libmpv/VLC runtime wiring is a later phase.
 */
class DefaultPlaybackLauncher(
    private val backendSelector: (String) -> PlaybackBackend = MediaPlayerFactory::selectBackend,
    private val playerFactory: ((String) -> MediaPlayer)? = null
) : PlaybackLauncher {
    override fun launch(request: PlaybackLaunchRequest): PlaybackLaunchResult {
        val backend = backendSelector(request.source.url)
        val player = runCatching { playerFactory?.invoke(request.source.url) }.getOrNull()
        if (player != null) {
            val ok = runCatching {
                player.loadMedia(request.source.url, 0L) && run { player.play(); true }
            }.getOrDefault(false)
            return PlaybackLaunchResult(
                backend = backend,
                source = request.source,
                message = if (ok) "Playback started (${backend.name})" else "Player failed to load media (${backend.name})",
                launched = ok
            )
        }
        return PlaybackLaunchResult(
            backend = backend,
            source = request.source,
            message = "Selected ${backend.name} for ${request.title} (native runtime not wired)",
            launched = false
        )
    }
}
