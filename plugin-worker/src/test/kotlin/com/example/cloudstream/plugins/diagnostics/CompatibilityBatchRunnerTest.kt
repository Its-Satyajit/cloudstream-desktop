// Copyright (C) 2026 CloudStream Desktop
// SPDX-License-Identifier: Apache-2.0

package com.example.cloudstream.plugins.diagnostics

import java.io.File
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CompatibilityBatchRunnerTest {

    private fun freshDir(name: String): File =
        File("/tmp/opencode/batch-unit-$name").apply {
            mkdirs()
            listFiles { f -> f.isFile && f.name.endsWith(".json") }?.forEach { it.delete() }
        }

    private fun fixtureJson(
        provider: String = "TestProvider",
        providerId: String = "test.provider",
        version: String? = "1.0.0",
        caps: List<Pair<String, CompatibilityState>> = emptyList(),
    ): String {
        val capJson = caps.joinToString(",") { (name, state) ->
            """{"capability":"$name","outcome":"$state","reason":"observed"}"""
        }
        val versionField = if (version != null) """"providerVersion":"$version",""" else ""
        return """{
            "providerId":"$providerId",
            "providerName":"$provider",
            $versionField
            "testedAt":"2026-12-11T00:00:00Z",
            "environment":{"platform":"linux","platformVersion":"6.8","runtime":"jvm-21","architecture":"x86_64","networkMode":"PROXY_ONLY"},
            "procedure":"unit fixture",
            "capabilities":[$capJson],
            "reproduced":false
        }"""
    }

    @Test
    fun `empty directory fails closed`() {
        val dir = freshDir("empty")
        val report = CompatibilityBatchRunner.run(dir)
        assertFalse(report.allParsed, "zero parseable fixtures must fail closed")
        assertTrue(report.results.isEmpty())
    }

    @Test
    fun `malformed fixture does not abort the batch`() {
        val dir = freshDir("mixed")
        File(dir, "a-good.json").writeText(fixtureJson("Good", providerId = "test.good", caps = listOf("load" to CompatibilityState.PASS)))
        File(dir, "b-broken.json").writeText("{not json")
        File(dir, "c-good.json").writeText(fixtureJson("Good2", caps = listOf("load" to CompatibilityState.FAIL)))

        val report = CompatibilityBatchRunner.run(dir)
        assertEquals(3, report.fixtureCount)
        assertEquals(2, report.results.size)
        assertEquals(1, report.failures.size)
        assertEquals("b-broken.json", report.failures.single().first)
        assertFalse(report.allParsed)
    }

    @Test
    fun `results are deterministic and sorted`() {
        val dir = freshDir("det")
        File(dir, "zz.json").writeText(fixtureJson("Zeta", caps = listOf("load" to CompatibilityState.PASS)))
        File(dir, "aa.json").writeText(fixtureJson("Alpha", caps = listOf("load" to CompatibilityState.PASS)))

        val report = CompatibilityBatchRunner.run(dir)
        assertEquals(listOf("Alpha", "Zeta"), report.results.map { it.providerName })
        assertTrue(report.allParsed)
    }

    @Test
    fun `matrix renders classification and failure section`() {
        val dir = freshDir("matrix")
        File(dir, "good.json").writeText(
            fixtureJson(
                "Mixed",
                caps = listOf(
                    "load" to CompatibilityState.PASS, "search" to CompatibilityState.BLOCKED_ANDROID,
                ),
            ),
        )
        File(dir, "bad.json").writeText("]]]")

        val matrix = CompatibilityBatchRunner.run(dir).renderMatrix()
        assertTrue("| Mixed | 1.0.0 | BLOCKED_ANDROID | load:PASS, search:BLOCKED_ANDROID | false |" in matrix)
        assertTrue("## Fixture failures" in matrix)
        assertTrue("- `bad.json`:" in matrix)
        assertTrue("BLOCKED_ANDROID: 1" in matrix)
    }

    @Test
    fun `summary counts per state`() {
        val dir = freshDir("summary")
        File(dir, "a.json").writeText(fixtureJson("A", caps = listOf("load" to CompatibilityState.PASS)))
        File(dir, "b.json").writeText(fixtureJson("B", caps = listOf("load" to CompatibilityState.PASS, "x" to CompatibilityState.FAIL)))
        File(dir, "c.json").writeText(fixtureJson("C", caps = listOf("load" to CompatibilityState.NOT_TESTED)))

        val summary = CompatibilityBatchRunner.run(dir).summaryByState()
        assertEquals(1, summary[CompatibilityState.PASS])
        assertEquals(1, summary[CompatibilityState.FAIL])
        assertEquals(1, summary[CompatibilityState.NOT_TESTED])
    }

    @Test
    fun `non-directory input is rejected`() {
        val f = File("/tmp/opencode/batch-unit-notadir.json").apply { writeText("{}") }
        val e = assertFailsWith<IllegalArgumentException> { CompatibilityBatchRunner.run(f) }
        assertTrue("not a directory" in (e.message ?: ""))
    }
}
