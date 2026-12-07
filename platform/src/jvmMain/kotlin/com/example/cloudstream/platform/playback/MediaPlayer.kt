// CloudStream Desktop - Platform Media Playback Adapter
// Layer 3: Platform adapters for Linux/Windows
// 
// Architecture: Adapter pattern around libmpv (primary) or VLC (fallback)
// Based on upstream IPlayer interface but simplified for desktop

package com.example.cloudstream.platform.playback

import kotlin.js.JsExport

/**
 * Media playback adapter interface for cross-platform video playback.
 * 
 * This interface provides the minimum required functionality for video playback
 * as defined by ADR-0006 and the upstream IPlayer interface.
 * 
 * Implementation: libmpv-jni (primary), VLC/libvlc (fallback)
 */
@JsExport
interface MediaPlayer {
    
    /**
     * Initialize the player with the given media URL.
     * @param url Direct video URL or file path
     * @param startTime Optional start time in milliseconds
     * @return true if initialization succeeded
     */
    fun loadMedia(url: String, startTime: Long = 0L): Boolean
    
    /**
     * Start playback.
     */
    fun play()
    
    /**
     * Pause playback.
     */
    fun pause()
    
    /**
     * Stop playback and release resources.
     */
    fun stop()
    
    /**
     * Seek to a specific position.
     * @param position Position in milliseconds
     */
    fun seekTo(position: Long)
    
    /**
     * Get current playback position in milliseconds.
     */
    fun getPosition(): Long
    
    /**
     * Get media duration in milliseconds.
     * Returns -1 if duration is unknown.
     */
    fun getDuration(): Long
    
    /**
     * Set playback speed.
     * @param speed 1.0 = normal speed
     */
    fun setPlaybackSpeed(speed: Float)
    
    /**
     * Get current playback speed.
     */
    fun getPlaybackSpeed(): Float
    
    /**
     * Check if player is currently playing.
     */
    fun isPlaying(): Boolean
    
    /**
     * Set video surface/view for rendering.
     * Implementation-specific: may accept platform window handle or drawable.
     */
    fun setVideoSurface(surface: Any)
    
    /**
     * Register event listener for playback events.
     */
    fun addListener(listener: PlaybackEventListener)
    
    /**
     * Remove event listener.
     */
    fun removeListener(listener: PlaybackEventListener)
}

/**
 * Playback event types emitted by MediaPlayer.
 */
enum class PlaybackState {
    IDLE,      // Player ready, no media loaded
    LOADING,   // Media is loading
    PLAYING,   // Media is playing
    PAUSED,    // Media is paused
    BUFFERING, // Loading more data
    ENDED,     // Playback finished
    STOPPED,   // Playback explicitly stopped
    ERROR      // Playback error
}

/**
 * Playback event emitted by the player.
 */
data class PlaybackEvent(
    val state: PlaybackState,
    val position: Long,
    val duration: Long,
    val error: String? = null
)

/**
 * Listener interface for playback events.
 */
interface PlaybackEventListener {
    fun onEvent(event: PlaybackEvent)
}