// Copyright (C) 2026 CloudStream Desktop
// SPDX-License-Identifier: Apache-2.0

package com.example.cloudstream.plugins.diagnostics

import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CompatibilityReportRendererTest {

    private val sampleResult = CompatibilityResult(
        providerId = "test.provider.id",
        providerName = "TestProvider",
        providerVersion = "1.2.3",
        testTimestamp = Instant.parse("2026-12-11T10:00:00Z"),
        testEnvironment = TestEnvironment(
            platform = "linux",
            platformVersion = "6.12.0",
            runtime = "JVM 21",
            architecture = "x86_64",
            networkMode = NetworkMode.PROXY_ONLY,
            proxyActive = true,
        ),
        capabilities = listOf(
            CapabilityResult("load", CompatibilityState.PASS, reason = "loaded ok"),
            CapabilityResult("search", CompatibilityState.FAIL, reason = "downloader is null"),
            CapabilityResult("details", CompatibilityState.BLOCKED_ANDROID),
        ),
        overallResult = CompatibilityState.PARTIAL,
        procedure = "test command with https://example.com/video?token=secret123&sig=abc",
        reproduced = true,
        notes = "notes with https://api.example.com?api_key=supersecret",
    )

    @Test
    fun `renderSummary produces one line`() {
        val summary = CompatibilityReportRenderer.renderSummary(sampleResult)
        assertTrue(summary.contains("PARTIAL TestProvider v1.2.3"))
        assertTrue(summary.contains("test.provider.id"))
    }

    @Test
    fun `renderHuman includes all fields and redacts`() {
        val human = CompatibilityReportRenderer.renderHuman(sampleResult)
        println("=== HUMAN OUTPUT ===\n$human\n=== END ===")

        assertTrue(human.contains("PARTIAL TestProvider v1.2.3"))
        assertTrue(human.contains("provider: test.provider.id"))
        assertTrue(human.contains("tested:   2026-12-11T10:00:00Z"))
        assertTrue(human.contains("environment: linux 6.12.0 / JVM 21 / network=PROXY_ONLY (proxy active)"))
        assertTrue(human.contains("procedure: test command with https://example.com/video?token=[REDACTED]&sig=[REDACTED]"))
        assertTrue(human.contains("reproduced: true"))
        assertTrue(human.contains("load: PASS"))
        assertTrue(human.contains("search: FAIL"))
        assertTrue(human.contains("details: BLOCKED_ANDROID"))
        assertTrue(human.contains("downloader is null"))
        assertTrue(human.contains("[REDACTED]"))
        assertTrue(!human.contains("secret123"))
        assertTrue(!human.contains("supersecret"))
    }

    @Test
    fun `renderJson produces valid JSON with redacted fields`() {
        val json = CompatibilityReportRenderer.renderJson(sampleResult)
        println("=== JSON OUTPUT ===\n$json\n=== END ===")

        // Fixture format field names (not CompatibilityResult names)
        assertTrue(json.contains("providerId") && json.contains("test.provider.id"))
        assertTrue(json.contains("overall") && json.contains("PARTIAL"))
        assertTrue(json.contains("[REDACTED]"))
        assertTrue(!json.contains("secret123"))
        assertTrue(!json.contains("supersecret"))
    }

    @Test
    fun `redacted extension redacts all free-text fields`() {
        val redacted = CompatibilityReportRenderer.redacted(sampleResult)

        assertEquals("test command with https://example.com/video?token=[REDACTED]&sig=[REDACTED]", redacted.procedure)
        assertEquals("notes with https://api.example.com?api_key=[REDACTED]", redacted.notes)
        assertEquals("downloader is null", redacted.capabilities[1].reason)
    }
}