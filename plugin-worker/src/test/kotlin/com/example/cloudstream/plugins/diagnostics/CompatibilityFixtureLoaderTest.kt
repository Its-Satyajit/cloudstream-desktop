// Copyright (C) 2026 CloudStream Desktop
// SPDX-License-Identifier: Apache-2.0

package com.example.cloudstream.plugins.diagnostics

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CompatibilityFixtureLoaderTest {

    private val env = """
        "environment": {
          "platform": "linux",
          "platformVersion": "6.11",
          "runtime": "JVM 21",
          "architecture": "x86_64",
          "networkMode": "proxy_only",
          "proxyActive": true
        }
    """.trimIndent()

    private fun fixtureJson(
        capabilities: String,
        providerId: String = "dailymotion",
        providerName: String = "Dailymotion",
        providerVersion: String? = "1.0",
        overall: String? = null,
        procedure: String = "CS3_WORKER_HARNESS v1: load -> register -> search -> details -> loadLinks",
        testedAt: String = "2026-12-11T10:00:00Z"
    ): String = buildString {
        append("{")
        append("\"providerId\":\"").append(providerId).append("\",")
        append("\"providerName\":\"").append(providerName).append("\",")
        if (providerVersion != null) append("\"providerVersion\":\"").append(providerVersion).append("\",")
        append("\"procedure\":\"").append(procedure).append("\",")
        append("\"testedAt\":\"").append(testedAt).append("\",")
        append(env).append(",")
        append("\"capabilities\":[").append(capabilities).append("]")
        if (overall != null) append(",\"overall\":\"").append(overall).append("\"")
        append("}")
    }

    private fun capability(cap: String, outcome: String, reason: String? = null): String =
        buildString {
            append("{\"capability\":\"").append(cap).append("\",\"outcome\":\"").append(outcome).append("\"")
            if (reason != null) append(",\"reason\":\"").append(reason).append("\"")
            append("}")
        }

    // ---- happy path -------------------------------------------------------

    @Test
    fun `loads fully passing fixture and computes PASS`() {
        val json = fixtureJson(
            capabilities = listOf(
                capability("load", "PASS"),
                capability("register", "PASS"),
                capability("search", "PASS"),
                capability("details", "PASS"),
                capability("loadLinks", "PASS")
            ).joinToString(",")
        )

        val result = CompatibilityFixtureLoader.load(json)

        assertEquals("dailymotion", result.providerId)
        assertEquals("Dailymotion", result.providerName)
        assertEquals("1.0", result.providerVersion)
        assertEquals(CompatibilityState.PASS, result.overallResult)
        assertEquals(5, result.capabilities.size)
        assertTrue(result.capabilities.all { it.outcome == CompatibilityState.PASS })
        assertEquals(Instant.parse("2026-12-11T10:00:00Z"), result.testTimestamp)
        assertEquals(NetworkMode.PROXY_ONLY, result.testEnvironment.networkMode)
        assertTrue(result.testEnvironment.proxyActive)
        assertNotNull(result.testEnvironment.architecture)
        assertFalse(result.reproduced)
    }

    @Test
    fun `computes PARTIAL when capabilities are mixed`() {
        val json = fixtureJson(
            capabilities = listOf(
                capability("load", "PASS"),
                capability("search", "PASS"),
                capability("details", "PASS"),
                capability("loadLinks", "PARTIAL", "episodes present, 0 playable links")
            ).joinToString(",")
        )

        val result = CompatibilityFixtureLoader.load(json)
        assertEquals(CompatibilityState.PARTIAL, result.overallResult)
    }

    @Test
    fun `computes FAIL when any capability fails`() {
        val json = fixtureJson(
            capabilities = listOf(
                capability("load", "PASS"),
                capability("search", "PASS"),
                capability("details", "FAIL", "downloader is null")
            ).joinToString(",")
        )

        val result = CompatibilityFixtureLoader.load(json)
        assertEquals(CompatibilityState.FAIL, result.overallResult)
    }

    @Test
    fun `computes BLOCKED_ANDROID from android_api_refs evidence`() {
        val json = fixtureJson(
            capabilities = capability(
                "load", "BLOCKED_ANDROID",
                "worker preflight redacted android_api_refs: android.webkit.WebView"
            )
        )

        val result = CompatibilityFixtureLoader.load(json)
        assertEquals(CompatibilityState.BLOCKED_ANDROID, result.overallResult)
        assertTrue(result.blockedCapabilities.isNotEmpty())
    }

    @Test
    fun `computes BLOCKED_ENV when network is blocked`() {
        val json = fixtureJson(
            capabilities = capability("search", "BLOCKED_ENV", "proxy CONNECT returned 403")
        )

        val result = CompatibilityFixtureLoader.load(json)
        assertEquals(CompatibilityState.BLOCKED_ENV, result.overallResult)
    }

    @Test
    fun `computes INCONCLUSIVE when evidence is ambiguous`() {
        val json = fixtureJson(
            capabilities = capability("search", "INCONCLUSIVE", "0 results returned, provider instance health unknown")
        )

        val result = CompatibilityFixtureLoader.load(json)
        assertEquals(CompatibilityState.INCONCLUSIVE, result.overallResult)
    }

    // ---- precedence -------------------------------------------------------

    @Test
    fun `FAIL precedence dominates BLOCKED and PARTIAL`() {
        val json = fixtureJson(
            capabilities = listOf(
                capability("load", "PASS"),
                capability("search", "PARTIAL"),
                capability("details", "BLOCKED_ENV", "provider unreachable"),
                capability("loadLinks", "FAIL", "extractor threw NullPointerException")
            ).joinToString(",")
        )
        assertEquals(CompatibilityState.FAIL, CompatibilityFixtureLoader.load(json).overallResult)
    }

    @Test
    fun `BLOCKED_ANDROID precedence dominates BLOCKED_ENV and PARTIAL`() {
        val json = fixtureJson(
            capabilities = listOf(
                capability("load", "PASS"),
                capability("search", "PARTIAL"),
                capability("details", "BLOCKED_ENV"),
                capability("register", "BLOCKED_ANDROID", "android.app.Application required")
            ).joinToString(",")
        )
        assertEquals(CompatibilityState.BLOCKED_ANDROID, CompatibilityFixtureLoader.load(json).overallResult)
    }

    @Test
    fun `BLOCKED_ENV precedence dominates PARTIAL and INCONCLUSIVE`() {
        val json = fixtureJson(
            capabilities = listOf(
                capability("load", "PASS"),
                capability("search", "PARTIAL"),
                capability("details", "INCONCLUSIVE"),
                capability("loadLinks", "BLOCKED_ENV", "proxy policy denial")
            ).joinToString(",")
        )
        assertEquals(CompatibilityState.BLOCKED_ENV, CompatibilityFixtureLoader.load(json).overallResult)
    }

    @Test
    fun `empty state list yields NOT_TESTED`() {
        assertEquals(CompatibilityState.NOT_TESTED, aggregateCompatibilityStates(emptyList()))
    }

    // ---- declared overall cross-check ------------------------------------

    @Test
    fun `declared overall matching evidence is accepted`() {
        val json = fixtureJson(
            capabilities = listOf(capability("load", "PASS"), capability("search", "FAIL")).joinToString(","),
            overall = "FAIL"
        )
        assertEquals(CompatibilityState.FAIL, CompatibilityFixtureLoader.load(json).overallResult)
    }

    @Test
    fun `declared overall contradicting evidence is rejected`() {
        val json = fixtureJson(
            capabilities = listOf(capability("load", "PASS"), capability("search", "FAIL")).joinToString(","),
            overall = "PASS"
        )
        val e = assertFailsWith<IllegalArgumentException> { CompatibilityFixtureLoader.load(json) }
        assertTrue(e.message!!.contains("computes"), "message should name the computed state: ${e.message}")
    }

    @Test
    fun `declared overall of PARTIAL is rejected when evidence says PASS`() {
        val json = fixtureJson(
            capabilities = listOf(capability("load", "PASS"), capability("search", "PASS")).joinToString(","),
            overall = "PARTIAL"
        )
        assertFailsWith<IllegalArgumentException> { CompatibilityFixtureLoader.load(json) }
    }

    // ---- malformed input -------------------------------------------------

    @Test
    fun `unknown capability outcome is rejected`() {
        val json = fixtureJson(capability("load", "MAYBE"))
        val e = assertFailsWith<IllegalArgumentException> { CompatibilityFixtureLoader.load(json) }
        assertTrue(e.message!!.contains("MAYBE"))
    }

    @Test
    fun `unknown overall value is rejected`() {
        val json = fixtureJson(capability("load", "PASS"), overall = "SORTA_WORKS")
        assertFailsWith<IllegalArgumentException> { CompatibilityFixtureLoader.load(json) }
    }

    @Test
    fun `unknown evidence type is rejected`() {
        val json = fixtureJson(
            "{\"capability\":\"load\",\"outcome\":\"FAIL\",\"evidence\":[{\"type\":\"screenshot\",\"path\":\"x.png\"}]}"
        )
        val e = assertFailsWith<IllegalArgumentException> { CompatibilityFixtureLoader.load(json) }
        assertTrue(e.message!!.contains("screenshot"))
    }

    @Test
    fun `unknown network mode is rejected`() {
        val json = fixtureJson(capability("load", "PASS"))
            .replace("\"proxy_only\"", "\"carrier_pigeon\"")
        assertFailsWith<IllegalArgumentException> { CompatibilityFixtureLoader.load(json) }
    }

    @Test
    fun `empty capability list is rejected`() {
        val json = fixtureJson(capabilities = "")
        assertFailsWith<IllegalArgumentException> { CompatibilityFixtureLoader.load(json) }
    }

    @Test
    fun `blank providerId is rejected`() {
        val json = fixtureJson(capability("load", "PASS"), providerId = "")
        assertFailsWith<IllegalArgumentException> { CompatibilityFixtureLoader.load(json) }
    }

    @Test
    fun `blank providerName is rejected`() {
        val json = fixtureJson(capability("load", "PASS"), providerName = "")
        assertFailsWith<IllegalArgumentException> { CompatibilityFixtureLoader.load(json) }
    }

    @Test
    fun `blank procedure is rejected`() {
        val json = fixtureJson(capability("load", "PASS"), procedure = "")
        assertFailsWith<IllegalArgumentException> { CompatibilityFixtureLoader.load(json) }
    }

    @Test
    fun `blank capability name is rejected`() {
        val json = fixtureJson(capability("", "PASS"))
        assertFailsWith<IllegalArgumentException> { CompatibilityFixtureLoader.load(json) }
    }

    @Test
    fun `duplicate capabilities are rejected`() {
        val json = fixtureJson(
            listOf(capability("search", "PASS"), capability("search", "FAIL")).joinToString(",")
        )
        val e = assertFailsWith<IllegalArgumentException> { CompatibilityFixtureLoader.load(json) }
        assertTrue(e.message!!.contains("search"))
    }

    @Test
    fun `non-ISO testedAt is rejected`() {
        val json = fixtureJson(capability("load", "PASS"), testedAt = "yesterday")
        assertFailsWith<IllegalArgumentException> { CompatibilityFixtureLoader.load(json) }
    }

    @Test
    fun `unknown JSON field is rejected`() {
        val json = fixtureJson(capability("load", "PASS")).removeSuffix("}") + ",\"bogusField\":true}"
        assertFailsWith<IllegalArgumentException> { CompatibilityFixtureLoader.load(json) }
    }

    @Test
    fun `malformed JSON is rejected with fixture context`() {
        val e = assertFailsWith<IllegalArgumentException> { CompatibilityFixtureLoader.load("{not json") }
        assertTrue(e.message!!.startsWith("Invalid compatibility fixture"))
    }

    @Test
    fun `missing environment falls back to unknown`() {
        val json = fixtureJson(capability("load", "PASS")).replace(Regex("\"environment\":\\s*\\{[^}]*\\},"), "")
        val result = CompatibilityFixtureLoader.load(json)
        assertEquals(NetworkMode.UNKNOWN, result.testEnvironment.networkMode)
        assertEquals("unknown", result.testEnvironment.platform)
    }

    @Test
    fun `missing testedAt defaults to epoch`() {
        val json = fixtureJson(capability("load", "PASS")).replace(Regex("\"testedAt\":\"[^\"]*\","), "")
        assertEquals(Instant.EPOCH, CompatibilityFixtureLoader.load(json).testTimestamp)
    }

    // ---- redaction at ingestion ------------------------------------------

    @Test
    fun `redacts Authorization header in capability reason`() {
        val json = fixtureJson(
            capability("search", "FAIL", "request failed: Authorization: Bearer super.secret.token.value")
        )
        val reason = CompatibilityFixtureLoader.load(json).capabilities.single().reason!!
        assertFalse(reason.contains("super.secret.token.value"), "secret survived: $reason")
        assertTrue(reason.contains("[REDACTED]"))
    }

    @Test
    fun `redacts cookie header in capability reason`() {
        val json = fixtureJson(
            capability("details", "FAIL", "Cookie: session=abc123def456ghi789; other=xyz000aaa111bbb222")
        )
        val reason = CompatibilityFixtureLoader.load(json).capabilities.single().reason!!
        assertFalse(reason.contains("abc123def456ghi789"), "cookie survived: $reason")
    }

    @Test
    fun `redacts signed URL query parameters in capability reason`() {
        val json = fixtureJson(
            capability("playback", "FAIL", "GET https://cdn.example.com/v/123?Signature=SECRET123abc&Expires=9999999999")
        )
        val reason = CompatibilityFixtureLoader.load(json).capabilities.single().reason!!
        assertFalse(reason.contains("SECRET123abc"), "signed URL parameter survived: $reason")
    }

    @Test
    fun `redacts credentials embedded in evidence description`() {
        val json = fixtureJson(
            "{\"capability\":\"load\",\"outcome\":\"FAIL\",\"evidence\":[{\"type\":\"log\",\"path\":\"logs/load.log\",\"description\":\"x-api-key: AKIAIOSFODNN7EXAMPLE\"}]}"
        )
        val desc = CompatibilityFixtureLoader.load(json).capabilities.single().evidence.single().description!!
        assertFalse(desc.contains("AKIAIOSFODNN7EXAMPLE"), "AWS key survived: $desc")
    }

    // ---- round-trip ------------------------------------------------------

    @Test
    fun `dump then load round-trips to the same result`() {
        val original = CompatibilityFixtureLoader.load(
            fixtureJson(
                capabilities = listOf(
                    capability("load", "PASS"),
                    capability("search", "PASS"),
                    capability("loadLinks", "PARTIAL", "links present but expired")
                ).joinToString(","),
                overall = "PARTIAL"
            )
        )

        val text = CompatibilityFixtureLoader.dump(original)
        val reloaded = CompatibilityFixtureLoader.load(text)

        assertEquals(original.providerId, reloaded.providerId)
        assertEquals(original.providerName, reloaded.providerName)
        assertEquals(original.providerVersion, reloaded.providerVersion)
        assertEquals(original.overallResult, reloaded.overallResult)
        assertEquals(original.capabilities.map { it.capability to it.outcome },
            reloaded.capabilities.map { it.capability to it.outcome })
        assertEquals(original.testTimestamp, reloaded.testTimestamp)
        assertEquals(original.testEnvironment, reloaded.testEnvironment)
        assertEquals(original.procedure, reloaded.procedure)
    }

    @Test
    fun `round-tripped fixture keeps the same overall classification`() {
        val states = listOf(
            CompatibilityState.PASS,
            CompatibilityState.PARTIAL,
            CompatibilityState.FAIL,
            CompatibilityState.BLOCKED_ENV,
            CompatibilityState.BLOCKED_ANDROID,
            CompatibilityState.INCONCLUSIVE
        )
        for (state in states) {
            val json = fixtureJson(capability("load", state.name))
            val first = CompatibilityFixtureLoader.load(json)
            val second = CompatibilityFixtureLoader.load(CompatibilityFixtureLoader.dump(first))
            assertEquals(state, first.overallResult, "fixture for $state")
            assertEquals(state, second.overallResult, "round-trip for $state")
        }
    }

    // ---- evidence references --------------------------------------------

    @Test
    fun `loads evidence references`() {
        val json = fixtureJson(
            "{\"capability\":\"load\",\"outcome\":\"FAIL\",\"reason\":\"preflight blocked\"," +
                "\"evidence\":[{\"type\":\"log\",\"path\":\".scratch/plugin-compat-test/batch-02.log\",\"description\":\"preflight summary\"}," +
                "{\"type\":\"fixture\",\"path\":\"fixtures/moviesmod-v33.cs3\",\"description\":\"sha256 pinned artifact\"}]}"
        )
        val caps = CompatibilityFixtureLoader.load(json).capabilities.single()
        assertEquals(2, caps.evidence.size)
        assertEquals(EvidenceType.LOG, caps.evidence[0].type)
        assertEquals(EvidenceType.FIXTURE, caps.evidence[1].type)
        assertEquals("fixtures/moviesmod-v33.cs3", caps.evidence[1].path)
    }

    @Test
    fun `blank evidence path is rejected`() {
        val json = fixtureJson(
            "{\"capability\":\"load\",\"outcome\":\"FAIL\",\"evidence\":[{\"type\":\"log\",\"path\":\"\"}]}"
        )
        assertFailsWith<IllegalArgumentException> { CompatibilityFixtureLoader.load(json) }
    }
}
