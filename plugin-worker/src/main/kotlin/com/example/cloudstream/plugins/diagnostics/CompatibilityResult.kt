// Copyright (C) 2026 CloudStream Desktop
// SPDX-License-Identifier: Apache-2.0

package com.example.cloudstream.plugins.diagnostics

import java.time.Instant
import kotlinx.serialization.Contextual
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Represents the outcome of a single capability test.
 */
@Serializable
data class CapabilityResult(
    val capability: String,
    val outcome: CompatibilityState,
    val reason: String? = null,
    val evidence: List<EvidenceReference> = emptyList()
) {
    init {
        require(capability.isNotBlank()) { "Capability must not be blank" }
        require(!capability.contains('\n')) { "Capability must not contain newlines" }
    }
}

/**
 * Reference to external evidence file or resource.
 */
@Serializable
data class EvidenceReference(
    val type: EvidenceType,
    val path: String,
    val description: String? = null
) {
    init {
        require(path.isNotBlank()) { "Evidence path must not be blank" }
    }
}

@Serializable
enum class EvidenceType {
    @SerialName("log") LOG,
    @SerialName("report") REPORT,
    @SerialName("fixture") FIXTURE,
    @SerialName("replay") REPLAY
}

/**
 * Aggregation rules for mixed capability outcomes, evaluated in strict precedence:
 *
 * 1. FAIL            - a demonstrated failure decides the provider, whatever else passed.
 * 2. BLOCKED_ANDROID - a structural, permanent gap outranks an environmental one.
 * 3. BLOCKED_ENV     - no valid conclusion possible; never downgraded to FAIL.
 * 4. PASS            - only when every tested capability passed.
 * 5. PARTIAL         - something worked and something else demonstrably did not.
 * 6. INCONCLUSIVE    - evidence exists but proves nothing either way.
 * 7. NOT_TESTED      - no capability evidence at all.
 *
 * The first matching rule wins, so the result is deterministic for any input order.
 */
fun aggregateCompatibilityStates(states: List<CompatibilityState>): CompatibilityState {
    if (states.isEmpty()) return CompatibilityState.NOT_TESTED

    val hasPass = states.any { it == CompatibilityState.PASS }
    val hasPartial = states.any { it == CompatibilityState.PARTIAL }

    return when {
        states.any { it == CompatibilityState.FAIL } -> CompatibilityState.FAIL
        states.any { it == CompatibilityState.BLOCKED_ANDROID } -> CompatibilityState.BLOCKED_ANDROID
        states.any { it == CompatibilityState.BLOCKED_ENV } -> CompatibilityState.BLOCKED_ENV
        states.all { it == CompatibilityState.PASS } -> CompatibilityState.PASS
        hasPass || hasPartial -> CompatibilityState.PARTIAL
        states.any { it == CompatibilityState.INCONCLUSIVE } -> CompatibilityState.INCONCLUSIVE
        else -> CompatibilityState.NOT_TESTED
    }
}

/**
 * Complete compatibility test result with provider metadata, capabilities tested,
 * and evidence references.
 */
@Serializable
data class CompatibilityResult(
    val providerId: String,
    val providerName: String,
    val providerVersion: String? = null,
    @Contextual
    val testTimestamp: Instant,
    val testEnvironment: TestEnvironment,
    val capabilities: List<CapabilityResult>,
    val overallResult: CompatibilityState,
    val procedure: String,
    val reproduced: Boolean = false,
    val notes: String? = null
) {
    init {
        require(providerId.isNotBlank()) { "Provider ID must not be blank" }
        require(providerName.isNotBlank()) { "Provider name must not be blank" }
        require(capabilities.isNotEmpty()) { "Capabilities must not be empty" }
        require(procedure.isNotBlank()) { "Procedure must not be blank" }
    }
    
    /** Returns true if all tested capabilities passed */
    val isFullyCompatible: Boolean get() = overallResult == CompatibilityState.PASS
    
    /** Returns the list of failed capabilities */
    val failedCapabilities: List<CapabilityResult> 
        get() = capabilities.filter { it.outcome == CompatibilityState.FAIL }
    
    /** Returns the list of environment-blocked capabilities */
    val blockedCapabilities: List<CapabilityResult>
        get() = capabilities.filter { it.outcome.isEnvironmentBlocked }
}

@Serializable
data class TestEnvironment(
    val platform: String,
    val platformVersion: String? = null,
    val runtime: String,
    val architecture: String? = null,
    val networkMode: NetworkMode = NetworkMode.PROXY_ONLY,
    val proxyActive: Boolean = false
)

@Serializable
enum class NetworkMode {
    @SerialName("direct") DIRECT,
    @SerialName("proxy_only") PROXY_ONLY,
    @SerialName("offline") OFFLINE,
    @SerialName("unknown") UNKNOWN
}