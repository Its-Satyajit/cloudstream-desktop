package com.example.cloudstream.desktop.plugins.dex

import java.io.File
import java.util.concurrent.TimeUnit

interface Dex2JvmConverter {
    val id: String
    val version: String
    fun convert(request: DexConversionRequest): DexConversionResult
}

/** Runs an external dex2jvm command. Not a Gradle/build dependency. */
class Dex2JvmToolRunner(
    override val id: String = "dex2jvm",
    override val version: String = "unknown",
) : Dex2JvmConverter {

    override fun convert(request: DexConversionRequest): DexConversionResult {
        val source = request.sourceCs3
        require(source.isFile) { "Source does not exist: ${source.absolutePath}" }
        require(request.converterCommand.isNotEmpty()) { "Converter command is empty" }
        require(request.timeoutSeconds > 0) { "timeoutSeconds must be > 0" }

        val outDir = request.outputJar.parentFile ?: error("Output jar has no parent: ${request.outputJar}")
        outDir.mkdirs()
        val tmpOut = File(outDir, request.outputJar.nameWithoutExtension + ".tmp.${System.nanoTime()}.jar")
        val work = File(outDir, ".dex2jvm-work-${System.nanoTime()}").apply { mkdirs() }

        val cmd = request.converterCommand + listOf(source.absolutePath, tmpOut.absolutePath)
        val started = System.currentTimeMillis()
        try {
            val proc = try {
                ProcessBuilder(cmd)
                    .directory(work)
                    .redirectErrorStream(true)
                    .start()
            } catch (e: Exception) {
                throw DexConversionException("Failed to start converter command: ${cmd.first()} (${e.message})", e)
            }
            val outputBuf = StringBuilder()
            val readerThread = Thread {
                runCatching { proc.inputStream.bufferedReader().forEachLine { if (outputBuf.length < 20000) outputBuf.appendLine(it) } }
            }.apply { isDaemon = true; start() }
            val finished = proc.waitFor(request.timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                runCatching { readerThread.join(1000) }
                throw DexConversionException("dex2jvm conversion timed out after ${request.timeoutSeconds}s")
            }
            runCatching { readerThread.join(2000) }
            val stdout = outputBuf.toString()
            val stderr = ""
            if (!finished) {
                proc.destroyForcibly()
                throw DexConversionException("dex2jvm conversion timed out after ${request.timeoutSeconds}s")
            }
            val code = proc.exitValue()
            val duration = System.currentTimeMillis() - started
            if (code != 0) {
                throw DexConversionException("dex2jvm failed (exit=$code). stderr=${stderr.take(2000)} stdout=${stdout.take(2000)}")
            }
            if (!tmpOut.isFile) {
                throw DexConversionException("dex2jvm reported success but output jar missing: ${tmpOut.absolutePath}")
            }
            val size = tmpOut.length()
            if (size <= 0L) throw DexConversionException("dex2jvm produced empty output jar")
            if (size > request.maxOutputBytes) throw DexConversionException("dex2jvm output too large: $size bytes (limit ${request.maxOutputBytes})")

            // basic jar sanity
            try {
                java.util.jar.JarFile(tmpOut).use { jar ->
                    val hasClass = jar.entries().asSequence().any { it.name.endsWith(".class") }
                    if (!hasClass) throw DexConversionException("dex2jvm output jar contains no .class entries")
                }
            } catch (e: DexConversionException) {
                throw e
            } catch (e: Exception) {
                throw DexConversionException("dex2jvm output is not a valid jar: ${e.message}", e)
            }

            val sourceSha = DexCompatibilityPreflight.sha256(source)
            val outputSha = DexCompatibilityPreflight.sha256(tmpOut)
            if (request.outputJar.exists() && !request.outputJar.delete()) {
                throw DexConversionException("Cannot replace existing output jar: ${request.outputJar.absolutePath}")
            }
            if (!tmpOut.renameTo(request.outputJar)) {
                tmpOut.copyTo(request.outputJar, overwrite = true)
                if (!tmpOut.delete()) tmpOut.deleteOnExit()
            }
            return DexConversionResult(
                sourceCs3 = source,
                outputJar = request.outputJar,
                converterId = request.converterId,
                converterVersion = request.converterVersion,
                sourceSha256 = sourceSha,
                outputSha256 = outputSha,
                stdout = stdout,
                stderr = stderr,
                durationMs = duration,
                cacheHit = false,
            )
        } finally {
            work.deleteRecursively()
            if (tmpOut.exists()) tmpOut.delete()
        }
    }
}
