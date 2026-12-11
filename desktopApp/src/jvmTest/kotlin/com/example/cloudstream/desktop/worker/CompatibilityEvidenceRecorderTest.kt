// Copyright (C) 2026 CloudStream Desktop
// SPDX-License-Identifier: Apache-2.0

package com.example.cloudstream.desktop.worker

import com.example.cloudstream.plugins.diagnostics.CompatibilityFixtureLoader
import com.example.cloudstream.plugins.diagnostics.CompatibilityState
import java.io.File
import java.time.Instant
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue

class CompatibilityEvidenceRecorderTest {

    private fun freshDir(): File =
        File("/tmp/opencode/recorder-test").apply { mkdirs(); listFiles()?.forEach { it.delete() } }

    @Test
    fun `fixture round-trips through the fixture loader with computed overall`() {
        val dir = freshDir()
        val file = CompatibilityEvidenceRecorder.record(
            dir = dir,
            providerId = "test.dailymotion",
            providerName = "Dailymotion",
            providerVersion = "4",
            artifactSha256 = "9036abcdefabcdefabcdefabcdefabcdefabcdefabcdefabcdefabcdefabcd",
            artifactSizeBytes = 26036L,
            capabilities = listOf(
                CompatibilityEvidenceRecorder.pass("load", "registered providers=[Dailymotion]"),
                CompatibilityEvidenceRecorder.pass("search", "search returned 20 results"),
                CompatibilityEvidenceRecorder.inconclusive("links", "0 links returned for test query"),
            ),
            reproduced = false,
            procedure = "unit fixture",
            timestamp = Instant.parse("2026-12-11T00:00:00Z"),
        )

        val loaded = CompatibilityFixtureLoader.load(file.readText())
        assertEquals("test.dailymotion", loaded.providerId)
        assertEquals(CompatibilityState.PARTIAL, loaded.overallResult)
        assertEquals("2026-12-11T00:00:00Z", loaded.testTimestamp.toString())
        assertEquals(true, loaded.testEnvironment.proxyActive)
    }

    @Test
    fun `android-blocking stages classify as BLOCKED_ANDROID`() {
        val dir = freshDir()
        val file = CompatibilityEvidenceRecorder.record(
            dir = dir,
            providerId = "test.androidonly",
            providerName = "AndroidOnly",
            providerVersion = "1",
            artifactSha256 = "aa11",
            artifactSizeBytes = 10L,
            capabilities = listOf(
                CompatibilityEvidenceRecorder.blockedAndroid(
                    "preflight",
                    "android_api_refs=[Landroid/app/Activity;]",
                ),
            ),
            reproduced = true,
            procedure = "unit fixture",
        )
        assertEquals(CompatibilityState.BLOCKED_ANDROID, CompatibilityFixtureLoader.load(file.readText()).overallResult)
    }

    @Test
    fun `fixture name is provider plus sha prefix and contains no url`() {
        val dir = freshDir()
        val file = CompatibilityEvidenceRecorder.fixtureFile(dir, "BollyFlix v33!", "507b486babcdef")
        assertEquals("bollyflix-v33-507b486b.json", file.name)
    }

    @Test
    fun `secrets in reasons are redacted before writing`() {
        val dir = freshDir()
        val file = CompatibilityEvidenceRecorder.record(
            dir = dir,
            providerId = "test.leaky",
            providerName = "Leaky",
            providerVersion = "1",
            artifactSha256 = "bb22",
            artifactSizeBytes = 10L,
            capabilities = listOf(
                CompatibilityEvidenceRecorder.fail(
                    "search",
                    "request failed: https://example.com/video.m3u8?token=SECRET&sig=abc123",
                ),
            ),
            reproduced = false,
            procedure = "unit fixture",
            notes = "api_key=sk-live-999; Cookie: SESSION=ABC",
        )
        val content = file.readText()
        assertTrue("SECRET" !in content, "token leaked into fixture")
        assertTrue("abc123" !in content, "signature leaked into fixture")
        assertTrue("sk-live-999" !in content, "api key leaked into fixture")
        assertTrue("SESSION" !in content, "cookie leaked into fixture")
    }

    @Test
    fun `empty capability list is rejected`() {
        val dir = freshDir()
        val e = runCatching {
            CompatibilityEvidenceRecorder.record(
                dir = dir,
                providerId = "test.none",
                providerName = "None",
                providerVersion = null,
                artifactSha256 = "cc33",
                artifactSizeBytes = 10L,
                capabilities = emptyList(),
                reproduced = false,
                procedure = "unit fixture",
            )
        }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException, "expected rejection, got $e")
    }
}
