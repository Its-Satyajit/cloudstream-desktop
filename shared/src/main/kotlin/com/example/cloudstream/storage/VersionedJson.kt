package com.example.cloudstream.storage

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Small versioned-envelope helper for JSON persistence.
 *
 * v1 envelope: {"schemaVersion":1,"data":<payload>}
 * Legacy (v0): raw payload (array/object/primitive) with no schemaVersion.
 *
 * Unknown/future versions and malformed JSON are reported as [Invalid] so callers
 * can fail closed without overwriting the original file.
 */
object VersionedJson {
    const val SCHEMA_VERSION: Int = 1
    const val KEY_VERSION: String = "schemaVersion"
    const val KEY_DATA: String = "data"

    /** A stored schemaVersion newer than [SCHEMA_VERSION]; callers must fail closed. */
    class UnsupportedVersionException(val version: Int, message: String) : RuntimeException(message)

    sealed class UnwrapResult {
        data class Versioned(val version: Int, val data: JsonElement) : UnwrapResult()
        data class Legacy(val data: JsonElement) : UnwrapResult()
        data class Invalid(val reason: String) : UnwrapResult()
    }

    fun wrap(data: JsonElement, version: Int = SCHEMA_VERSION): String {
        val obj = JsonObject(linkedMapOf(
            KEY_VERSION to JsonPrimitive(version),
            KEY_DATA to data,
        ))
        return Json.encodeToString(JsonObject.serializer(), obj)
    }

    fun unwrap(raw: String): UnwrapResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return UnwrapResult.Invalid("empty content")
        val element = try {
            Json.parseToJsonElement(trimmed)
        } catch (t: Throwable) {
            return UnwrapResult.Invalid("malformed json: ${t.message ?: "parse error"}")
        }
        if (element is JsonObject && element.containsKey(KEY_VERSION)) {
            val version = element[KEY_VERSION]?.jsonPrimitive?.intOrNull
                ?: return UnwrapResult.Invalid("invalid schemaVersion")
            val data = element[KEY_DATA] ?: JsonNull
            return if (version == SCHEMA_VERSION) {
                UnwrapResult.Versioned(version, data)
            } else if (version > SCHEMA_VERSION) {
                throw UnsupportedVersionException(version, "unsupported schemaVersion=$version (supported <= $SCHEMA_VERSION)")
            } else {
                // Older known versions would be migrated here. v0 is represented as Legacy (no envelope).
                UnwrapResult.Invalid("unsupported schemaVersion=$version")
            }
        }
        // v0 payloads are the array/object shapes these stores actually persisted; any other
        // JSON value (bare string/number/boolean) is not a recognised store payload.
        return if (element is JsonArray || element is JsonObject) {
            UnwrapResult.Legacy(element)
        } else {
            UnwrapResult.Invalid("unsupported top-level json value: expected array or object")
        }
    }

    /** [unwrap] but converts [UnsupportedVersionException] into [UnwrapResult.Invalid] so stores fail closed. */
    fun unwrapOrInvalid(raw: String): UnwrapResult =
        try {
            unwrap(raw)
        } catch (e: UnsupportedVersionException) {
            UnwrapResult.Invalid(e.message ?: "unsupported schemaVersion=${e.version}")
        }
}
