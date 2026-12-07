package com.example.cloudstream.desktop.plugins.dex

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class DexCacheRecord(
    val sourcePath: String,
    val sourceSha256: String,
    val converterId: String,
    val converterVersion: String,
    val converterCommand: List<String>,
    val outputJar: String,
    val outputSha256: String,
    val createdAtEpochMs: Long,
    val preflightAccepted: Boolean,
    val preflightReasons: List<String> = emptyList(),
)

class DexConversionCache(
    private val cacheDir: File,
    private val json: Json = Json { prettyPrint = true; ignoreUnknownKeys = true },
) {
    fun get(source: File, sourceSha256: String, converterId: String, converterVersion: String, command: List<String>): File? {
        val record = readRecord(source, sourceSha256) ?: return null
        if (record.converterId != converterId) return null
        if (record.converterVersion != converterVersion) return null
        if (record.converterCommand != command) return null
        val out = File(record.outputJar)
        if (!out.isFile) return null
        val actual = DexCompatibilityPreflight.sha256(out)
        if (actual != record.outputSha256) return null
        return out
    }

    fun put(source: File, result: DexConversionResult, command: List<String>, preflight: DexPreflightReport) {
        cacheDir.mkdirs()
        val record = DexCacheRecord(
            sourcePath = source.absolutePath,
            sourceSha256 = result.sourceSha256,
            converterId = result.converterId,
            converterVersion = result.converterVersion,
            converterCommand = command,
            outputJar = result.outputJar.absolutePath,
            outputSha256 = result.outputSha256,
            createdAtEpochMs = System.currentTimeMillis(),
            preflightAccepted = preflight.accepted,
            preflightReasons = preflight.reasons.map { "${it.code}: ${it.message}" },
        )
        recordFile(source, result.sourceSha256).writeText(json.encodeToString(DexCacheRecord.serializer(), record))
    }

    fun readRecord(source: File, sourceSha256: String): DexCacheRecord? {
        val f = recordFile(source, sourceSha256)
        if (!f.isFile) return null
        return runCatching { json.decodeFromString(DexCacheRecord.serializer(), f.readText()) }.getOrNull()
    }

    private fun recordFile(source: File, sourceSha256: String): File {
        cacheDir.mkdirs()
        val name = source.nameWithoutExtension.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(cacheDir, "$name-$sourceSha256.json")
    }
}
