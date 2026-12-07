package com.example.cloudstream.desktop.storage

import com.example.cloudstream.watchhistory.WatchHistoryStorage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * Small persisted key/value settings store.
 * Backed by a JSON object file via [WatchHistoryStorage].
 */
class JsonSettingsStore(
    private val storage: WatchHistoryStorage,
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    private val data: MutableMap<String, String> = linkedMapOf()

    init {
        load()
    }

    @Synchronized
    fun getString(key: String): String? = data[key]

    @Synchronized
    fun putString(key: String, value: String) {
        data[key] = value
        persist()
    }

    @Synchronized
    fun getBoolean(key: String, default: Boolean = false): Boolean {
        return data[key]?.toBooleanStrictOrNull() ?: default
    }

    @Synchronized
    fun putBoolean(key: String, value: Boolean) {
        putString(key, value.toString())
    }

    @Synchronized
    fun remove(key: String) {
        data.remove(key)
        persist()
    }

    @Synchronized
    fun clear() {
        data.clear()
        persist()
    }

    @Synchronized
    fun keys(): Set<String> = data.keys.toSet()

    private fun load() {
        val raw = storage.read() ?: return
        val parsed = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return
        data.clear()
        parsed.forEach { (k, v) ->
            val primitive = v as? JsonPrimitive ?: return@forEach
            data[k] = if (primitive.isString) primitive.content else primitive.jsonPrimitive.content
        }
    }

    private fun persist() {
        val obj = JsonObject(data.mapValues { (_, v) -> JsonPrimitive(v) })
        storage.write(json.encodeToString(JsonObject.serializer(), obj))
    }
}
