package com.example.cloudstream.desktop.playback

import java.io.BufferedReader
import java.io.Closeable
import java.io.File
import java.io.InputStreamReader
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * Managed external mpv backend. Launches mpv as a separate process (no JNI).
 * Policy: a new Play request replaces the previous player process.
 * shortcut: external process only (no embedded rendering/IPC control); upgrade to embedded libmpv when JNI/runtime is packaged.
 */
class ExternalMpvLauncher(
    private val executable: String = resolveMpvExecutable(),
    private val processFactory: (List<String>) -> Process = { args -> ProcessBuilder(args).redirectErrorStream(true).start() },
    private val ipcSocketFactory: () -> Path? = { runCatching { Files.createTempFile("cs-mpv-", ".sock") }.getOrNull() },
) : PlaybackLauncher, Closeable {

    data class PlaybackObservation(
        val processStarted: Boolean = false,
        val ipcSocket: String? = null,
        val ipcConnected: Boolean = false,
        val fileLoaded: Boolean = false,
        val playbackStarted: Boolean = false,
        val timePosSeconds: Double? = null,
        val videoTrackDetected: Boolean = false,
        val audioTrackDetected: Boolean = false,
        val width: Int? = null,
        val height: Int? = null,
        val errors: List<String> = emptyList(),
        val exitCode: Int? = null,
        val eofReason: String? = null,
        val diagnostics: List<String> = emptyList(),
    )

    private data class Session(
        val process: Process,
        val ipcSocket: Path?,
        @Volatile var observation: PlaybackObservation = PlaybackObservation(),
        @Volatile var ipcChannel: SocketChannel? = null,
        val diagnostics: MutableList<String> = ArrayList(),
    )

    private val current = AtomicReference<Session?>(null)

    fun lastObservation(): PlaybackObservation? = current.get()?.observation

    override fun launch(request: PlaybackLaunchRequest): PlaybackLaunchResult {
        val exe = File(executable)
        val looksLikePath = executable.contains(File.separatorChar) || executable.contains('/') || executable.startsWith(".")
        val mpvResolved = exe.absolutePath
        if (looksLikePath && (!exe.isFile || !exe.canExecute())) {
            return PlaybackLaunchResult(
                backend = request.backendHint(),
                source = request.source,
                message = "mpv not found or not executable at '$mpvResolved'. Install mpv or set CLOUDSTREAM_MPV_PATH to the mpv binary.",
                launched = false,
            )
        }

        val ipcSocket = ipcSocketFactory()?.also { runCatching { Files.deleteIfExists(it) } }
        val args = buildArgs(request, ipcSocket)
        stopCurrent()

        val process = runCatching { processFactory(args) }.getOrElse { e ->
            cleanupSocket(ipcSocket)
            return PlaybackLaunchResult(
                backend = request.backendHint(),
                source = request.source,
                message = "Failed to start mpv: ${e.message}",
                launched = false,
            )
        }

        val session = Session(process = process, ipcSocket = ipcSocket, observation = PlaybackObservation(processStarted = true, ipcSocket = ipcSocket?.toString()))
        current.set(session)
        drain(session)
        if (ipcSocket != null) startIpcObserver(session)

        // Brief liveness check: catches immediate startup failures without claiming decode success.
        val exitedEarly = runCatching { process.waitFor(300, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (exitedEarly) {
            val code = runCatching { process.exitValue() }.getOrDefault(-1)
            session.observation = session.observation.copy(exitCode = code, errors = (session.observation.errors + "mpv exited early code=$code").takeLast(10))
            current.compareAndSet(session, null)
            cleanupSocket(ipcSocket)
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

    internal fun buildArgs(request: PlaybackLaunchRequest, ipcSocket: Path? = null): List<String> {
        val args = mutableListOf(
            executable,
            "--force-window=yes",
            "--title=${request.title}",
            "--no-terminal",
            "--msg-level=all=info",
        )
        if (ipcSocket != null) {
            args += "--input-ipc-server=${ipcSocket}"
        }
        val headers = linkedMapOf<String, String>()
        request.source.referer?.takeIf { it.isNotBlank() }?.let { headers["Referer"] = it }
        for ((k, v) in request.source.headers) {
            val key = k.trim()
            val value = v.trim()
            if (key.isEmpty() || value.isEmpty()) continue
            if (key.any { it == '\r' || it == '\n' || it == ':' }) continue
            if (value.any { it == '\r' || it == '\n' }) continue
            headers[key] = value // source headers override duplicate referer key
        }
        for ((k, v) in headers) {
            // mpv expects header fields as "Name: Value". Repeat option per header to avoid comma splitting.
            args += "--http-header-fields=$k: $v"
        }
        // URL last; passed as a separate arg (no shell).
        args += request.source.url
        return args
    }

    fun waitForPlaybackEvidence(timeoutMs: Long = 10_000): PlaybackObservation {
        val session = current.get() ?: return PlaybackObservation()
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val code = runCatching { if (!session.process.isAlive) session.process.exitValue() else null }.getOrNull()
            if (code != null && session.observation.exitCode == null) {
                session.observation = session.observation.copy(exitCode = code)
            }
            val obs = session.observation
            val done = obs.exitCode != null || obs.eofReason != null || obs.errors.any { it.contains("exit", true) }
            if (obs.fileLoaded && obs.videoTrackDetected && obs.audioTrackDetected && obs.timePosSeconds != null) return obs
            if (done) return obs
            Thread.sleep(200)
        }
        val code = runCatching { if (!session.process.isAlive) session.process.exitValue() else null }.getOrNull()
        if (code != null && session.observation.exitCode == null) session.observation = session.observation.copy(exitCode = code)
        return session.observation
    }

    fun stopCurrent() {
        val session = current.getAndSet(null) ?: return
        stopSession(session)
    }

    fun hasRunningProcess(): Boolean = current.get()?.process?.isAlive == true

    override fun close() {
        stopCurrent()
    }

    private fun stopSession(session: Session) {
        runCatching { session.ipcChannel?.close() }
        val proc = session.process
        runCatching { proc.destroy() }
        val exited = runCatching { proc.waitFor(2, TimeUnit.SECONDS) }.getOrDefault(false)
        if (!exited) {
            runCatching { proc.destroyForcibly() }
            runCatching { proc.waitFor(2, TimeUnit.SECONDS) }
        }
        val code = runCatching { proc.exitValue() }.getOrNull()
        val diag = synchronized(session.diagnostics) { session.diagnostics.toList().takeLast(40) }
        session.observation = session.observation.copy(exitCode = session.observation.exitCode ?: code, diagnostics = if (diag.isNotEmpty()) diag else session.observation.diagnostics)
        cleanupSocket(session.ipcSocket)
    }

    private fun startIpcObserver(session: Session) {
        thread(name = "cs-mpv-ipc", isDaemon = true) {
            val socketPath = session.ipcSocket ?: return@thread
            val deadline = System.currentTimeMillis() + 5_000
            var channel: SocketChannel? = null
            while (System.currentTimeMillis() < deadline && session.process.isAlive && current.get() == session) {
                channel = runCatching {
                    SocketChannel.open(UnixDomainSocketAddress.of(socketPath))
                }.getOrNull()
                if (channel != null) break
                Thread.sleep(100)
            }
            val ch = channel ?: run {
                val err = if (session.process.isAlive) "ipc connect timeout" else "ipc connect failed (process exited)"
                session.observation = session.observation.copy(errors = (session.observation.errors + err).takeLast(10))
                return@thread
            }
            session.ipcChannel = ch
            session.observation = session.observation.copy(ipcConnected = true)
            runCatching {
                val send = { obj: String -> ch.write(java.nio.ByteBuffer.wrap((obj + "\n").toByteArray(StandardCharsets.UTF_8))) }
                send("""{"command":["observe_property",1,"time-pos"]}""")
                send("""{"command":["observe_property",2,"pause"]}""")
                send("""{"command":["observe_property",3,"eof-reason"]}""")
                send("""{"command":["observe_property",4,"path"]}""")
                send("""{"command":["get_property","track-list"]}""")
                send("""{"command":["get_property","video-format"]}""")
                send("""{"command":["get_property","audio-codec-name"]}""")
            }
            runCatching {
                BufferedReader(InputStreamReader(Channels.newInputStream(ch), StandardCharsets.UTF_8)).use { reader ->
                    while (current.get() == session) {
                        val line = reader.readLine() ?: break
                        handleIpcLine(session, line)
                    }
                }
            }
            val code = runCatching { if (!session.process.isAlive) session.process.exitValue() else null }.getOrNull()
            if (code != null) session.observation = session.observation.copy(exitCode = session.observation.exitCode ?: code)
        }
    }

    private fun handleIpcLine(session: Session, line: String) {
        // Tiny parser for known fields; avoids adding JSON dep in launcher.
        fun str(name: String): String? = Regex("\"$name\"\\s*:\\s*\"((?:\\\\.|[^\"])*)\"").find(line)?.groupValues?.get(1)
        fun num(name: String): Double? = Regex("\"$name\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?)").find(line)?.groupValues?.get(1)?.toDoubleOrNull()
        fun bool(name: String): Boolean? = Regex("\"$name\"\\s*:\\s*(true|false)").find(line)?.groupValues?.get(1)?.toBooleanStrictOrNull()
        val event = str("event")
        val name = str("name")
        val obs = session.observation
        var next = obs
        if (event == "file-loaded") next = next.copy(fileLoaded = true)
        if (event == "end-file") {
            val reason = str("reason")
            next = next.copy(eofReason = reason ?: next.eofReason)
        }
        if (name == "time-pos") {
            val t = num("data")
            if (t != null) next = next.copy(timePosSeconds = t, playbackStarted = true)
        }
        if (name == "eof-reason") {
            val r = str("data")
            if (!r.isNullOrBlank()) next = next.copy(eofReason = r)
        }
        if (line.contains("\"track-list\"") || line.contains("\"type\":\"video\"") || line.contains("\"type\":\"audio\"")) {
            val hasVideo = line.contains("\"type\":\"video\"") || obs.videoTrackDetected
            val hasAudio = line.contains("\"type\":\"audio\"") || obs.audioTrackDetected
            next = next.copy(videoTrackDetected = hasVideo, audioTrackDetected = hasAudio)
        }
        if (line.contains("\"width\"") && line.contains("\"height\"") && line.contains("\"type\":\"video\"")) {
            next = next.copy(videoTrackDetected = true, width = num("width")?.toInt() ?: next.width, height = num("height")?.toInt() ?: next.height)
        }
        if (event == "property-change" && name == "pause" && bool("data") == false) next = next.copy(playbackStarted = true)
        if (str("error") != null && str("error") != "success" && str("request_id") != null) {
            next = next.copy(errors = (next.errors + "ipc:${str("error")}").takeLast(10))
        }
        session.observation = next
    }

    private fun cleanupSocket(path: Path?) {
        if (path != null) runCatching { Files.deleteIfExists(path) }
    }

    private fun drain(session: Session) {
        // drain to avoid blocking if output is produced; keep bounded redacted diagnostics.
        thread(name = "cs-mpv-drain", isDaemon = true) {
            runCatching {
                session.process.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val redacted = redactDiagnostic(line)
                        if (redacted.isBlank()) return@forEach
                        synchronized(session.diagnostics) {
                            if (session.diagnostics.size < 200) session.diagnostics.add(redacted.take(500))
                        }
                    }
                }
            }
            session.observation = session.observation.copy(diagnostics = synchronized(session.diagnostics) { session.diagnostics.toList().takeLast(40) })
        }
    }

    internal fun redactDiagnostic(line: String): String {
        var out = line
        // redact common sensitive query params / tokens in URLs
        out = out.replace(Regex("(?i)([?&](?:sec|token|sig|signature|expires|hdnts|auth|key|cookie|authorization)=)[^&\\s]+"), "$1<redacted>")
        // redact header-like secrets if ever present
        out = out.replace(Regex("(?i)(authorization|cookie|set-cookie)\\s*:\\s*.+"), "$1: <redacted>")
        // redact long signed-looking url path/query remnants
        out = out.replace(Regex("https?://\\S+"), { m ->
            val u = m.value
            val q = u.indexOf('?')
            if (q < 0) u else u.substring(0, q) + "?<redacted>"
        })
        return out
    }

    companion object {
        fun resolveMpvExecutable(): String {
            val fromEnv = System.getenv("CLOUDSTREAM_MPV_PATH")?.trim()?.takeIf { it.isNotEmpty() }
            if (fromEnv != null) return fromEnv
            return "mpv"
        }
    }
}

private fun PlaybackLaunchRequest.backendHint(): com.example.cloudstream.platform.playback.PlaybackBackend {
    return com.example.cloudstream.platform.playback.MediaPlayerFactory.selectBackend(source.url)
}
