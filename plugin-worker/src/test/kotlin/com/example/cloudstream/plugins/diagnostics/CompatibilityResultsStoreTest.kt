// Copyright (C) 2026 CloudStream Desktop
// SPDX-License-Identifier: Apache-2.0

package com.example.cloudstream.plugins.diagnostics

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CompatibilityResultsStoreTest {

    private fun result(
        providerId: String,
        overall: CompatibilityState,
        caps: List<Pair<String, CompatibilityState>> = listOf("load" to overall),
        reproduced: Boolean = false,
        timestamp: Instant = Instant.parse("2026-12-11T00:00:00Z"),
    ): CompatibilityResult = CompatibilityResult(
        providerId = providerId,
        providerName = providerId.substringAfterLast('.'),
        providerVersion = "1.0.0",
        testTimestamp = timestamp,
        testEnvironment = TestEnvironment(
            platform = "linux",
            runtime = "jvm-21",
            networkMode = NetworkMode.PROXY_ONLY,
            proxyActive = true,
        ),
        capabilities = caps.map { (name, outcome) -> CapabilityResult(name, outcome, reason = "observed") },
        overallResult = aggregateCompatibilityStates(caps.map { it.second }),
        procedure = "unit fixture",
        reproduced = reproduced,
    )

    @Test
    fun `record and read back round-trips through the fixture loader`() {
        val store = CompatibilityResultsStore.inMemory()
        val original = result(
            "test.dailymotion",
            CompatibilityState.PASS,
            caps = listOf("load" to CompatibilityState.PASS, "search" to CompatibilityState.PASS),
        )
        store.record(original)

        val loaded = store.latestPerProvider().single()
        assertEquals(original.providerId, loaded.providerId)
        assertEquals(original.providerVersion, loaded.providerVersion)
        assertEquals(original.testTimestamp, loaded.testTimestamp)
        assertEquals(original.testEnvironment, loaded.testEnvironment)
        assertEquals(original.capabilities, loaded.capabilities)
        assertEquals(original.overallResult, loaded.overallResult)
        assertEquals(original.procedure, loaded.procedure)
        assertEquals(original.reproduced, loaded.reproduced)
    }

    @Test
    fun `latestPerProvider returns newest run per provider by insertion order`() {
        val store = CompatibilityResultsStore.inMemory()
        // Deliberately out of chronological order: latest row is decided by insertion (MAX id),
        // not by testedAt, so clock skew cannot reorder history.
        store.record(result("test.a", CompatibilityState.PASS, timestamp = Instant.parse("2026-12-12T00:00:00Z")))
        store.record(result("test.a", CompatibilityState.FAIL, timestamp = Instant.parse("2026-12-10T00:00:00Z")))
        store.record(result("test.b", CompatibilityState.BLOCKED_ANDROID))

        val latest = store.latestPerProvider().associate { it.providerId to it.overallResult }
        assertEquals(CompatibilityState.FAIL, latest["test.a"])
        assertEquals(CompatibilityState.BLOCKED_ANDROID, latest["test.b"])
    }

    @Test
    fun `resultsForProvider returns full history newest first`() {
        val store = CompatibilityResultsStore.inMemory()
        store.record(result("test.a", CompatibilityState.PASS, timestamp = Instant.parse("2026-12-10T00:00:00Z")))
        store.record(result("test.a", CompatibilityState.PARTIAL, caps = listOf("load" to CompatibilityState.PASS, "search" to CompatibilityState.INCONCLUSIVE)))
        store.record(result("test.b", CompatibilityState.PASS))

        val history = store.resultsForProvider("test.a")
        assertEquals(2, history.size)
        assertEquals(CompatibilityState.PARTIAL, history.first().overallResult)
        assertEquals(CompatibilityState.PASS, history.last().overallResult)
        assertEquals(emptyList(), store.resultsForProvider("test.missing"))
    }

    @Test
    fun `countByOverall counts every recorded run including superseded ones`() {
        val store = CompatibilityResultsStore.inMemory()
        store.record(result("test.a", CompatibilityState.PASS))
        store.record(result("test.a", CompatibilityState.FAIL))
        store.record(result("test.b", CompatibilityState.BLOCKED_ANDROID))

        val counts = store.countByOverall()
        assertEquals(1L, counts[CompatibilityState.PASS])
        assertEquals(1L, counts[CompatibilityState.FAIL])
        assertEquals(1L, counts[CompatibilityState.BLOCKED_ANDROID])
        assertEquals(3L, store.count())
    }

    @Test
    fun `file-backed store survives reopen`() {
        val dir = java.nio.file.Files.createTempDirectory("compat-store").toFile()
        val file = java.io.File(dir, "history/compat.db")
        val first = result("test.a", CompatibilityState.PASS)
        CompatibilityResultsStore.open(file).use { it.record(first) }

        val reopened = CompatibilityResultsStore.open(file)
        assertEquals(listOf(first.providerId), reopened.latestPerProvider().map { it.providerId })
        assertEquals(first.overallResult, reopened.latestPerProvider().single().overallResult)
    }

    @Test
    fun `corrupt stored fixture fails loudly instead of returning fabricated data`() {
        val store = CompatibilityResultsStore.inMemory()
        store.record(result("test.a", CompatibilityState.PASS))
        // Simulate on-disk corruption: the declared overall no longer matches capability evidence.
        val tamperedJson = CompatibilityFixtureLoader.dump(store.latestPerProvider().single())
            .replace("\"overall\":\"PASS\"", "\"overall\":\"FAIL\"")
        // Write directly through the query interface is not exposed; instead verify that the
        // loader (which the store reads through) rejects contradictory rows.
        val e = runCatching { CompatibilityFixtureLoader.load(tamperedJson) }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException, "expected contradictory fixture rejection, got $e")
    }
}
