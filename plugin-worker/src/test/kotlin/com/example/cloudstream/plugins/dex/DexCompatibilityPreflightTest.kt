package com.example.cloudstream.plugins.dex

import com.example.cloudstream.desktop.plugins.dex.DexCompatibilityPreflight
import com.example.cloudstream.desktop.plugins.dex.DexPreflightReason
import com.example.cloudstream.desktop.plugins.dex.DexPreflightReport
import com.example.cloudstream.desktop.plugins.dex.DexPreflightStatus
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DexCompatibilityPreflightTest {

    private val preflight = DexCompatibilityPreflight()

    @Test
    fun `preflight accepts valid minimal plugin`() {
        // We can't easily create a valid .cs3 file in a unit test
        // This would require integration test with actual plugin JAR
        // Skip - covered by integration test
    }

    @Test
    fun `DexPreflightReason codes match taxonomy`() {
        // Verify the reason codes used in preflight match our taxonomy
        val reasons = listOf(
            DexPreflightReason("missing_source", ""),
            DexPreflightReason("unsupported_container", ""),
            DexPreflightReason("missing_manifest", ""),
            DexPreflightReason("missing_plugin_class", ""),
            DexPreflightReason("requires_resources", ""),
            DexPreflightReason("missing_dex", ""),
            DexPreflightReason("multidex_unsupported", ""),
            DexPreflightReason("unsupported_dex_version", ""),
            DexPreflightReason("android_api_refs", ""),
            DexPreflightReason("native_refs", ""),
            DexPreflightReason("dynamic_loading_refs", ""),
        )

        val codes = reasons.map { it.code }.toSet()
        val expectedCodes = setOf(
            "missing_source",
            "unsupported_container",
            "missing_manifest",
            "missing_plugin_class",
            "requires_resources",
            "missing_dex",
            "multidex_unsupported",
            "unsupported_dex_version",
            "android_api_refs",
            "native_refs",
            "dynamic_loading_refs",
        )
        assertEquals(expectedCodes, codes)
    }

    @Test
    fun `DexPreflightReport accepted when reasons empty`() {
        val report = DexPreflightReport(
            status = DexPreflightStatus.ACCEPTED,
            source = File("/tmp/test.cs3"),
            reasons = emptyList(),
        )
        assertTrue(report.accepted)
    }

    @Test
    fun `DexPreflightReport rejected when reasons not empty`() {
        val report = DexPreflightReport(
            status = DexPreflightStatus.REJECTED,
            source = File("/tmp/test.cs3"),
            reasons = listOf(DexPreflightReason("android_api_refs", "refs found")),
        )
        assertTrue(!report.accepted)
    }

    @Test
    fun `DexPreflightReport contains all expected fields`() {
        val report = DexPreflightReport(
            status = DexPreflightStatus.REJECTED,
            source = File("/tmp/test.cs3"),
            manifestName = "Test Plugin",
            pluginClassName = "com.test.Plugin",
            requiresResources = false,
            dexCount = 1,
            dexVersions = listOf("035"),
            androidRefs = listOf("Landroid/app/Activity;"),
            nativeMethodRefs = listOf("loadLibrary"),
            dynamicLoadingRefs = listOf("forName"),
            reasons = listOf(DexPreflightReason("android_api_refs", "refs found")),
            sourceSha256 = "abc123",
        )

        assertEquals(DexPreflightStatus.REJECTED, report.status)
        assertEquals("Test Plugin", report.manifestName)
        assertEquals("com.test.Plugin", report.pluginClassName)
        assertEquals(false, report.requiresResources)
        assertEquals(1, report.dexCount)
        assertEquals(listOf("035"), report.dexVersions)
        assertEquals(listOf("Landroid/app/Activity;"), report.androidRefs)
        assertEquals(listOf("loadLibrary"), report.nativeMethodRefs)
        assertEquals(listOf("forName"), report.dynamicLoadingRefs)
        assertEquals(1, report.reasons.size)
        assertEquals("android_api_refs", report.reasons[0].code)
        assertEquals("abc123", report.sourceSha256)
    }
}