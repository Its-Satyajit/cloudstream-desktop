// Copyright (C) 2026 CloudStream Desktop
// SPDX-License-Identifier: Apache-2.0

package com.example.cloudstream.desktop.worker

import com.example.cloudstream.plugins.diagnostics.aggregateCompatibilityStates
import com.example.cloudstream.plugins.diagnostics.CapabilityResult
import com.example.cloudstream.plugins.diagnostics.CompatibilityFixtureLoader
import com.example.cloudstream.plugins.diagnostics.CompatibilityResult
import com.example.cloudstream.plugins.diagnostics.CompatibilityState
import com.example.cloudstream.plugins.diagnostics.DiagnosticRedactor
import com.example.cloudstream.plugins.diagnostics.NetworkMode
import com.example.cloudstream.plugins.diagnostics.TestEnvironment
import java.io.File
import java.time.Instant

/**
 * S5d: turns one gated live batch observation (S11 smoke) into a reproducible
 * [CompatibilityResult] fixture on disk, so `CompatibilityBatchRunner` can aggregate
 * real evidence without network access afterwards.
 *
 * Redaction happens here, before anything is written: reasons and evidence strings are
 * passed through [DiagnosticRedactor] so secrets/cookies/tokens/signed URLs can never
 * reach the fixture file.
 */
object CompatibilityEvidenceRecorder {

    /**
     * Writes one fixture file and returns it.
     *
     * @param capabilities observed stage outcomes (load/search/details/links/playback...),
     *   with reasons already phrased from what was actually observed.
     */
    fun record(
        dir: File,
        providerId: String,
        providerName: String,
        providerVersion: String?,
        artifactSha256: String,
        artifactSizeBytes: Long,
        capabilities: List<CapabilityResult>,
        reproduced: Boolean,
        procedure: String,
        notes: String? = null,
        timestamp: Instant = Instant.now(),
    ): File {
        require(capabilities.isNotEmpty()) { "at least one capability observation is required" }
        val result = CompatibilityResult(
            providerId = providerId,
            providerName = providerName,
            providerVersion = providerVersion,
            testTimestamp = timestamp,
            testEnvironment = TestEnvironment(
                platform = System.getProperty("os.name")?.lowercase() ?: "unknown",
                runtime = "jvm-${System.getProperty("java.version")}",
                networkMode = NetworkMode.PROXY_ONLY,
                proxyActive = true,
            ),
            capabilities = capabilities.map { cap ->
                cap.copy(
                    reason = cap.reason?.let(DiagnosticRedactor::redact),
                    evidence = cap.evidence.map { ev ->
                        ev.copy(path = DiagnosticRedactor.redact(ev.path), description = ev.description?.let(DiagnosticRedactor::redact))
                    },
                )
            },
            overallResult = aggregateCompatibilityStates(capabilities.map { it.outcome }),
            procedure = procedure,
            reproduced = reproduced,
            notes = notes?.let(DiagnosticRedactor::redact),
        )
        dir.mkdirs()
        val file = fixtureFile(dir, providerId, artifactSha256)
        file.writeText(CompatibilityFixtureLoader.dump(result))
        return file
    }

    /** Stable file name: provider + artifact identity prefix (no URLs, no timestamps with clock skew). */
    fun fixtureFile(dir: File, providerId: String, artifactSha256: String): File =
        File(dir, "${providerId.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')}-${artifactSha256.take(8)}.json")

    /** Convenience constructors for the common stage outcomes. */
    fun pass(capability: String, reason: String) = CapabilityResult(capability, CompatibilityState.PASS, reason)
    fun fail(capability: String, reason: String) = CapabilityResult(capability, CompatibilityState.FAIL, reason)
    fun blockedAndroid(capability: String, reason: String) = CapabilityResult(capability, CompatibilityState.BLOCKED_ANDROID, reason)
    fun blockedEnv(capability: String, reason: String) = CapabilityResult(capability, CompatibilityState.BLOCKED_ENV, reason)
    fun inconclusive(capability: String, reason: String) = CapabilityResult(capability, CompatibilityState.INCONCLUSIVE, reason)
}
