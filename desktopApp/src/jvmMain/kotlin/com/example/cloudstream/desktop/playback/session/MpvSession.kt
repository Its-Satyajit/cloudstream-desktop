package com.example.cloudstream.desktop.playback.session

import com.example.cloudstream.content.StreamSource
import com.example.cloudstream.desktop.playback.PlaybackLaunchRequest
import com.example.cloudstream.desktop.playback.ipc.MpvEvent
import com.example.cloudstream.desktop.playback.ipc.MpvIpcTransport
import com.example.cloudstream.watchhistory.PlaybackPosition
import com.example.cloudstream.watchhistory.WatchHistoryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.runCatching

/**
 * Manages a single mpv playback session lifecycle.
 * Handles process spawning, IPC connection, property observation, and watch-history persistence.
 */
class MpvSession(
    private val request: PlaybackLaunchRequest,
    private val ipcTransport: MpvIpcTransport,
    private val process: Process,
    private val socketPath: String,
    private val watchHistoryRepository: WatchHistoryRepository,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {

    // Session state
    private val _status = MutableStateFlow<SessionStatus>(SessionStatus.CONNECTING)
    val status: StateFlow<SessionStatus> = _status

    private val _positionMs = MutableStateFlow<Long>(0)
    val positionMs: StateFlow<Long> = _positionMs

    private val _durationMs = MutableStateFlow<Long>(0)
    val durationMs: StateFlow<Long> = _durationMs

    private val _paused = MutableStateFlow<Boolean>(false)
    val paused: StateFlow<Boolean> = _paused

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    // Internal state
    private val isRunning = AtomicBoolean(true)
    private val lastPersistedPosition = AtomicReference<Long>(0)
    private val persistenceJob = AtomicReference<Job?>(null)
    private val eventJob = AtomicReference<Job?>(null)
    private val processJob = AtomicReference<Job?>(null)

    // Completion threshold (90%)
    companion object {
        const val COMPLETION_THRESHOLD = 0.90
        const val PERSISTENCE_INTERVAL_MS = 10_000L
        const val MIN_POSITION_FOR_RESUME_MS = 60_000L // 1 minute
    }

    /**
     * Start the session: connect IPC, observe properties, start persistence.
     */
    fun start() {
        scope.launch { connectAndObserve() }
        scope.launch { monitorProcess() }
        startPersistence()
    }

    private suspend fun connectAndObserve() {
        val connectResult = ipcTransport.connect()
        if (connectResult.isFailure) {
            val errorMsg = connectResult.exceptionOrNull()?.message ?: "IPC connection failed"
            _status.value = SessionStatus.FAILED
            _error.value = errorMsg
            cleanup()
            return
        }

        _status.value = SessionStatus.CONNECTED

        // Observe properties
        val observeCommands: List<List<Any>> = listOf(
            listOf("observe_property", 1, "time-pos"),
            listOf("observe_property", 2, "pause"),
            listOf("observe_property", 3, "eof-reason"),
            listOf("observe_property", 4, "duration"),
            listOf("observe_property", 5, "path"),
        )

        for (cmd in observeCommands) {
            ipcTransport.sendCommand(*cmd.toTypedArray())
        }

        // Get initial properties
        ipcTransport.sendCommand("get_property", "duration")
        ipcTransport.sendCommand("get_property", "track-list")
        ipcTransport.sendCommand("get_property", "video-format")
        ipcTransport.sendCommand("get_property", "audio-codec-name")

        _status.value = SessionStatus.PLAYING

        // Event loop
        eventJob.set(scope.launch {
            ipcTransport.events.consumeEach { event ->
                handleEvent(event)
            }
        })
    }

    private fun handleEvent(event: MpvEvent) {
        when (event) {
            is MpvEvent.PropertyChange -> {
                when (event.name) {
                    "time-pos" -> {
                        event.data?.let { json ->
                            val pos = (json as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
                            _positionMs.value = (pos * 1000).toLong()
                            maybeTriggerPersistence((pos * 1000).toLong())
                        }
                    }
                    "duration" -> {
                        event.data?.let { json ->
                            val dur = (json as? JsonPrimitive)?.content?.toDoubleOrNull() ?: 0.0
                            _durationMs.value = (dur * 1000).toLong()
                        }
                    }
                    "pause" -> {
                        event.data?.let { json ->
                            val paused = (json as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false
                            _paused.value = paused
                            if (paused) {
                                triggerPersistence()
                            }
                        }
                    }
                    "eof-reason" -> {
                        event.data?.let { json ->
                            val reason = (json as? JsonPrimitive)?.content ?: "unknown"
                            if (reason != "quit") {
                                // End of file reached naturally
                                handleEndOfFile()
                            }
                        }
                    }
                    "path" -> {
                        // File changed - could be playlist advance
                    }
                }
            }
            is MpvEvent.Lifecycle -> {
                when (event.event) {
                    "end-file" -> handleEndOfFile()
                    "shutdown" -> {
                        _status.value = SessionStatus.TERMINATED
                        cleanup()
                    }
                }
            }
            is MpvEvent.Other -> {
                // Ignore other events
            }
        }
    }

    private fun handleEndOfFile() {
        if (_status.value != SessionStatus.TERMINATED && _status.value != SessionStatus.FAILED) {
            triggerPersistence()
            val completed = isCompleted()
            _status.value = if (completed) SessionStatus.COMPLETED else SessionStatus.TERMINATED
            cleanup()
        }
    }

    private fun isCompleted(): Boolean {
        val pos = _positionMs.value
        val dur = _durationMs.value
        return dur > 0 && (pos.toDouble() / dur) >= COMPLETION_THRESHOLD
    }

    private suspend fun monitorProcess() {
        runCatching {
            process.waitFor()
        }.onFailure { _ ->
            if (isRunning.get()) {
                _status.value = SessionStatus.FAILED
                _error.value = "mpv process exited unexpectedly"
                triggerPersistence()
                cleanup()
            }
        }
    }

    private fun startPersistence() {
        persistenceJob.set(scope.launch {
            while (isRunning.get()) {
                delay(PERSISTENCE_INTERVAL_MS)
                if (isRunning.get() && _status.value == SessionStatus.PLAYING) {
                    triggerPersistence()
                }
            }
        })
    }

    private fun maybeTriggerPersistence(currentPos: Long) {
        val last = lastPersistedPosition.get()
        if (currentPos - last > 5000) { // More than 5s since last persist
            triggerPersistence()
        }
    }

    private fun triggerPersistence() {
        val pos = _positionMs.value
        val dur = _durationMs.value
        lastPersistedPosition.set(pos)

        scope.launch {
            val position = PlaybackPosition(
                position = pos,
                duration = if (dur > 0) dur else 1, // Use 1 for unknown duration
                timestamp = System.currentTimeMillis()
            )
            watchHistoryRepository.saveWatchProgress(
                id = request.source.url,
                title = request.title,
                position = position,
                thumbnailUrl = null,
                type = com.example.cloudstream.watchhistory.MediaType.OTHER
            )
        }
    }

    /**
     * Get the resume position for this session.
     * Returns 0 for live streams, completed media, or very short watches.
     */
    fun getResumePosition(): Long {
        val pos = _positionMs.value
        val dur = _durationMs.value

        // Unknown duration = live stream
        if (dur <= 0) return 0L

        // Already completed
        if (pos >= dur) return 0L

        // Less than minimum watch time
        if (pos < MIN_POSITION_FOR_RESUME_MS) return 0L

        return pos
    }

    /**
     * Seek to a specific position.
     */
    suspend fun seek(positionMs: Long): Boolean {
        if (!ipcTransport.isConnected) return false
        val result = ipcTransport.sendCommand("set_property", "time-pos", positionMs / 1000.0)
        return result.fold(
            onSuccess = { true },
            onFailure = { false }
        )
    }

    /**
     * Pause or resume playback.
     */
    suspend fun setPaused(paused: Boolean): Boolean {
        if (!ipcTransport.isConnected) return false
        val result = ipcTransport.sendCommand("set_property", "pause", paused)
        return result.fold(
            onSuccess = { true },
            onFailure = { false }
        )
    }

    /**
     * Stop playback and clean up.
     */
    fun stop() {
        isRunning.set(false)
        if (ipcTransport.isConnected) {
            // Send quit without waiting for response (non-suspend context)
            scope.launch { ipcTransport.sendCommand("quit") }
        }
        cleanup()
    }

    private fun cleanup() {
        isRunning.set(false)
        persistenceJob.getAndSet(null)?.cancel()
        eventJob.getAndSet(null)?.cancel()
        processJob.getAndSet(null)?.cancel()

        // Wait for process to exit
        runCatching {
            process.waitFor(2, TimeUnit.SECONDS)
        }

        // Force kill if still alive
        if (process.isAlive) {
            process.destroyForcibly()
        }

        // Clean up socket file
        runCatching { File(socketPath).delete() }

        // Close IPC
        ipcTransport.close()

        if (_status.value != SessionStatus.COMPLETED && _status.value != SessionStatus.FAILED) {
            _status.value = SessionStatus.TERMINATED
        }
    }
}

/**
 * Session lifecycle status.
 */
enum class SessionStatus {
    CONNECTING,
    CONNECTED,
    PLAYING,
    PAUSED,
    TERMINATED,
    COMPLETED,
    FAILED
}