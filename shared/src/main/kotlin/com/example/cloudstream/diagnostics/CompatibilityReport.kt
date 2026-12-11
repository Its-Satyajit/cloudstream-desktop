package com.example.cloudstream.diagnostics

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

@Serializable
data class CompatibilityReport(
    @SerialName("schemaVersion")
    val schemaVersion: Int = 1,
    @SerialName("generatedAt")
    val generatedAt: String,
    @SerialName("environment")
    val environment: TestEnvironment,
    @SerialName("plugins")
    val plugins: List<PluginReport>,
)

@Serializable
data class TestEnvironment(
    @SerialName("os")
    val os: String,
    @SerialName("arch")
    val arch: String,
    @SerialName("javaVersion")
    val javaVersion: String,
    @SerialName("dex2jvmVersion")
    val dex2jvmVersion: String,
    @SerialName("dex2jvmSha256")
    val dex2jvmSha256: String,
    @SerialName("hasBwrap")
    val hasBwrap: Boolean,
    @SerialName("hasSystemdRun")
    val hasSystemdRun: Boolean,
    @SerialName("proxyMode")
    val proxyMode: String,
    @SerialName("networkPolicy")
    val networkPolicy: String,
)

@Serializable
data class PluginReport(
    @SerialName("pluginId")
    val pluginId: String,
    @SerialName("repoName")
    val repoName: String,
    @SerialName("repoUrl")
    val repoUrl: String,
    @SerialName("artifactUrl")
    val artifactUrl: String,
    @SerialName("artifactSha256")
    val artifactSha256: String,
    @SerialName("artifactBytes")
    val artifactBytes: Long,
    @SerialName("extensionVersion")
    val extensionVersion: Int,
    @SerialName("requiresResources")
    val requiresResources: Boolean?,
    @SerialName("capabilities")
    val capabilities: CapabilityResults,
    @SerialName("overallVerdict")
    val overallVerdict: Verdict,
    @SerialName("evidence")
    val evidence: List<EvidenceEntry>,
)

@Serializable
enum class Capability {
    @SerialName("METADATA_FETCH") METADATA_FETCH,
    @SerialName("DOWNLOAD") DOWNLOAD,
    @SerialName("MANIFEST_PREFLIGHT") MANIFEST_PREFLIGHT,
    @SerialName("DEX_CONVERT") DEX_CONVERT,
    @SerialName("LOAD_REGISTER") LOAD_REGISTER,
    @SerialName("SEARCH") SEARCH,
    @SerialName("DETAILS") DETAILS,
    @SerialName("LOAD_LINKS") LOAD_LINKS,
    @SerialName("PLAYBACK") PLAYBACK,
}

@Serializable
data class CapabilityResults(
    @SerialName("results")
    val results: Map<Capability, CapabilityState>,
) {
    fun get(c: Capability): CapabilityState = results[c] ?: CapabilityState.NOT_TESTED
}

@Serializable
enum class CapabilityState {
    @SerialName("PASS") PASS,
    @SerialName("PARTIAL") PARTIAL,
    @SerialName("BLOCKED_ENVIRONMENT") BLOCKED_ENVIRONMENT,
    @SerialName("BLOCKED_ANDROID") BLOCKED_ANDROID,
    @SerialName("FAIL") FAIL,
    @SerialName("NOT_TESTED") NOT_TESTED,
}

@Serializable
data class EvidenceEntry(
    @SerialName("capability")
    val capability: Capability,
    @SerialName("state")
    val state: CapabilityState,
    @SerialName("command")
    val command: String,
    @SerialName("timestamp")
    val timestamp: String,
    @SerialName("durationMs")
    val durationMs: Long,
    @SerialName("workerLogExcerpt")
    val workerLogExcerpt: String?,
    @SerialName("errorCauseChain")
    val errorCauseChain: List<WorkerErrorCause>?,
)

@Serializable
data class WorkerErrorCause(
    @SerialName("type")
    val type: String,
    @SerialName("message")
    val message: String,
)

@Serializable
enum class Verdict {
    @SerialName("PASS") PASS,
    @SerialName("PARTIAL") PARTIAL,
    @SerialName("BLOCKED_ENVIRONMENT") BLOCKED_ENVIRONMENT,
    @SerialName("BLOCKED_ANDROID") BLOCKED_ANDROID,
    @SerialName("FAIL") FAIL,
}

@Serializable
data class PluginManifest(
    @SerialName("name")
    val name: String,
    @SerialName("version")
    val version: Int,
    @SerialName("repo")
    val repo: String?,
    @SerialName("requiresResources")
    val requiresResources: Boolean?,
    @SerialName("providers")
    val providers: List<String> = emptyList(),
)