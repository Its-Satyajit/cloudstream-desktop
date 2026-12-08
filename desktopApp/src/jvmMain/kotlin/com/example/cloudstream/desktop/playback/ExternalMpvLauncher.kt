package com.example.cloudstream.desktop.playback

import java.io.Closeable
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Managed external mpv backend. Launches mpv as a separate process (no JNI).
 * Policy: a new Play request replaces the previous player process.
 * shortcut: external process only (no embedded rendering/IPC control); upgrade to embedded libmpv when JNI/runtime is packaged.
 */
class ExternalMpvLauncher(
    private val executable: String = resolveMpvExecutable(),
    private val processFactory: (List<String>) -> Process = { args -> ProcessBuilder(args).redirectErrorStream(true).start() },
) : PlaybackLauncher, Closeable {

    private val current = AtomicReference<Process?>(null)

    override fun launch(request: PlaybackLaunchRequest): PlaybackLaunchResult {
        val exe = File(executable)
        if (!exe.isFile || !exe.canExecute()) {
            return PlaybackLaunchResult(
                backend = request.backendHint(),
                source = request.source,
                message = "mpv not found or not executable: $executable",
                launched = false,
            )
        }

        val args = buildArgs(request)
        stopCurrent()

        val process = runCatching { processFactory(args) }.getOrElse { e ->
            return PlaybackLaunchResult(
                backend = request.backendHint(),
                source = request.source,
                message = "Failed to start mpv: ${e.message}",
                launched = false,
            )
        }

        current.set(process)
        drain(process)

        // Brief liveness check: catches immediate startup failures without claiming decode success.
        val exitedEarly = runCatching { process.waitFor(300, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (exitedEarly) {
            val code = runCatching { process.exitValue() }.getOrDefault(-1)
            current.compareAndSet(process, null)
            return PlaybackLaunchResult(
                backend = request.backendHint(),
                source = request.source,
                message = "mpv exited immediately (code $code)",
                launched = false,
            )
        }

        return PlaybackLaunchResult(
            backend = request.backendHint(),
            source = request.source,
            message = "Playback started in external mpv (${exe.name})",
            launched = true,
        )
    }

    internal fun buildArgs(request: PlaybackLaunchRequest): List<String> {
        val args = mutableListOf(
            executable,
            "--force-window=yes",
            "--title=${request.title}",
            "--no-terminal",
        )
        val referer = request.source.referer?.takeIf { it.isNotBlank() }
        if (referer != null) {
            // mpv expects header fields as "Name: Value".
            args += "--http-header-fields=Referer: $referer"
        }
        // URL last; passed as a separate arg (no shell).
        args += request.source.url
        return args
    }

    fun stopCurrent() {
        val proc = current.getAndSet(null) ?: return
        runCatching { proc.destroy() }
        val exited = runCatching { proc.waitFor(2, TimeUnit.SECONDS) }.getOrDefault(false)
        if (!exited) {
            runCatching { proc.destroyForcibly() }
            runCatching { proc.waitFor(2, TimeUnit.SECONDS) }
        }
    }

    fun hasRunningProcess(): Boolean = current.get()?.isAlive == true

    override fun close() {
        stopCurrent()
    }

    private fun drain(process: Process) {
        Thread({
            runCatching { process.inputStream.bufferedReader().use { it.forEachLine { _ -> } } }
        }, "mpv-drain").apply { isDaemon = true }.start()
    }

    companion object {
        fun resolveMpvExecutable(): String {
            val fromPath = System.getenv("PATH").orEmpty().split(File.pathSeparator)
                .map { File(it, "mpv") }
                .firstOrNull { it.isFile && it.canExecute() }
            return fromPath?.absolutePath ?: "/usr/bin/mpv"
        }
    }
}

private fun PlaybackLaunchRequest.backendHint(): com.example.cloudstream.platform.playback.PlaybackBackend {
    return com.example.cloudstream.platform.playback.MediaPlayerFactory.selectBackend(source.url)
}
