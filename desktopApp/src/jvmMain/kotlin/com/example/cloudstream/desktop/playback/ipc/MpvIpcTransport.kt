package com.example.cloudstream.desktop.playback.ipc

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Low-level mpv JSON IPC transport over Unix domain socket.
 * Handles connection, message framing, request/response correlation, and event dispatch.
 */
class MpvIpcTransport(
    private val socketPath: String,
    private val connectionTimeoutMs: Long = 2000,
    private val commandTimeoutMs: Long = 5000,
) : AutoCloseable {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val connected = AtomicBoolean(false)
    private val requestIdCounter = AtomicInteger(1)
    private val pendingRequests = ConcurrentHashMap<Int, CompletableDeferred<MpvMessage.Response>>()
    private val parser = MpvMessageParser()
    private val readBuffer = ByteBuffer.allocate(8192)
    private var socketChannel: SocketChannel? = null

    // Event channel for property changes and lifecycle events
    private val eventChannel = Channel<MpvEvent>(Channel.UNLIMITED)

    /**
     * Connect to mpv IPC socket.
     * Returns success or failure with error details.
     */
    suspend fun connect(): Result<Unit> {
        val connectDeferred = CompletableDeferred<Result<Unit>>()
        scope.launch {
            try {
                val address = UnixDomainSocketAddress.of(socketPath)
                val channel = SocketChannel.open()
                channel.configureBlocking(false)
                val connectedImmediately = channel.connect(address)

                if (!connectedImmediately) {
                    // Wait for connection to complete
                    var elapsed = 0L
                    val startTime = System.currentTimeMillis()
                    while (!channel.finishConnect() && elapsed < connectionTimeoutMs) {
                        kotlinx.coroutines.delay(50)
                        elapsed = System.currentTimeMillis() - startTime
                    }

                    if (!channel.finishConnect()) {
                        channel.close()
                        connectDeferred.complete(Result.failure(java.net.SocketTimeoutException("Connection timeout")))
                        return@launch
                    }
                }

                socketChannel = channel
                connected.set(true)
                connectDeferred.complete(Result.success(Unit))

                // Start read loop
                scope.launch { readLoop() }
            } catch (e: Exception) {
                connectDeferred.complete(Result.failure(e))
            }
        }
        return connectDeferred.await()
    }

    private suspend fun readLoop() {
        val channel = socketChannel ?: return

        while (connected.get() && channel.isOpen) {
            try {
                readBuffer.clear()
                val bytesRead = channel.read(readBuffer)
                if (bytesRead == -1) {
                    // EOF - socket closed by mpv
                    break
                }
                if (bytesRead > 0) {
                    readBuffer.flip()
                    val bytes = ByteArray(bytesRead)
                    readBuffer.get(bytes)
                    val text = String(bytes, StandardCharsets.UTF_8)
                    val messages = parser.feed(text)
                    for (msg in messages) {
                        handleMessage(msg)
                    }
                }
            } catch (e: Exception) {
                // Read error - socket likely closed
                break
            }
        }

        // Socket closed - flush remaining messages
        val remaining = parser.flush()
        for (msg in remaining) {
            handleMessage(msg)
        }

        // Complete all pending requests with error
        pendingRequests.values.forEach { (it as? CompletableDeferred<MpvMessage.Response>)?.completeExceptionally(java.io.IOException("socket closed")) }
        pendingRequests.clear()
        connected.set(false)
        eventChannel.close()
    }

    private fun handleMessage(msg: MpvMessage) {
        when (msg) {
            is MpvMessage.Response -> {
                val deferred = pendingRequests.remove(msg.requestId) as? CompletableDeferred<MpvMessage.Response>
                deferred?.complete(msg)
            }
            is MpvMessage.Event -> {
                val event = when (msg.event) {
                    "property-change" -> MpvEvent.PropertyChange(msg.name ?: "unknown", msg.data)
                    "start-file", "end-file", "shutdown" -> MpvEvent.Lifecycle(msg.event)
                    else -> MpvEvent.Other(msg.event, msg.data)
                }
                scope.launch { eventChannel.send(event) }
            }
        }
    }

    /**
     * Send a command to mpv and wait for response.
     * Uses request_id for correlation.
     */
    suspend fun sendCommand(vararg command: Any): Result<MpvMessage.Response> {
        if (!connected.get()) {
            return Result.failure(IllegalStateException("Not connected"))
        }
        val requestId = requestIdCounter.getAndIncrement()
        val json = buildCommandJson(requestId, command.toList())
        val deferred = CompletableDeferred<MpvMessage.Response>()
        pendingRequests[requestId] = deferred
        return try {
            writeJson(json)
            Result.success(deferred.await())
        } catch (e: Exception) {
            pendingRequests.remove(requestId)
            Result.failure(e)
        }
    }

    private suspend fun writeJson(json: String) {
        val channel = socketChannel ?: throw IllegalStateException("Socket not connected")
        val bytes = json.toByteArray(StandardCharsets.UTF_8)
        val buffer = ByteBuffer.wrap(bytes)
        while (buffer.hasRemaining() && connected.get()) {
            channel.write(buffer)
        }
    }

    private fun buildCommandJson(requestId: Int, command: List<Any>): String {
        val json = JsonObject(mapOf(
            "command" to JsonArray(command.map { JsonPrimitive(it.toString()) }),
            "request_id" to JsonPrimitive(requestId),
        ))
        return json.toString() + "\n"
    }

    /**
     * Get event channel for property changes and lifecycle events.
     */
    val events: kotlinx.coroutines.channels.ReceiveChannel<MpvEvent>
        get() = eventChannel

    override fun close() {
        connected.set(false)
        val channel = socketChannel
        socketChannel = null
        try {
            channel?.close()
        } catch (_: Exception) {
            // Ignore
        }
        scope.coroutineContext[Job]?.cancel()
    }

    val isConnected: Boolean
        get() = connected.get()
}

/**
 * High-level mpv events for session management.
 */
sealed interface MpvEvent {
    data class PropertyChange(val name: String, val data: JsonElement?) : MpvEvent
    data class Lifecycle(val event: String) : MpvEvent  // "start-file", "end-file", "shutdown"
    data class Other(val event: String, val data: JsonElement?) : MpvEvent
}