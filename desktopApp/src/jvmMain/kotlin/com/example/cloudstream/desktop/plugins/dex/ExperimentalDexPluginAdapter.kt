package com.example.cloudstream.desktop.plugins.dex

import com.example.cloudstream.desktop.plugins.JvmPluginLoader
import com.example.cloudstream.desktop.plugins.PluginLoadResult
import java.io.File

data class ExperimentalDexAdapterConfig(
    val enabled: Boolean = false,
    val trustedSourceRoots: List<File> = emptyList(),
    val converterCommand: List<String> = emptyList(),
    val converterId: String = "dex2jvm",
    val converterVersion: String = "unknown",
    val timeoutSeconds: Long = 120,
    val maxOutputBytes: Long = 50L * 1024L * 1024L,
)

data class ExperimentalDexLoadResult(
    val preflight: DexPreflightReport,
    val conversion: DexConversionResult? = null,
    val load: PluginLoadResult? = null,
    val warning: String = WARNING,
) {
    companion object {
        const val WARNING = "Experimental DEX adapter: converted extensions execute code without an OS security sandbox. Use only explicitly trusted local artifacts."
    }
}

class ExperimentalDexPluginAdapter(
    private val loader: JvmPluginLoader = JvmPluginLoader(),
    private val preflight: DexCompatibilityPreflight = DexCompatibilityPreflight(),
    private val converter: Dex2JvmConverter? = null,
    private val cache: DexConversionCache? = null,
    private val stagingDir: File,
) {
    fun load(sourceCs3: File, config: ExperimentalDexAdapterConfig): ExperimentalDexLoadResult {
        require(config.enabled) { "Experimental DEX adapter is disabled by default. Explicit opt-in is required." }
        requireTrusted(sourceCs3, config)

        val report = preflight.inspect(sourceCs3)
        if (!report.accepted) {
            return ExperimentalDexLoadResult(preflight = report)
        }

        val conv = converter ?: throw DexConversionException("No DEX converter configured")
        require(config.converterCommand.isNotEmpty()) { "Converter command must be explicitly configured" }

        val sourceSha = report.sourceSha256 ?: DexCompatibilityPreflight.sha256(sourceCs3)
        val staged = stageOutput(sourceCs3, sourceSha)

        val cached = cache?.get(sourceCs3, sourceSha, config.converterId, config.converterVersion, config.converterCommand)
        val conversion = if (cached != null && cached.isFile) {
            if (cached.canonicalFile != staged.outputJar.canonicalFile) {
                copyToStage(cached, staged.outputJar)
            }
            DexConversionResult(
                sourceCs3 = sourceCs3,
                outputJar = staged.outputJar,
                converterId = config.converterId,
                converterVersion = config.converterVersion,
                sourceSha256 = sourceSha,
                outputSha256 = DexCompatibilityPreflight.sha256(staged.outputJar),
                stdout = "",
                stderr = "",
                durationMs = 0,
                cacheHit = true,
            )
        } else {
            val result = conv.convert(
                DexConversionRequest(
                    sourceCs3 = sourceCs3,
                    outputJar = staged.outputJar,
                    converterCommand = config.converterCommand,
                    converterId = config.converterId,
                    converterVersion = config.converterVersion,
                    timeoutSeconds = config.timeoutSeconds,
                    maxOutputBytes = config.maxOutputBytes,
                )
            )
            cache?.put(sourceCs3, result, config.converterCommand, report)
            result
        }

        // JvmPluginLoader resolves manifest from sibling .cs3 sidecar by basename.
        staged.sidecarCs3.parentFile?.mkdirs()
        if (!staged.sidecarCs3.exists()) {
            sourceCs3.copyTo(staged.sidecarCs3, overwrite = true)
        }

        val load = loader.loadJar(staged.outputJar)
        return ExperimentalDexLoadResult(preflight = report, conversion = conversion, load = load)
    }

    private data class Staged(val outputJar: File, val sidecarCs3: File)

    private fun stageOutput(sourceCs3: File, sourceSha256: String): Staged {
        val dir = File(stagingDir, sourceSha256.take(12)).apply { mkdirs() }
        val base = sourceCs3.nameWithoutExtension
        return Staged(
            outputJar = File(dir, "$base.jar"),
            sidecarCs3 = File(dir, "$base.cs3"),
        )
    }

    private fun copyToStage(cached: File, target: File) {
        target.parentFile?.mkdirs()
        cached.copyTo(target, overwrite = true)
    }

    private fun requireTrusted(source: File, config: ExperimentalDexAdapterConfig) {
        val roots = config.trustedSourceRoots.map { it.canonicalFile }
        require(roots.isNotEmpty()) { "Experimental DEX adapter requires explicit trustedSourceRoots" }
        val src = source.canonicalFile
        val trusted = roots.any { root -> src.path == root.path || src.path.startsWith(root.path + File.separator) }
        require(trusted) { "Refusing untrusted artifact outside trustedSourceRoots: ${source.absolutePath}" }
    }
}
