package com.example.cloudstream.desktop.storage

import com.example.cloudstream.storage.VersionedJson
import com.example.cloudstream.watchhistory.WatchHistoryStorage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Small persisted key/value settings store.
 * Backed by a JSON object file via [WatchHistoryStorage].
 *
 * Schema v1 envelope: {"schemaVersion":1,"data":{...}}.
 * Legacy v0: raw JSON object map. Migration is idempotent and preserves original via backupLegacyIfNeeded.
 */
class JsonSettingsStore(
    private val storage: WatchHistoryStorage,
    private val json: Json = Json { ignoreUnknownKeys = true }
) {
    private val data: MutableMap<String, String> = linkedMapOf()
    private var persistEnabled: Boolean = true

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
        when (val unwrapped = VersionedJson.unwrapOrInvalid(raw)) {
            is VersionedJson.UnwrapResult.Invalid -> {
                // Fail closed: keep file intact, do not overwrite unknown/corrupt data.
                persistEnabled = false
            }
            is VersionedJson.UnwrapResult.Legacy -> {
                // Preserve original before first migrated write.
                if (!storage.backupLegacyIfNeeded(raw)) {
                    persistEnabled = false
                    return
                }
                // Migration succeeded; load the legacy object into memory.
                loadObject(unwrapped.data as? JsonObject ?: return failClosed())
                persist()
            }
            is VersionedJson.UnwrapResult.Versioned -> {
                loadObject(unwrapped.data as? JsonObject ?: return failClosed())
            }
        }
    }

    private fun loadObject(obj: JsonObject): Boolean {
        data.clear()
        obj.forEach { (k, v) ->
            val primitive = v as? JsonPrimitive ?: return@forEach
            data[k] = if (primitive.isString) primitive.content else primitive.jsonPrimitive.content
        }
        return true
    }

    private fun failClosed() {
        persistEnabled = false
        data.clear()
    }

    private fun persist() {
        if (!persistEnabled) return
        val obj = JsonObject(data.mapValues { (_, v) -> JsonPrimitive(v) })
        val wrapped = VersionedJson.wrap(obj)
        storage.write(wrapped)
    }
}
