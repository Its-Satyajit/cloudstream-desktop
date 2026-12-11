// Copyright (C) 2026 CloudStream Desktop
// SPDX-License-Identifier: Apache-2.0

package com.example.cloudstream.plugins.diagnostics

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CompatibilityResultTest {

    private val env = TestEnvironment(platform = "linux", runtime = "JVM 21")

    private fun cap(name: String, state: CompatibilityState) = CapabilityResult(name, state)

    private fun result(overall: CompatibilityState, caps: List<CapabilityResult>) = CompatibilityResult(
        providerId = "test-provider",
        providerName = "Test Provider",
        providerVersion = "1.0",
        testTimestamp = java.time.Instant.parse("2026-12-11T10:00:00Z"),
        testEnvironment = env,
        capabilities = caps,
        overallResult = overall,
        procedure = "./gradlew :plugin-worker:test --tests TestBatch"
    )

    // ---- CapabilityResult validation ----

    @Test
    fun `blank capability rejected`() {
        assertThrows(IllegalArgumentException::class.java) { CapabilityResult("", CompatibilityState.PASS) }
    }

    @Test
    fun `capability with newline rejected`() {
        assertThrows(IllegalArgumentException::class.java) { CapabilityResult("a\nb", CompatibilityState.PASS) }
    }

    @Test
    fun `blank evidence path rejected`() {
        assertThrows(IllegalArgumentException::class.java) { EvidenceReference(EvidenceType.LOG, "  ") }
    }

    @Test
    fun `blank providerId rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            result(CompatibilityState.PASS, listOf(cap("load", CompatibilityState.PASS))).let {
                CompatibilityResult("", "X", null, java.time.Instant.now(), env, listOf(cap("load", CompatibilityState.PASS)), CompatibilityState.PASS, "cmd")
            }
        }
    }

    @Test
    fun `blank procedure rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            CompatibilityResult("id", "X", null, java.time.Instant.now(), env, listOf(cap("load", CompatibilityState.PASS)), CompatibilityState.PASS, "  ")
        }
    }

    // ---- State metadata ----

    @Test
    fun `isSuccess true for PASS and PARTIAL only`() {
        assertTrue(CompatibilityState.PASS.isSuccess)
        assertTrue(CompatibilityState.PARTIAL.isSuccess)
        assertFalse(CompatibilityState.FAIL.isSuccess)
        assertFalse(CompatibilityState.BLOCKED_ENV.isSuccess)
        assertFalse(CompatibilityState.INCONCLUSIVE.isSuccess)
        assertFalse(CompatibilityState.NOT_TESTED.isSuccess)
    }

    @Test
    fun `isDefinitiveFailure only for FAIL`() {
        assertTrue(CompatibilityState.FAIL.isDefinitiveFailure)
        assertFalse(CompatibilityState.BLOCKED_ENV.isDefinitiveFailure)
        assertFalse(CompatibilityState.BLOCKED_ANDROID.isDefinitiveFailure)
        assertFalse(CompatibilityState.INCONCLUSIVE.isDefinitiveFailure)
    }

    @Test
    fun `isEnvironmentBlocked covers BLOCKED_ENV and BLOCKED_ANDROID`() {
        assertTrue(CompatibilityState.BLOCKED_ENV.isEnvironmentBlocked)
        assertTrue(CompatibilityState.BLOCKED_ANDROID.isEnvironmentBlocked)
        assertFalse(CompatibilityState.FAIL.isEnvironmentBlocked)
        assertFalse(CompatibilityState.PARTIAL.isEnvironmentBlocked)
    }

    // ---- Aggregation precedence ----

    @Test
    fun `empty aggregation yields NOT_TESTED`() {
        assertEquals(CompatibilityState.NOT_TESTED, aggregateCompatibilityStates(emptyList()))
    }

    @Test
    fun `all PASS aggregates to PASS`() {
        val s = listOf(CompatibilityState.PASS, CompatibilityState.PASS, CompatibilityState.PASS)
        assertEquals(CompatibilityState.PASS, aggregateCompatibilityStates(s))
    }

    @Test
    fun `any FAIL aggregates to FAIL`() {
        val s = listOf(CompatibilityState.PASS, CompatibilityState.FAIL)
        assertEquals(CompatibilityState.FAIL, aggregateCompatibilityStates(s))
    }

    @Test
    fun `BLOCKED_ENV wins over PASS`() {
        val s = listOf(CompatibilityState.PASS, CompatibilityState.BLOCKED_ENV)
        assertEquals(CompatibilityState.BLOCKED_ENV, aggregateCompatibilityStates(s))
    }

    @Test
    fun `BLOCKED_ANDROID wins over PASS`() {
        val s = listOf(CompatibilityState.PASS, CompatibilityState.BLOCKED_ANDROID)
        assertEquals(CompatibilityState.BLOCKED_ANDROID, aggregateCompatibilityStates(s))
    }

    @Test
    fun `FAIL wins over BLOCKED states`() {
        val s = listOf(CompatibilityState.BLOCKED_ENV, CompatibilityState.BLOCKED_ANDROID, CompatibilityState.FAIL)
        assertEquals(CompatibilityState.FAIL, aggregateCompatibilityStates(s))
    }

    @Test
    fun `BLOCKED_ANDROID wins over BLOCKED_ENV`() {
        val s = listOf(CompatibilityState.BLOCKED_ENV, CompatibilityState.BLOCKED_ANDROID)
        assertEquals(CompatibilityState.BLOCKED_ANDROID, aggregateCompatibilityStates(s))
    }

    @Test
    fun `mixed PASS and INCONCLUSIVE aggregates to PARTIAL`() {
        val s = listOf(CompatibilityState.PASS, CompatibilityState.INCONCLUSIVE)
        assertEquals(CompatibilityState.PARTIAL, aggregateCompatibilityStates(s))
    }

    @Test
    fun `all INCONCLUSIVE aggregates to INCONCLUSIVE`() {
        val s = listOf(CompatibilityState.INCONCLUSIVE, CompatibilityState.INCONCLUSIVE)
        assertEquals(CompatibilityState.INCONCLUSIVE, aggregateCompatibilityStates(s))
    }

    @Test
    fun `all blocked states aggregate to BLOCKED_ANDROID, never to FAIL`() {
        val s = listOf(CompatibilityState.BLOCKED_ENV, CompatibilityState.BLOCKED_ANDROID)
        assertEquals(CompatibilityState.BLOCKED_ANDROID, aggregateCompatibilityStates(s))
    }

    @Test
    fun `single BLOCKED_ENV stays BLOCKED_ENV`() {
        val s = listOf(CompatibilityState.BLOCKED_ENV)
        assertEquals(CompatibilityState.BLOCKED_ENV, aggregateCompatibilityStates(s))
    }

    @Test
    fun `single BLOCKED_ANDROID stays BLOCKED_ANDROID`() {
        val s = listOf(CompatibilityState.BLOCKED_ANDROID)
        assertEquals(CompatibilityState.BLOCKED_ANDROID, aggregateCompatibilityStates(s))
    }

    @Test
    fun `single INCONCLUSIVE stays INCONCLUSIVE`() {
        val s = listOf(CompatibilityState.INCONCLUSIVE)
        assertEquals(CompatibilityState.INCONCLUSIVE, aggregateCompatibilityStates(s))
    }

    @Test
    fun `single NOT_TESTED stays NOT_TESTED`() {
        val s = listOf(CompatibilityState.NOT_TESTED)
        assertEquals(CompatibilityState.NOT_TESTED, aggregateCompatibilityStates(s))
    }

    @Test
    fun `NOT_TESTED combined with PASS is PARTIAL`() {
        val s = listOf(CompatibilityState.PASS, CompatibilityState.NOT_TESTED)
        assertEquals(CompatibilityState.PARTIAL, aggregateCompatibilityStates(s))
    }

    @Test
    fun `aggregation is independent of input order`() {
        val states = listOf(
            CompatibilityState.PASS,
            CompatibilityState.BLOCKED_ENV,
            CompatibilityState.INCONCLUSIVE,
            CompatibilityState.PARTIAL,
        )
        val expected = aggregateCompatibilityStates(states)
        for (perm in permute(states)) {
            assertEquals(expected, aggregateCompatibilityStates(perm), "order $perm")
        }
    }

    private fun <T> permute(items: List<T>): List<List<T>> {
        if (items.size <= 1) return listOf(items)
        return items.flatMapIndexed { i, head -> permute(items.take(i) + items.drop(i + 1)).map { listOf(head) + it } }
    }

    // ---- CompatibilityResult convenience accessors ----

    @Test
    fun `isFullyCompatible true only when PASS overall`() {
        assertTrue(result(CompatibilityState.PASS, listOf(cap("load", CompatibilityState.PASS))).isFullyCompatible)
        assertFalse(result(CompatibilityState.PARTIAL, listOf(cap("load", CompatibilityState.PARTIAL))).isFullyCompatible)
        assertFalse(result(CompatibilityState.FAIL, listOf(cap("load", CompatibilityState.FAIL))).isFullyCompatible)
    }

    @Test
    fun `failedCapabilities lists only FAIL entries`() {
        val r = result(
            CompatibilityState.PARTIAL,
            listOf(
                cap("load", CompatibilityState.PASS),
                cap("details", CompatibilityState.FAIL),
                cap("search", CompatibilityState.PARTIAL),
                cap("links", CompatibilityState.FAIL),
            )
        )
        assertEquals(setOf("details", "links"), r.failedCapabilities.map { it.capability }.toSet())
    }

    @Test
    fun `blockedCapabilities lists BLOCKED_ENV and BLOCKED_ANDROID entries`() {
        val r = result(
            CompatibilityState.BLOCKED_ENV,
            listOf(
                cap("load", CompatibilityState.PASS),
                cap("search", CompatibilityState.BLOCKED_ENV),
                cap("details", CompatibilityState.BLOCKED_ANDROID),
            )
        )
        assertEquals(setOf("search", "details"), r.blockedCapabilities.map { it.capability }.toSet())
    }
}
