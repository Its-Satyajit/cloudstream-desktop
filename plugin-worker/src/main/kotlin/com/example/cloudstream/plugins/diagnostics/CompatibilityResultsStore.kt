// Copyright (C) 2026 CloudStream Desktop
// SPDX-License-Identifier: Apache-2.0

package com.example.cloudstream.plugins.diagnostics

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.example.cloudstream.plugins.diagnostics.db.CompatibilityDb
import com.example.cloudstream.plugins.diagnostics.db.CompatibilityRun
import java.io.File

/**
 * SQLite-backed store for historical compatibility results (S5e).
 *
 * Rows are append-only: every [record] adds a new run; nothing is updated or deleted,
 * so history is preserved and `MAX(id)` per provider is unambiguously the latest run.
 *
 * Each row keeps the full redacted fixture JSON (round-tripped through
 * [CompatibilityFixtureLoader]) plus normalized columns for querying. Reading a row
 * re-parses and re-validates the fixture: a row whose declared overall contradicts its
 * capability evidence fails loudly instead of returning fabricated data.
 */
class CompatibilityResultsStore private constructor(private val driver: SqlDriver, private val db: CompatibilityDb) : AutoCloseable {

    /** Appends one result run. @throws IllegalArgumentException if the fixture cannot round-trip. */
    fun record(result: CompatibilityResult) {
        val fixtureJson = CompatibilityFixtureLoader.dump(result)
        db.compatibilityQueries.insertRun(
            providerId = result.providerId,
            providerName = result.providerName,
            providerVersion = result.providerVersion,
            testedAt = result.testTimestamp.toString(),
            overall = result.overallResult.name,
            reproduced = if (result.reproduced) 1L else 0L,
            fixtureJson = fixtureJson,
        )
    }

    fun recordAll(results: List<CompatibilityResult>) {
        for (result in results) record(result)
    }

    /** Newest recorded run per provider, ordered by provider name. */
    fun latestPerProvider(): List<CompatibilityResult> =
        db.compatibilityQueries.latestRunPerProvider().executeAsList().map { toResult(it) }

    /** All recorded runs for one provider, newest first. */
    fun resultsForProvider(providerId: String): List<CompatibilityResult> =
        db.compatibilityQueries.runsForProvider(providerId).executeAsList().map { toResult(it) }

    /** Total recorded runs per overall state (latest and historical runs both count). */
    fun countByOverall(): Map<CompatibilityState, Long> =
        db.compatibilityQueries.countByOverall().executeAsList()
            .associate { CompatibilityState.valueOf(it.overallState) to it.resultCount }

    fun count(): Long = db.compatibilityQueries.countByOverall().executeAsList().sumOf { it.resultCount }

    override fun close() {
        driver.close()
    }

    private fun toResult(row: CompatibilityRun): CompatibilityResult = try {
        CompatibilityFixtureLoader.load(row.fixtureJson)
    } catch (e: Exception) {
        throw IllegalStateException(
            "Corrupt compatibility run row id=${row.id} providerId=${row.providerId}: ${e.message}",
            e,
        )
    }

    companion object {
        /** In-memory store for tests. */
        fun inMemory(): CompatibilityResultsStore {
            val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
            CompatibilityDb.Schema.create(driver)
            return CompatibilityResultsStore(driver, CompatibilityDb(driver))
        }

        /** Opens (or creates) a file-backed store. Parent directories are created. */
        fun open(file: File): CompatibilityResultsStore {
            file.parentFile?.mkdirs()
            val driver = JdbcSqliteDriver("jdbc:sqlite:${file.absolutePath}")
            // Create the schema only for a brand-new/empty DB file; re-running CREATE TABLE
            // on an existing store would fail hard (append-only history must survive reopen).
            if (!file.exists() || file.length() == 0L) {
                CompatibilityDb.Schema.create(driver)
            }
            return CompatibilityResultsStore(driver, CompatibilityDb(driver))
        }
    }
}
