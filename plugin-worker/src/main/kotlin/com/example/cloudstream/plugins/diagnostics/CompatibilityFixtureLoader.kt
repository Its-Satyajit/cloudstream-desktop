// Copyright (C) 2026 CloudStream Desktop
// SPDX-License-Identifier: Apache-2.0

package com.example.cloudstream.plugins.diagnostics

import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Loads [CompatibilityResult] values from JSON fixtures.
 *
 * Fixtures are the reproducible inputs for batched compatibility runs: they record a
 * provider outcome exactly so a classification can be replayed without network access.
 *
 * A fixture captures what was observed (capabilities + outcomes + evidence). The loader
 * derives the overall classification from that evidence, so a manually declared `overall`
 * cannot contradict the capability outcomes: it is cross-checked and rejected on mismatch.
 */
object CompatibilityFixtureLoader {

    private val json = Json {
        ignoreUnknownKeys = false
        explicitNulls = false
        coerceInputValues = false
    }

    /**
     * @throws IllegalArgumentException when the fixture is malformed, contains duplicate
     *   capability names, declares an unknown enum value, or declares an overall state
     *   that contradicts its capability evidence.
     */
    fun load(text: String): CompatibilityResult {
        val fixture = try {
            json.decodeFromString(CompatibilityFixture.serializer(), text)
        } catch (e: SerializationException) {
            throw IllegalArgumentException("Invalid compatibility fixture: ${e.message}", e)
        }
        return fixture.toResult()
    }

    /** Serialize a classified result back to fixture form (round-trips through [load]). */
    fun dump(result: CompatibilityResult): String =
        json.encodeToString(CompatibilityFixture.serializer(), CompatibilityFixture.of(result))
}

@Serializable
data class CompatibilityFixture(
    val providerId: String,
    val providerName: String,
    val providerVersion: String? = null,
    val capabilities: List<CapabilityFixture>,
    val procedure: String,
    val testedAt: String? = null,
    val environment: EnvironmentFixture? = null,
    val overall: String? = null,
    val reproduced: Boolean = false,
    val notes: String? = null
) {
    init {
        require(providerId.isNotBlank()) { "providerId must not be blank" }
        require(providerName.isNotBlank()) { "providerName must not be blank" }
        require(procedure.isNotBlank()) { "procedure must not be blank" }
        require(capabilities.isNotEmpty()) { "capabilities must not be empty" }
        val dupes = capabilities.groupBy { it.capability }.filterValues { it.size > 1 }.keys
        require(dupes.isEmpty()) { "Duplicate capabilities in fixture: ${dupes.joinToString()}" }
    }

    fun toResult(): CompatibilityResult {
        val caps = capabilities.map { it.toCapability() }
        val computed = aggregateCompatibilityStates(caps.map { it.outcome })
        val overall = if (overall == null) {
            computed
        } else {
            val declared = CompatibilityState.valueOf(
                parseEnum(CompatibilityState.entries.map { it.name }, overall, "overall")
            )
            require(declared == computed) {
                "Fixture declares overall='$declared' but capability evidence computes '$computed'"
            }
            declared
        }
        return CompatibilityResult(
            providerId = providerId,
            providerName = providerName,
            providerVersion = providerVersion,
            testTimestamp = testedAt?.let { parseInstant(it) } ?: Instant.EPOCH,
            testEnvironment = environment?.toEnvironment()
                ?: TestEnvironment(platform = "unknown", runtime = "unknown", networkMode = NetworkMode.UNKNOWN),
            capabilities = caps,
            overallResult = overall,
            procedure = procedure,
            reproduced = reproduced,
            notes = notes
        )
    }

    companion object {
        fun of(result: CompatibilityResult) = CompatibilityFixture(
            providerId = result.providerId,
            providerName = result.providerName,
            providerVersion = result.providerVersion,
            capabilities = result.capabilities.map(CapabilityFixture::of),
            procedure = result.procedure,
            testedAt = result.testTimestamp.toString(),
            environment = EnvironmentFixture.of(result.testEnvironment),
            overall = result.overallResult.name,
            reproduced = result.reproduced,
            notes = result.notes
        )

        internal fun parseEnum(allowed: List<String>, value: String, field: String): String {
            val upper = value.uppercase()
            if (upper !in allowed) {
                throw IllegalArgumentException(
                    "Unknown value for $field: '$value' (expected one of ${allowed.joinToString()})"
                )
            }
            return upper
        }

        internal fun parseInstant(value: String): Instant =
            try {
                Instant.parse(value)
            } catch (e: Exception) {
                throw IllegalArgumentException("testedAt must be ISO-8601 (got '$value')", e)
            }
    }
}

@Serializable
data class CapabilityFixture(
    val capability: String,
    val outcome: String,
    val reason: String? = null,
    val evidence: List<EvidenceFixture> = emptyList()
) {
    init {
        require(capability.isNotBlank()) { "capability must not be blank" }
    }

    fun toCapability(): CapabilityResult = CapabilityResult(
        capability = capability,
        outcome = CompatibilityState.valueOf(
            CompatibilityFixture.parseEnum(CompatibilityState.entries.map { it.name }, outcome, "capability '$capability' outcome")
        ),
        // Redact at ingestion so secrets can never reach persisted or rendered diagnostics.
        reason = reason?.let { DiagnosticRedactor.redact(it) },
        evidence = evidence.map { it.toReference() }
    )

    companion object {
        fun of(c: CapabilityResult) = CapabilityFixture(
            capability = c.capability,
            outcome = c.outcome.name,
            reason = c.reason,
            evidence = c.evidence.map(EvidenceFixture::of)
        )
    }
}

@Serializable
data class EvidenceFixture(
    val type: String,
    val path: String,
    val description: String? = null
) {
    init {
        require(path.isNotBlank()) { "evidence path must not be blank" }
    }

    fun toReference(): EvidenceReference = EvidenceReference(
        type = EvidenceType.valueOf(
            CompatibilityFixture.parseEnum(EvidenceType.entries.map { it.name }, type, "evidence type")
        ),
        path = path,
        description = description?.let { DiagnosticRedactor.redact(it) }
    )

    companion object {
        fun of(e: EvidenceReference) = EvidenceFixture(
            type = e.type.name,
            path = e.path,
            description = e.description
        )
    }
}

@Serializable
data class EnvironmentFixture(
    val platform: String,
    val platformVersion: String? = null,
    val runtime: String,
    val architecture: String? = null,
    val networkMode: String = "unknown",
    val proxyActive: Boolean = false
) {
    fun toEnvironment(): TestEnvironment = TestEnvironment(
        platform = platform,
        platformVersion = platformVersion,
        runtime = runtime,
        architecture = architecture,
        networkMode = NetworkMode.valueOf(
            CompatibilityFixture.parseEnum(NetworkMode.entries.map { it.name }, networkMode, "networkMode")
        ),
        proxyActive = proxyActive
    )

    companion object {
        fun of(e: TestEnvironment) = EnvironmentFixture(
            platform = e.platform,
            platformVersion = e.platformVersion,
            runtime = e.runtime,
            architecture = e.architecture,
            networkMode = e.networkMode.name,
            proxyActive = e.proxyActive
        )
    }
}
