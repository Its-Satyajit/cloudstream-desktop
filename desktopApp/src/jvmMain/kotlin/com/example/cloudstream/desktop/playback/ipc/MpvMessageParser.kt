package com.example.cloudstream.desktop.playback.ipc

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Parses mpv JSON IPC protocol messages.
 * Each message is a single-line JSON object terminated by newline.
 * Handles fragmented reads and multiple messages per read.
 */
class MpvMessageParser {

    private var buffer = ""

    /**
     * Feed raw bytes/string from socket read.
     * Returns list of complete parsed messages.
     * Incomplete line remains in buffer for next call.
     */
    fun feed(input: String): List<MpvMessage> {
        buffer += input
        val messages = mutableListOf<MpvMessage>()
        var newlineIndex = buffer.indexOf('\n')
        while (newlineIndex != -1) {
            val line = buffer.substring(0, newlineIndex).trim()
            buffer = buffer.substring(newlineIndex + 1)
            if (line.isNotEmpty()) {
                parseLine(line)?.let { messages.add(it) }
            }
            newlineIndex = buffer.indexOf('\n')
        }
        return messages
    }

    /**
     * Flush any remaining buffered content (call on socket close).
     */
    fun flush(): List<MpvMessage> {
        val messages = mutableListOf<MpvMessage>()
        if (buffer.isNotBlank()) {
            parseLine(buffer.trim())?.let { messages.add(it) }
        }
        buffer = ""
        return messages
    }

    private fun parseLine(line: String): MpvMessage? {
        return try {
            val json = Json { ignoreUnknownKeys = true }.decodeFromString<JsonElement>(line)
            when {
                json is JsonObject && json.containsKey("request_id") -> parseResponse(json)
                json is JsonObject && json.containsKey("event") -> parseEvent(json)
                else -> {
                    // Unrecognized but valid JSON - log and skip
                    null
                }
            }
        } catch (e: Exception) {
            // Malformed JSON - log and skip
            null
        }
    }

    private fun parseResponse(json: JsonObject): MpvMessage.Response {
        val requestId = (json["request_id"] as? JsonPrimitive)?.content?.toIntOrNull() ?: -1
        val errorPrimitive = json["error"] as? JsonPrimitive
        val error = errorPrimitive?.content ?: "unknown"
        val data = json["data"]
        return MpvMessage.Response(requestId, error, data)
    }

    private fun parseEvent(json: JsonObject): MpvMessage.Event {
        val eventPrimitive = json["event"] as? JsonPrimitive
        val eventName = eventPrimitive?.content ?: "unknown"
        val namePrimitive = json["name"] as? JsonPrimitive
        val name = namePrimitive?.content
        val data = json["data"]
        return MpvMessage.Event(eventName, name, data)
    }
}

/**
 * Parsed mpv IPC message types.
 */
sealed interface MpvMessage {
    data class Response(
        val requestId: Int,
        val error: String,
        val data: JsonElement?
    ) : MpvMessage

    data class Event(
        val event: String,
        val name: String?,      // property name for property-change events
        val data: JsonElement?  // property value or event data
    ) : MpvMessage
}