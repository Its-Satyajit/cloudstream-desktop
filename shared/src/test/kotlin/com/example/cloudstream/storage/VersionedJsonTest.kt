package com.example.cloudstream.storage

import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test

class VersionedJsonTest {

    @Test
    fun `wrap writes version one with data payload`() {
        val payload = JsonObject(linkedMapOf("k" to JsonPrimitive("v")))
        val text = VersionedJson.wrap(payload)

        val obj = kotlinx.serialization.json.Json.parseToJsonElement(text).jsonObject
        assertEquals(VersionedJson.SCHEMA_VERSION, obj[VersionedJson.KEY_VERSION]!!.jsonPrimitive.content.toInt())
        assertEquals("v", obj[VersionedJson.KEY_DATA]!!.jsonObject["k"]!!.jsonPrimitive.content)
    }

    @Test
    fun `round trips a versioned payload`() {
        val payload = kotlinx.serialization.json.Json.parseToJsonElement("""[{"a":1}]""")
        val result = VersionedJson.unwrap(VersionedJson.wrap(payload))

        assertTrue(result is VersionedJson.UnwrapResult.Versioned)
        result as VersionedJson.UnwrapResult.Versioned
        assertEquals(VersionedJson.SCHEMA_VERSION, result.version)
        assertEquals(1, result.data.jsonArray.size)
    }

    @Test
    fun `raw array without envelope is legacy`() {
        val result = VersionedJson.unwrap("""[{"a":1}]""")
        assertTrue(result is VersionedJson.UnwrapResult.Legacy)
    }

    @Test
    fun `raw object without envelope is legacy`() {
        val result = VersionedJson.unwrap("""{"theme":"dark"}""")
        assertTrue(result is VersionedJson.UnwrapResult.Legacy)
    }

    @Test
    fun `envelope without data key yields null payload`() {
        val result = VersionedJson.unwrap("""{"schemaVersion":1}""")
        assertTrue(result is VersionedJson.UnwrapResult.Versioned)
    }

    @Test
    fun `malformed json is invalid`() {
        val result = VersionedJson.unwrap("not-json{")
        assertTrue(result is VersionedJson.UnwrapResult.Invalid)
    }

    @Test
    fun `blank content is invalid`() {
        assertTrue(VersionedJson.unwrap("   ") is VersionedJson.UnwrapResult.Invalid)
    }

    @Test
    fun `future version throws UnsupportedVersionException`() {
        val failure = runCatching { VersionedJson.unwrap("""{"schemaVersion":99,"data":[]}""") }
        val error = failure.exceptionOrNull()
        assertTrue(error is VersionedJson.UnsupportedVersionException)
        assertEquals(99, (error as VersionedJson.UnsupportedVersionException).version)
        assertTrue(error.message.orEmpty().contains("unsupported schemaVersion=99"))
        // Stores funnel the exception into Invalid so they fail closed instead of crashing.
        assertTrue(VersionedJson.unwrapOrInvalid("""{"schemaVersion":99,"data":[]}""") is VersionedJson.UnwrapResult.Invalid)
    }

    @Test
    fun `non-positive version is invalid`() {
        assertTrue(VersionedJson.unwrap("""{"schemaVersion":0,"data":[]}""") is VersionedJson.UnwrapResult.Invalid)
        assertTrue(VersionedJson.unwrap("""{"schemaVersion":-1,"data":[]}""") is VersionedJson.UnwrapResult.Invalid)
    }

    @Test
    fun `non numeric version is invalid`() {
        assertTrue(VersionedJson.unwrap("""{"schemaVersion":"one","data":[]}""") is VersionedJson.UnwrapResult.Invalid)
    }

    @Test
    fun `array containing schemaVersion string is still legacy`() {
        val result = VersionedJson.unwrap("""["schemaVersion",1]""")
        assertTrue(result is VersionedJson.UnwrapResult.Legacy)
    }
}
