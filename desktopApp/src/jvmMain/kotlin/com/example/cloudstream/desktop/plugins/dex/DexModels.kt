package com.example.cloudstream.desktop.plugins.dex

import java.io.File

enum class DexPreflightStatus { ACCEPTED, REJECTED }

data class DexPreflightReason(val code: String, val message: String)

data class DexPreflightReport(
    val status: DexPreflightStatus,
    val source: File,
    val manifestName: String? = null,
    val pluginClassName: String? = null,
    val requiresResources: Boolean? = null,
    val dexCount: Int = 0,
    val dexVersions: List<String> = emptyList(),
    val androidRefs: List<String> = emptyList(),
    val nativeMethodRefs: List<String> = emptyList(),
    val dynamicLoadingRefs: List<String> = emptyList(),
    val reasons: List<DexPreflightReason> = emptyList(),
    val sourceSha256: String? = null,
) {
    val accepted: Boolean get() = status == DexPreflightStatus.ACCEPTED
}

data class DexConversionRequest(
    val sourceCs3: File,
    val outputJar: File,
    val converterCommand: List<String>,
    val converterId: String = "dex2jvm",
    val converterVersion: String = "unknown",
    val timeoutSeconds: Long = 60,
    val maxOutputBytes: Long = 50L * 1024L * 1024L,
)

data class DexConversionResult(
    val sourceCs3: File,
    val outputJar: File,
    val converterId: String,
    val converterVersion: String,
    val sourceSha256: String,
    val outputSha256: String,
    val stdout: String,
    val stderr: String,
    val durationMs: Long,
    val cacheHit: Boolean = false,
)

class DexConversionException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

data class DexCacheEntry(
    val sourceSha256: String,
    val converterId: String,
    val converterVersion: String,
    val outputSha256: String,
    val outputJar: String,
    val createdAtEpochMs: Long,
)
