package com.example.cloudstream.desktop.playback

import com.example.cloudstream.desktop.playback.session.MpvSessionManager
import com.example.cloudstream.desktop.playback.session.SessionStatus
import com.example.cloudstream.watchhistory.WatchHistoryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import java.io.Closeable
import java.util.concurrent.atomic.AtomicReference

/**
 * External mpv launcher using MpvSessionManager for IPC-based session management.
 * Policy: a new Play request replaces the previous player process.
 * shortcut: external process only (no embedded rendering); upgrade to embedded libmpv when JNI/runtime is packaged.
 */
class ExternalMpvLauncher(
    private val executable: String = MpvSessionManager.resolveMpvExecutable(),
    private val watchHistoryRepository: WatchHistoryRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : PlaybackLauncher, Closeable {

    private val sessionManager = MpvSessionManager(executable, watchHistoryRepository, scope)

    override fun launch(request: PlaybackLaunchRequest): PlaybackLaunchResult {
        return sessionManager.launch(request)
    }

    /** Get the current session observation for UI/diagnostics. */
    fun lastObservation(): SessionStatus? = sessionManager.getCurrentSessionStatus().value

    /** Get current playback position in milliseconds. */
    fun currentPositionMs(): Long = sessionManager.getCurrentSessionPosition().value

    /** Get current media duration in milliseconds. */
    fun currentDurationMs(): Long = sessionManager.getCurrentSessionDuration().value

    /** Get current error if any. */
    fun currentError(): String? = sessionManager.getCurrentSessionError().value

    /** Check if a playback session is currently active. */
    fun hasActiveSession(): Boolean = sessionManager.getCurrentSessionStatus().value != null

    override fun close() {
        sessionManager.close()
    }

    /**
     * Get resume position for a media URL from watch history.
     * Returns 0 for live streams, completed media, or very short watches.
     */
    suspend fun getResumePosition(url: String): Long = sessionManager.getResumePosition(url)

    /**
     * Check if media is completed (90% watched).
     */
    suspend fun isCompleted(url: String): Boolean = sessionManager.isCompleted(url)

    companion object {
        @Deprecated("Use MpvSessionManager.resolveMpvExecutable()", ReplaceWith("MpvSessionManager.resolveMpvExecutable()"))
        fun resolveMpvExecutable(): String = MpvSessionManager.resolveMpvExecutable()
    }
}