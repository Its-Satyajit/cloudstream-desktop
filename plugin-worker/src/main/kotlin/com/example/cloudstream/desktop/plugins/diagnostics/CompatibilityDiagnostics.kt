package com.example.cloudstream.desktop.plugins.diagnostics

import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant

@Serializable
enum class CapabilityStatus {
    PASS,
    PARTIAL,
    BLOCKED_ENVIRONMENT,
    BLOCKED_ANDROID,
    FAIL,
    INCONCLUSIVE,
    NOT_TESTED,
}

@Serializable
data class CapabilityResult(
    val capability: String,
    val status: CapabilityStatus,
    val evidence: String? = null,
    val errorMessage: String? = null,
)

@Serializable
data class TestEnvironment(
    val workerLauncher: String,
    val proxyMode: String,
    val dex2jvmSha: String,
    val unshareNet: Boolean,
)

@Serializable
data class CompatibilityDiagnostics(
    val provider: String,
    val repo: String,
    val version: String,
    val artifactSha256: String,
    val artifactSize: Long,
    val manifestName: String?,
    val pluginClassName: String?,
    val requiresResources: Boolean?,
    val dexCount: Int,
    val dexVersions: List<String>,
    val androidRefs: List<String>,
    val nativeRefs: List<String>,
    val dynamicRefs: List<String>,
    val preflightStatus: String,
    val preflightReasons: List<String>,
    val capabilities: List<CapabilityResult>,
    val testDate: String,
    val testEnvironment: TestEnvironment,
    val command: String,
    val overallStatus: CapabilityStatus,
    val evidence: String,
    val reproduced: Boolean,
) {
    companion object {
        fun computeOverall(capabilities: List<CapabilityResult>): CapabilityStatus {
            val statuses = capabilities.map { it.status }.toSet()
            return when {
                CapabilityStatus.FAIL in statuses -> CapabilityStatus.FAIL
                CapabilityStatus.BLOCKED_ANDROID in statuses -> CapabilityStatus.BLOCKED_ANDROID
                CapabilityStatus.BLOCKED_ENVIRONMENT in statuses -> CapabilityStatus.BLOCKED_ENVIRONMENT
                CapabilityStatus.PARTIAL in statuses -> CapabilityStatus.PARTIAL
                CapabilityStatus.INCONCLUSIVE in statuses -> CapabilityStatus.INCONCLUSIVE
                statuses == setOf(CapabilityStatus.PASS) -> CapabilityStatus.PASS
                else -> CapabilityStatus.NOT_TESTED
            }
        }
    }
}