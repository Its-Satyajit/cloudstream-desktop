package com.example.cloudstream.desktop.playback.session

import com.example.cloudstream.content.StreamSource
import com.example.cloudstream.desktop.playback.PlaybackLaunchRequest
import com.example.cloudstream.desktop.playback.PlaybackLaunchResult
import com.example.cloudstream.desktop.playback.PlaybackLauncher
import com.example.cloudstream.desktop.playback.ipc.MpvIpcTransport
import com.example.cloudstream.platform.playback.MediaPlayerFactory
import com.example.cloudstream.platform.playback.PlaybackBackend
import com.example.cloudstream.watchhistory.PlaybackPosition
import com.example.cloudstream.watchhistory.WatchHistoryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.collections.linkedMapOf
import kotlin.runCatching

/**
 * Manages mpv playback sessions.
 * Replaces previous session on new launch request (per existing policy).
 */
class MpvSessionManager(
    val executable: String = MpvSessionManager.resolveMpvExecutable(),
    private val watchHistoryRepository: WatchHistoryRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : PlaybackLauncher {

    private val currentSession = AtomicReference<MpvSession?>(null)
    private val currentSocketPath = AtomicReference<String?>(null)

    override fun launch(request: PlaybackLaunchRequest): PlaybackLaunchResult {
        // Stop any existing session
        stopCurrentSession()

        // Create IPC socket
        val socketPath = createSocketPath() ?: return PlaybackLaunchResult(
            backend = MediaPlayerFactory.selectBackend(request.source.url),
            source = request.source,
            message = "Failed to create IPC socket",
            launched = false
        )

        currentSocketPath.set(socketPath)

        // Build mpv arguments
        val args = buildMpvArgs(request, socketPath)

        // Launch mpv process
        val process = runCatching {
            ProcessBuilder(args)
                .redirectErrorStream(true)
                .start()
        }.getOrElse { e ->
            cleanupSocket(socketPath)
            return PlaybackLaunchResult(
                backend = MediaPlayerFactory.selectBackend(request.source.url),
                source = request.source,
                message = "Failed to start mpv: ${e.message}",
                launched = false
            )
        }

        // Create IPC transport
        val ipcTransport = MpvIpcTransport(socketPath)

        // Create and start session
        val session = MpvSession(
            request = request,
            ipcTransport = ipcTransport,
            process = process,
            socketPath = socketPath,
            watchHistoryRepository = watchHistoryRepository,
            scope = scope,
        )

        currentSession.set(session)

        // Connect IPC asynchronously
        scope.launch {
            val connectResult = ipcTransport.connect()
            if (connectResult.isFailure) {
                val errorMsg = connectResult.exceptionOrNull()?.message ?: "IPC connection failed"
                session.stop()
                return@launch
            }
        }

        session.start()

        // Seek to resume position if provided
        if (request.resumePositionMs > 0) {
            scope.launch {
                delay(500) // Wait for playback to start
                session.seek(request.resumePositionMs)
            }
        }

        val backend = MediaPlayerFactory.selectBackend(request.source.url)

        return PlaybackLaunchResult(
            backend = backend,
            source = request.source,
            message = "Playback started via mpv (${backend.name})",
            launched = true
        )
    }

    /**
     * Get the current session status for UI observation.
     */
    fun getCurrentSessionStatus(): StateFlow<SessionStatus> {
        return currentSession.get()?.status ?: MutableStateFlow(SessionStatus.TERMINATED).also { it.value = SessionStatus.TERMINATED }
    }

    /**
     * Get the current session position for UI observation.
     */
    fun getCurrentSessionPosition(): StateFlow<Long> {
        return currentSession.get()?.positionMs ?: MutableStateFlow(0L)
    }

    /**
     * Get the current session duration for UI observation.
     */
    fun getCurrentSessionDuration(): StateFlow<Long> {
        return currentSession.get()?.durationMs ?: MutableStateFlow(0L)
    }

    /**
     * Get the current session error for UI observation.
     */
    fun getCurrentSessionError(): StateFlow<String?> {
        return currentSession.get()?.error ?: MutableStateFlow(null)
    }

    /**
     * Seek current session to position.
     */
    suspend fun seekCurrentSession(positionMs: Long): Boolean {
        return currentSession.get()?.seek(positionMs) ?: false
    }

    /**
     * Pause or resume current session.
     */
    suspend fun setCurrentSessionPaused(paused: Boolean): Boolean {
        return currentSession.get()?.setPaused(paused) ?: false
    }

    /**
     * Stop current session and clean up.
     */
    fun stopCurrentSession() {
        val session = currentSession.getAndSet(null)
        session?.stop()
        val socketPath = currentSocketPath.getAndSet(null)
        socketPath?.let { cleanupSocket(it) }
    }

    /**
     * Close the manager and clean up all resources.
     */
    fun close() {
        stopCurrentSession()
        scope.coroutineContext[Job]?.cancel()
    }

    /**
     * Get resume position for a media URL from watch history.
     * Returns 0 for live streams, completed media, or very short watches.
     */
    suspend fun getResumePosition(url: String): Long {
        val position = watchHistoryRepository.getLastWatched(url)
        return position?.let { pos ->
            if (pos.duration <= 0) 0L else pos.position // 0 for live/unknown duration
        } ?: 0L
    }

    /**
     * Check if media is completed (90% watched).
     */
    suspend fun isCompleted(url: String): Boolean {
        val position = watchHistoryRepository.getLastWatched(url)
        return position?.let { pos ->
            pos.duration > 0 && pos.progress >= 90
        } ?: false
    }

    private fun createSocketPath(): String? {
        return try {
            val tempDir = Files.createTempDirectory("cloudstream-mpv-")
            val socketFile = File(tempDir.toFile(), "mpv-socket-${System.nanoTime()}")
            socketFile.deleteOnExit()
            socketFile.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    private fun cleanupSocket(socketPath: String) {
        runCatching { File(socketPath).delete() }
        runCatching { File(socketPath).parentFile?.delete() }
    }

    fun buildMpvArgs(request: PlaybackLaunchRequest, socketPath: String): List<String> {
        val args = mutableListOf<String>(
            executable,
            "--force-window=yes",
            "--no-terminal",
            "--input-ipc-server=$socketPath",
            "--pause=no",
            "--keep-open=no",
        )

        // Add title
        if (request.title.isNotBlank()) {
            args.add("--title=${request.title}")
        }

        // Add headers (referer + custom headers)
        val headerMap = linkedMapOf<String, String>()
        if (request.source.referer?.isNotBlank() == true) {
            headerMap["Referer"] = request.source.referer!!
        }
        request.source.headers.forEach { (k, v) ->
            // Validate header name: no colons, not empty, no newlines
            // Validate header value: not empty, no newlines
            if (k.isNotBlank() && !k.contains(":") && v.isNotBlank() && !v.contains("\n") && !v.contains("\r")) {
                headerMap[k] = v
            }
        }
        headerMap.forEach { (k, v) ->
            args.add("--http-header-fields=$k: $v")
        }

        // URL must be the last argument
        args.add(request.source.url)
        return args
    }

    companion object {
        fun resolveMpvExecutable(): String {
            // Check common locations
            val candidates = listOf(
                "mpv",
                "/usr/bin/mpv",
                "/usr/local/bin/mpv",
                "/opt/homebrew/bin/mpv",
            )

            for (candidate in candidates) {
                if (File(candidate).exists() || runCatching { ProcessBuilder("which", candidate).start().waitFor() == 0 }.getOrDefault(false)) {
                    return candidate
                }
            }

            // Default fallback
            return "mpv"
        }
    }
}