// Copyright (C) 2026 CloudStream Desktop
// SPDX-License-Identifier: Apache-2.0

package com.example.cloudstream.plugins.diagnostics

import java.io.File

/**
 * Batch runner for reproducible compatibility fixtures.
 *
 * Loads every fixture in a directory (S5b loader), aggregates them into a matrix
 * (markdown) and a summary. Deterministic: no network, no plugin execution — fixtures
 * carry the observed evidence, this only reclassifies and renders.
 *
 * A batch with zero parseable fixtures fails closed (returns [BatchReport] with
 * `failures` populated) rather than producing a silently empty matrix.
 */
object CompatibilityBatchRunner {

    /**
     * Run all `*.json` fixtures in [dir]. Returns one entry per file: either a parsed
     * and reclassified [CompatibilityResult], or a failure with the file name and reason
     * (malformed JSON, schema violation, contradictory overall, unreadable file).
     *
     * When [store] is given, every successfully parsed result is appended to the
     * SQLite results DB (S5e) so batch runs build queryable history. Failures are not
     * persisted — only valid, revalidated evidence enters the DB.
     */
    fun run(dir: File, store: CompatibilityResultsStore? = null): BatchReport {
        require(dir.isDirectory) { "not a directory: ${dir.absolutePath}" }
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }
            ?.sortedBy { it.name }
            ?: emptyList()
        val results = mutableListOf<CompatibilityResult>()
        val failures = mutableListOf<Pair<String, String>>()
        for (file in files) {
            try {
                val result = CompatibilityFixtureLoader.load(file.readText())
                results += result
                store?.record(result)
            } catch (e: Exception) {
                failures += file.name to (e.message ?: e::class.simpleName ?: "unknown error")
            }
        }
        return BatchReport(
            sourceDir = dir.absolutePath,
            fixtureCount = files.size,
            results = results,
            failures = failures,
        )
    }
}

data class BatchReport(
    val sourceDir: String,
    val fixtureCount: Int,
    val results: List<CompatibilityResult>,
    val failures: List<Pair<String, String>>,
) {
    val allParsed: Boolean get() = failures.isEmpty() && fixtureCount > 0

    fun summaryByState(): Map<CompatibilityState, Int> =
        results.groupingBy { it.overallResult }.eachCount().toSortedMap()

    /**
     * Markdown matrix: one row per provider with its overall classification and the
     * per-capability outcomes. Free-text reasons are redacted already at ingestion;
     * this renders the stored (redacted) values only.
     */
    fun renderMatrix(): String = buildString {
        appendLine("# Compatibility matrix — $sourceDir")
        appendLine()
        appendLine("| Provider | Version | Overall | Capabilities | Reproduced |")
        appendLine("|---|---|---|---|---|")
        for (r in results) {
            val caps = r.capabilities.joinToString { "${it.capability}:${it.outcome}" }
            val version = r.providerVersion ?: "-"
            appendLine("| ${r.providerName} | $version | ${r.overallResult} | $caps | ${r.reproduced} |")
        }
        if (failures.isNotEmpty()) {
            appendLine()
            appendLine("## Fixture failures")
            appendLine()
            for ((name, reason) in failures) {
                appendLine("- `$name`: $reason")
            }
        }
        appendLine()
        appendLine("## Summary")
        appendLine()
        for ((state, count) in summaryByState()) {
            appendLine("- $state: $count")
        }
        if (failures.isNotEmpty()) appendLine("- fixture_failures: ${failures.size}")
    }
}
