package com.example.cloudstream.desktop.playback.ipc

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.Closeable
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.collections.buildMap
import kotlin.math.min

/**
 * Fake mpv IPC server for deterministic testing.
 * Implements the mpv JSON IPC protocol over Unix domain socket.
 * Supports simulating playback, property changes, events, and various failure modes.
 */
class FakeMpvIpcServer(
    private val socketPath: String,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : Closeable {

    private val serverChannel = ServerSocketChannel.open()
    private val clientChannel = AtomicReference<SocketChannel?>(null)
    private val readBuffer = ByteBuffer.allocate(8192)
    private val commandHandlers = ConcurrentHashMap<String, (List<Any>) -> JsonElement>()
    private val pendingResponses = ConcurrentHashMap<Int, CancellableContinuation<JsonElement>>()
    private val propertyObservers = ConcurrentHashMap<String, MutableList<(JsonElement) -> Unit>>()
    private val eventListeners = mutableListOf<(MpvEvent) -> Unit>()
    private val acceptJob = AtomicReference<Job?>(null)
    private val readJob = AtomicReference<Job?>(null)
    private val isRunning = AtomicReference<Boolean>(false)
    private val nextRequestId = AtomicInteger(1)

    // Simulated state
    private val _timePos = AtomicReference<Double>(0.0)
    private val _duration = AtomicReference<Double>(0.0)
    private val _paused = AtomicReference<Boolean>(false)
    private val _eofReason = AtomicReference<String?>(null)
    private val _path = AtomicReference<String?>(null)

    // Event channel for test verification
    val receivedCommands: Channel<ReceivedCommand> = Channel(Channel.UNLIMITED)

    data class ReceivedCommand(
        val requestId: Int,
        val command: List<String>,
        val timestamp: Long = System.currentTimeMillis()
    )

    init {
        serverChannel.configureBlocking(false)
        val address = UnixDomainSocketAddress.of(socketPath)
        serverChannel.bind(address)
    }

    /**
     * Start accepting connections and processing commands.
     */
    fun start() {
        isRunning.set(true)
        acceptJob.set(scope.launch { acceptLoop() })
    }

    private suspend fun acceptLoop() {
        while (isRunning.get()) {
            val client = serverChannel.accept()
            if (client != null) {
                client.configureBlocking(false)
                clientChannel.set(client)
                readJob.set(scope.launch { readLoop(client) })
                // Send initial "start-file" event
                sendEvent(MpvEvent.Lifecycle("start-file"))
                break // Only handle one client at a time for simplicity
            }
            kotlinx.coroutines.delay(10)
        }
    }

    private suspend fun readLoop(channel: SocketChannel) {
        while (isRunning.get() && channel.isOpen) {
            try {
                val bytesRead = channel.read(readBuffer)
                if (bytesRead == -1) {
                    // Client disconnected
                    handleDisconnect()
                    break
                }
                if (bytesRead > 0) {
                    readBuffer.flip()
                    val bytes = ByteArray(bytesRead)
                    readBuffer.get(bytes)
                    readBuffer.clear()
                    val text = String(bytes, StandardCharsets.UTF_8)
                    parseAndHandleCommands(text, channel)
                }
            } catch (e: Exception) {
                handleDisconnect()
                break
            }
        }
    }

    private fun parseAndHandleCommands(text: String, channel: SocketChannel) {
        var buffer = text
        var newlineIndex = buffer.indexOf('\n')
        while (newlineIndex != -1) {
            val line = buffer.substring(0, newlineIndex).trim()
            buffer = buffer.substring(newlineIndex + 1)
            if (line.isNotEmpty()) {
                handleCommandLine(line, channel)
            }
            newlineIndex = buffer.indexOf('\n')
        }
    }

    private fun handleCommandLine(line: String, channel: SocketChannel) {
        try {
            val json = Json { ignoreUnknownKeys = true }.decodeFromString<JsonElement>(line)
            if (json is JsonObject) {
                val requestId = (json["request_id"] as? JsonPrimitive)?.content?.toIntOrNull() ?: -1
                val commandArray = json["command"] as? kotlinx.serialization.json.JsonArray
                val command = mutableListOf<String>()
                commandArray?.forEach { element ->
                    val str = (element as? JsonPrimitive)?.content ?: element.toString()
                    command.add(str)
                }

                if (command.isNotEmpty()) {
                    val cmdName = command[0].toString()
                    val args = command.drop(1)

                    receivedCommands.trySend(ReceivedCommand(requestId, command))

                    handleCommand(requestId, cmdName, args, channel)
                }
            }
        } catch (e: Exception) {
            // Malformed JSON - ignore per mpv protocol
        }
    }

    private fun handleCommand(requestId: Int, cmdName: String, args: List<Any>, channel: SocketChannel) {
        when (cmdName) {
            "observe_property" -> {
                if (args.size >= 2) {
                    val propId = args[0].toString()
                    val propName = args[1].toString()
                    registerObserver(propId, propName)
                    sendResponse(requestId, JsonObject(buildMap { put("error", JsonPrimitive("success")) }))
                }
            }
            "get_property" -> {
                if (args.isNotEmpty()) {
                    val propName = args[0].toString()
                    val value = getPropertyValue(propName)
                    sendResponse(requestId, JsonObject(buildMap {
                        put("error", JsonPrimitive("success"))
                        put("data", value)
                    }))
                }
            }
            "set_property" -> {
                if (args.size >= 2) {
                    val propName = args[0].toString()
                    val value = args[1]
                    setPropertyValue(propName, value)
                    sendResponse(requestId, JsonObject(buildMap { put("error", JsonPrimitive("success")) }))
                }
            }
            "quit" -> {
                sendResponse(requestId, JsonObject(buildMap { put("error", JsonPrimitive("success")) }))
                sendEvent(MpvEvent.Lifecycle("shutdown"))
                shutdown()
            }
            else -> {
                val handler = commandHandlers[cmdName]
                if (handler != null) {
                    val result = handler(args)
                    sendResponse(requestId, JsonObject(buildMap {
                        put("error", JsonPrimitive("success"))
                        put("data", result)
                    }))
                } else {
                    sendResponse(requestId, JsonObject(buildMap {
                        put("error", JsonPrimitive("command not found"))
                    }))
                }
            }
        }
    }

    private fun registerObserver(propId: String, propName: String) {
        // Store observer for property updates
        // In real mpv, this would send property-change events when value changes
    }

    private fun getPropertyValue(propName: String): JsonElement {
        return when (propName) {
            "time-pos" -> JsonPrimitive(_timePos.get())
            "duration" -> JsonPrimitive(_duration.get())
            "pause" -> JsonPrimitive(_paused.get())
            "eof-reason" -> _eofReason.get()?.let { JsonPrimitive(it) } ?: JsonPrimitive("quit")
            "path" -> _path.get()?.let { JsonPrimitive(it) } ?: JsonPrimitive("")
            "track-list" -> JsonPrimitive("[]")
            "video-format" -> JsonPrimitive("yuv420p")
            "audio-codec-name" -> JsonPrimitive("aac")
            else -> JsonPrimitive("null")
        }
    }

    private fun setPropertyValue(propName: String, value: Any) {
        when (propName) {
            "time-pos" -> {
                val newPos = (value as? Number)?.toDouble() ?: 0.0
                _timePos.set(newPos)
                notifyObservers("time-pos", JsonPrimitive(newPos))
            }
            "pause" -> {
                val newPaused = (value as? Boolean) ?: false
                _paused.set(newPaused)
                notifyObservers("pause", JsonPrimitive(newPaused))
            }
        }
    }

    private fun notifyObservers(propName: String, value: JsonElement) {
        // Send property-change event to connected client
        val eventJson = JsonObject(buildMap {
            put("event", JsonPrimitive("property-change"))
            put("name", JsonPrimitive(propName))
            put("data", value)
        })
        sendRaw(eventJson.toString() + "\n")
    }

    private fun sendResponse(requestId: Int, response: JsonObject) {
        val json = JsonObject(buildMap {
            response.forEach { put(it.key, it.value) }
            put("request_id", JsonPrimitive(requestId))
        })
        sendRaw(json.toString() + "\n")
    }

    private fun sendEvent(event: MpvEvent) {
        val json = when (event) {
            is MpvEvent.PropertyChange -> JsonObject(
                buildMap {
                    put("event", JsonPrimitive("property-change"))
                    put("name", JsonPrimitive(event.name))
                    event.data?.let { put("data", it) }
                }
            )
            is MpvEvent.Lifecycle -> JsonObject(
                buildMap {
                    put("event", JsonPrimitive(event.event))
                }
            )
            is MpvEvent.Other -> JsonObject(
                buildMap {
                    put("event", JsonPrimitive(event.event))
                    event.data?.let { put("data", it) }
                }
            )
        }
        sendRaw(json.toString() + "\n")
    }

    private fun sendRaw(text: String) {
        val channel = clientChannel.get()
        if (channel != null && channel.isOpen) {
            val bytes = text.toByteArray(StandardCharsets.UTF_8)
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) {
                channel.write(buffer)
            }
        }
    }

    private fun handleDisconnect() {
        clientChannel.getAndSet(null)?.close()
        readJob.getAndSet(null)?.cancel()
    }

    private fun shutdown() {
        isRunning.set(false)
        handleDisconnect()
        acceptJob.getAndSet(null)?.cancel()
    }

    // Test control methods

    /** Set the simulated playback position (seconds). */
    fun setTimePos(seconds: Double) {
        _timePos.set(seconds)
        notifyObservers("time-pos", JsonPrimitive(seconds))
    }

    /** Set the simulated duration (seconds). */
    fun setDuration(seconds: Double) {
        _duration.set(seconds)
        notifyObservers("duration", JsonPrimitive(seconds))
    }

    /** Set paused state. */
    fun setPaused(paused: Boolean) {
        _paused.set(paused)
        notifyObservers("pause", JsonPrimitive(paused))
    }

    /** Set EOF reason and trigger end-file event. */
    fun setEofReason(reason: String) {
        _eofReason.set(reason)
        notifyObservers("eof-reason", JsonPrimitive(reason))
        if (reason != "quit") {
            sendEvent(MpvEvent.Lifecycle("end-file"))
        }
    }

    /** Set current path. */
    fun setPath(path: String) {
        _path.set(path)
    }

    /** Simulate process crash by closing socket abruptly. */
    fun simulateCrash() {
        clientChannel.get()?.close()
        handleDisconnect()
    }

    /** Simulate fragmented message delivery. */
    fun sendFragmentedMessage(message: String, fragmentSize: Int = 10) {
        var offset = 0
        while (offset < message.length) {
            val end = min(offset + fragmentSize, message.length)
            sendRaw(message.substring(offset, end))
            offset = end
        }
    }

    /** Register a custom command handler. */
    fun registerCommandHandler(name: String, handler: (List<Any>) -> JsonElement) {
        commandHandlers[name] = handler
    }

    override fun close() {
        shutdown()
        try { serverChannel.close() } catch (_: Exception) {}
        scope.coroutineContext[Job]?.cancel()
    }

    companion object {
        /** Create a fake server on a random socket path. */
        fun createRandom(): FakeMpvIpcServer {
            val tempFile = java.io.File.createTempFile("cs-mpv-test-", ".sock")
            tempFile.delete() // mpv will create the socket
            return FakeMpvIpcServer(tempFile.absolutePath)
        }
    }
}