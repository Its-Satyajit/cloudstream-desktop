// Copyright (C) 2026 CloudStream Desktop
// SPDX-License-Identifier: Apache-2.0

package com.example.cloudstream.plugins.diagnostics

import kotlinx.serialization.json.Json

/**
 * Renders [CompatibilityResult] values for humans and for machine consumption.
 *
 * Both renderers run every free-text field through [DiagnosticRedactor], so secrets
 * (authorization headers, cookies, tokens, signed URLs, credentials in a URL userinfo
 * part, private IPs, provider API keys) cannot survive into a persisted report, a log
 * line, or the on-screen diagnostic. `renderJson` is the form safe to write to disk.
 *
 * Redaction applies only where a secret is actually present: a plain reason such as
 * `downloader is null` is shown unchanged so the user can act on it.
 */
object CompatibilityReportRenderer {

    private val json = Json { prettyPrint = true }

    /** One-line summary, e.g. `PARTIAL TestProvider v1.2.3 [test.provider.id]`. */
    fun renderSummary(result: CompatibilityResult): String =
        "${result.overallResult} ${result.providerName}" +
            (result.providerVersion?.let { " v$it" } ?: "") +
            " [${result.providerId}]"

    /**
     * Human-readable diagnostic: what was tested, what each capability did, and the
     * redacted reason. The procedure line is the command the user can re-run.
     */
    fun renderHuman(result: CompatibilityResult): String = buildString {
        append(result.overallResult).append(' ').append(result.providerName)
        result.providerVersion?.let { append(" v").append(it) }
        append('\n')
        append("  provider: ").append(result.providerId).append('\n')
        append("  tested:   ").append(result.testTimestamp).append('\n')
        append("  environment: ").append(result.testEnvironment.platform)
        result.testEnvironment.platformVersion?.let { append(' ').append(it) }
        append(" / ").append(result.testEnvironment.runtime)
        append(" / network=").append(result.testEnvironment.networkMode)
        if (result.testEnvironment.proxyActive) append(" (proxy active)")
        append('\n')
        append("  procedure: ").append(DiagnosticRedactor.redact(result.procedure)).append('\n')
        append("  reproduced: ").append(result.reproduced).append('\n')
        for (capability in result.capabilities) {
            append("  - ").append(capability.capability).append(": ").append(capability.outcome)
            capability.reason?.let { append(" — ").append(DiagnosticRedactor.redact(it)) }
            append('\n')
        }
        result.notes?.let { append("  notes: ").append(DiagnosticRedactor.redact(it)).append('\n') }
    }

    /**
     * Redacted JSON in fixture form, so an exported report reloads through
     * [CompatibilityFixtureLoader] and can be replayed without network access.
     */
    fun renderJson(result: CompatibilityResult): String = CompatibilityFixtureLoader.dump(redacted(result))

    /** Redact every free-text field in place (reasons, notes, evidence descriptions). */
    fun redacted(result: CompatibilityResult): CompatibilityResult = result.copy(
        procedure = DiagnosticRedactor.redact(result.procedure),
        notes = result.notes?.let { DiagnosticRedactor.redact(it) },
        capabilities = result.capabilities.map { capability ->
            capability.copy(
                reason = capability.reason?.let { DiagnosticRedactor.redact(it) },
                evidence = capability.evidence.map { reference ->
                    reference.copy(description = reference.description?.let { DiagnosticRedactor.redact(it) })
                },
            )
        },
    )
}
