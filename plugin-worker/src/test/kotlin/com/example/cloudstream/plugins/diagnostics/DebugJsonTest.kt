package com.example.cloudstream.plugins.diagnostics

import com.example.cloudstream.desktop.plugins.diagnostics.CapabilityResult
import com.example.cloudstream.desktop.plugins.diagnostics.CapabilityStatus
import com.example.cloudstream.desktop.plugins.diagnostics.CompatibilityDiagnostics
import com.example.cloudstream.desktop.plugins.diagnostics.DiagnosticRenderer
import com.example.cloudstream.desktop.plugins.diagnostics.TestEnvironment
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertTrue

class DebugJsonTest {
    
    private val sampleDiagnostics = CompatibilityDiagnostics(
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
        androidRefs = listOf("Landroid/app/Activity;", "Landroid/content/Context;"),
        nativeRefs = listOf("nativeMethod"),
        dynamicRefs = listOf("DexClassLoader"),
        preflightStatus = "ACCEPTED",
        preflightReasons = emptyList(),
        capabilities = listOf(
            CapabilityResult("load", CapabilityStatus.PASS, evidence = "loaded ok"),
            CapabilityResult("search", CapabilityStatus.FAIL, errorMessage = "downloader is null"),
            CapabilityResult("details", CapabilityStatus.NOT_TESTED),
        ),
        testDate = "2026-12-11T10:00:00Z",
        testEnvironment = TestEnvironment(
            workerLauncher = "LINUX_BUBBLEWRAP_RESOURCE_LIMITED",
            proxyMode = "RESTRICTED_PUBLIC_PROXY",
            dex2jvmSha = "6041373...",
            unshareNet = true,
        ),
        command = "test command with https://example.com/video?token=secret123&sig=abc",
        overallStatus = CapabilityStatus.PARTIAL,
        evidence = "test evidence with https://api.example.com?api_key=supersecret",
        reproduced = true,
    )

    @Test
    fun `debug json output`() {
        val json = DiagnosticRenderer.renderJson(sampleDiagnostics)
        println("=== JSON OUTPUT ===")
        println(json)
        println("=== END ===")
    }
}
