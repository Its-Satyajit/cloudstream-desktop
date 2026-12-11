package com.example.cloudstream.plugins.diagnostics

import com.example.cloudstream.desktop.plugins.diagnostics.CapabilityResult
import com.example.cloudstream.desktop.plugins.diagnostics.CapabilityStatus
import com.example.cloudstream.desktop.plugins.diagnostics.CompatibilityDiagnostics
import com.example.cloudstream.desktop.plugins.diagnostics.DiagnosticRenderer
import com.example.cloudstream.desktop.plugins.diagnostics.TestEnvironment
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CompatibilityDiagnosticsTest {

    private val json = Json { prettyPrint = true }

    @Test
    fun `overall status computes PASS when all capabilities PASS`() {
        val caps = listOf(
            CapabilityResult("load", CapabilityStatus.PASS),
            CapabilityResult("search", CapabilityStatus.PASS),
            CapabilityResult("details", CapabilityStatus.PASS),
        )
        assertEquals(CapabilityStatus.PASS, CompatibilityDiagnostics.computeOverall(caps))
    }

    @Test
    fun `overall status computes PARTIAL when any capability PARTIAL and no FAIL`() {
        val caps = listOf(
            CapabilityResult("load", CapabilityStatus.PASS),
            CapabilityResult("search", CapabilityStatus.PARTIAL),
            CapabilityResult("details", CapabilityStatus.PASS),
        )
        assertEquals(CapabilityStatus.PARTIAL, CompatibilityDiagnostics.computeOverall(caps))
    }

    @Test
    fun `overall status computes FAIL when any capability FAIL`() {
        val caps = listOf(
            CapabilityResult("load", CapabilityStatus.PASS),
            CapabilityResult("search", CapabilityStatus.FAIL),
            CapabilityResult("details", CapabilityStatus.PASS),
        )
        assertEquals(CapabilityStatus.FAIL, CompatibilityDiagnostics.computeOverall(caps))
    }

    @Test
    fun `overall status computes BLOCKED_ANDROID when any capability BLOCKED_ANDROID and no FAIL`() {
        val caps = listOf(
            CapabilityResult("load", CapabilityStatus.BLOCKED_ANDROID),
            CapabilityResult("search", CapabilityStatus.NOT_TESTED),
        )
        assertEquals(CapabilityStatus.BLOCKED_ANDROID, CompatibilityDiagnostics.computeOverall(caps))
    }

    @Test
    fun `overall status computes BLOCKED_ENVIRONMENT when blocked and no higher priority`() {
        val caps = listOf(
            CapabilityResult("load", CapabilityStatus.BLOCKED_ENVIRONMENT),
            CapabilityResult("search", CapabilityStatus.NOT_TESTED),
        )
        assertEquals(CapabilityStatus.BLOCKED_ENVIRONMENT, CompatibilityDiagnostics.computeOverall(caps))
    }

    @Test
    fun `overall status computes INCONCLUSIVE when only inconclusive`() {
        val caps = listOf(
            CapabilityResult("load", CapabilityStatus.INCONCLUSIVE),
            CapabilityResult("search", CapabilityStatus.NOT_TESTED),
        )
        assertEquals(CapabilityStatus.INCONCLUSIVE, CompatibilityDiagnostics.computeOverall(caps))
    }

    @Test
    fun `overall status computes NOT_TESTED when all NOT_TESTED`() {
        val caps = listOf(
            CapabilityResult("load", CapabilityStatus.NOT_TESTED),
            CapabilityResult("search", CapabilityStatus.NOT_TESTED),
        )
        assertEquals(CapabilityStatus.NOT_TESTED, CompatibilityDiagnostics.computeOverall(caps))
    }

    @Test
    fun `serialization roundtrip preserves data`() {
        val diagnostics = CompatibilityDiagnostics(
            provider = "TestProvider",
            repo = "test/repo",
            version = "1.0",
            artifactSha256 = "a".repeat(64),
            artifactSize = 12345,
            manifestName = "Test Plugin",
            pluginClassName = "test.TestPlugin",
            requiresResources = false,
            dexCount = 1,
            dexVersions = listOf("35"),
            androidRefs = emptyList(),
            nativeRefs = emptyList(),
            dynamicRefs = emptyList(),
            preflightStatus = "ACCEPTED",
            preflightReasons = emptyList(),
            capabilities = listOf(
                CapabilityResult("load", CapabilityStatus.PASS, evidence = "loaded ok"),
                CapabilityResult("search", CapabilityStatus.FAIL, errorMessage = "downloader is null"),
            ),
            testDate = "2026-12-11T10:00:00Z",
            testEnvironment = TestEnvironment(
                workerLauncher = "LINUX_BUBBLEWRAP_RESOURCE_LIMITED",
                proxyMode = "RESTRICTED_PUBLIC_PROXY",
                dex2jvmSha = "6041373...",
                unshareNet = true,
            ),
            command = "test command",
            overallStatus = CapabilityStatus.PARTIAL,
            evidence = "test evidence",
            reproduced = true,
        )

        val jsonString = json.encodeToString(diagnostics)
        val decoded = json.decodeFromString<CompatibilityDiagnostics>(jsonString)

        assertEquals(diagnostics.provider, decoded.provider)
        assertEquals(diagnostics.overallStatus, decoded.overallStatus)
        assertEquals(diagnostics.capabilities.size, decoded.capabilities.size)
        assertEquals(diagnostics.capabilities[1].errorMessage, decoded.capabilities[1].errorMessage)
    }
}