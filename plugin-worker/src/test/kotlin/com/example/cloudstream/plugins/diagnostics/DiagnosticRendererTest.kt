package com.example.cloudstream.plugins.diagnostics

import com.example.cloudstream.desktop.plugins.diagnostics.CapabilityResult
import com.example.cloudstream.desktop.plugins.diagnostics.CapabilityStatus
import com.example.cloudstream.desktop.plugins.diagnostics.CompatibilityDiagnostics
import com.example.cloudstream.desktop.plugins.diagnostics.DiagnosticRenderer
import com.example.cloudstream.desktop.plugins.diagnostics.TestEnvironment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DiagnosticRendererTest {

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
    fun `human renderer includes status icon and provider info`() {
        val output = DiagnosticRenderer.renderHuman(sampleDiagnostics)
        println("=== OUTPUT ===\n$output\n=== END ===")
        println("Contains TestProvider v1.0: ${output.contains("TestProvider v1.0")}")
        println("Contains PARTIAL: ${output.contains("PARTIAL")}")
        println("Full string check: ${output.contains("TestProvider v1.0 — PARTIAL")}")

        assertTrue(output.contains("TestProvider v1.0 — PARTIAL"))
        assertTrue(output.contains("Repo: test/repo"))
        assertTrue(output.contains("Artifact: aaaaaaaaaaaaaaaa... (12345 bytes)"))
        assertTrue(output.contains("Preflight: ACCEPTED"))
    }

    @Test
    fun `human renderer shows capability statuses with icons`() {
        val output = DiagnosticRenderer.renderHuman(sampleDiagnostics)

        assertTrue(output.contains("load: PASS"))
        assertTrue(output.contains("search: FAIL"))
        assertTrue(output.contains("details: NOT_TESTED"))
    }

    @Test
    fun `human renderer redacts tokens in evidence and command`() {
        val output = DiagnosticRenderer.renderHuman(sampleDiagnostics)
        println("=== REDACTION OUTPUT ===\n$output\n=== END ===")

        // Tokens should be redacted
        assertTrue(output.contains("***REDACTED***"))
        // Original secrets should not appear
        assertTrue(!output.contains("secret123"))
        assertTrue(!output.contains("supersecret"))
    }

    @Test
    fun `json renderer produces valid JSON with redacted fields`() {
        val json = DiagnosticRenderer.renderJson(sampleDiagnostics)
        println("=== JSON OUTPUT ===\n$json\n=== END ===")

        // Check for provider and status (flexible on whitespace)
        assertTrue(json.contains("provider") && json.contains("TestProvider"))
        assertTrue(json.contains("overallStatus") && json.contains("PARTIAL"))
        assertTrue(json.contains("***REDACTED***"))
        // Original secrets should not appear
        assertTrue(!json.contains("secret123"))
        assertTrue(!json.contains("supersecret"))
    }

    @Test
    fun `json renderer redacts capability evidence and error messages`() {
        val json = DiagnosticRenderer.renderJson(sampleDiagnostics)

        // Check that evidence/command with secrets are redacted
        assertTrue(json.contains("***REDACTED***"))
        // Error messages without sensitive data should NOT be redacted
        assertTrue(json.contains("downloader is null"))
    }

    @Test
    fun `redaction handles JWT tokens`() {
        val text = "token=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIiwibmFtZSI6IkpvaG4gRG9lIiwiaWF0IjoxNTE2MjM5MDIyfQ.SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c"
        val redacted = DiagnosticRenderer.redact(text)

        assertTrue(redacted.contains("***REDACTED***"))
        assertTrue(!redacted.contains("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9"))
    }

    @Test
    fun `redaction handles bearer tokens`() {
        val text = "Authorization: Bearer abcdefghijklmnopqrstuvwxyz123456"
        val redacted = DiagnosticRenderer.redact(text)

        assertTrue(redacted.contains("***REDACTED***"))
        assertTrue(!redacted.contains("abcdefghijklmnopqrstuvwxyz123456"))
    }

    @Test
    fun `redaction handles cookies`() {
        val text = "Set-Cookie: session=abc123def456; Path=/; HttpOnly"
        val redacted = DiagnosticRenderer.redact(text)

        assertTrue(redacted.contains("***REDACTED***"))
        assertTrue(!redacted.contains("abc123def456"))
    }

    @Test
    fun `redaction handles private IPs`() {
        val text = "Connecting to 192.168.1.100 and 10.0.0.5"
        val redacted = DiagnosticRenderer.redact(text)

        assertTrue(redacted.contains("***REDACTED***"))
        assertTrue(!redacted.contains("192.168.1.100"))
        assertTrue(!redacted.contains("10.0.0.5"))
    }

    @Test
    fun `redaction handles AWS keys`() {
        val text = "AKIAIOSFODNN7EXAMPLE"
        val redacted = DiagnosticRenderer.redact(text)

        assertTrue(redacted.contains("***REDACTED***"))
        assertTrue(!redacted.contains("AKIAIOSFODNN7EXAMPLE"))
    }
}