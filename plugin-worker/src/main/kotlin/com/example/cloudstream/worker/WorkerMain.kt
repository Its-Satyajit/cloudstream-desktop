package com.example.cloudstream.worker

import com.example.cloudstream.desktop.plugins.dex.Dex2JvmToolRunner
import com.example.cloudstream.desktop.plugins.dex.DexCompatibilityPreflight
import com.example.cloudstream.desktop.plugins.dex.DexConversionRequest
import com.example.cloudstream.worker.runtime.JvmPluginLoader
import com.example.cloudstream.worker.runtime.LoadedPlugin
import com.example.cloudstream.worker.runtime.PluginLoadResult
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainAPI
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Minimal M3.3 worker process entry point.
 *
 * Protocol: length-prefixed JSON frames over stdin/stdout.
 * All diagnostic logs go to stderr. stdout is protocol-only.
 */

/**
 * Moves the protocol output to a dup'd fd and redirects fd 1 -> fd 2.
 * This prevents JVM/native code from corrupting the stdout IPC stream.
 * Falls back to original stdout when dup/dup2 is unavailable.
 */
private fun installProtocolStdout(): java.io.PrintStream {
    val originalOut = System.out
    return try {
        // Capture the stdout pipe before redirecting fd1.
        val protoOut = java.io.PrintStream(java.io.FileOutputStream("/proc/self/fd/1"), true, Charsets.UTF_8)
        val linker = java.lang.foreign.Linker.nativeLinker()
        val dup2 = linker.downcallHandle(
            linker.defaultLookup().find("dup2").get(),
            java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.JAVA_INT, java.lang.foreign.ValueLayout.JAVA_INT)
        )
        val r = (dup2.invokeWithArguments(2, 1) as Int) // fd1 -> fd2
        if (r < 0) {
            runCatching { protoOut.close() }
            return originalOut
        }
        protoOut
    } catch (t: Throwable) {
        try { System.err.println("worker: installProtocolStdout failed: ${t.message}") } catch (_: Throwable) {}
        originalOut
    }
}
data class WorkerDexConfig(
    val enabled: Boolean = false,
    val converterCommand: List<String> = emptyList(),
    val converterVersion: String = "unknown",
    val workDir: File? = null,
)

private fun argValue(args: Array<String>, name: String): String? {
    val list = args.toList()
    val idx = list.indexOf(name)
    if (idx >= 0 && idx + 1 < list.size) {
        val v = list[idx + 1]
        if (!v.startsWith("--")) return v
    }
    return list.firstOrNull { it.startsWith("$name=") }?.substringAfter("=")
}

private fun startRestrictedProxyBridge(proxySocket: File): Int {
    require(proxySocket.exists()) { "restricted proxy socket missing: $proxySocket" }
    val server = java.net.ServerSocket()
    server.bind(java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0))
    val port = server.localPort
    val t = Thread({
        while (!server.isClosed) {
            val client = try { server.accept() } catch (_: Throwable) { break }
            Thread({
                try {
                    client.use { c ->
                        val addr = java.net.UnixDomainSocketAddress.of(proxySocket.toPath())
                        java.nio.channels.SocketChannel.open(addr).use { up ->
                            val cIn = c.getInputStream()
                            val cOut = c.getOutputStream()
                            val upIn = java.nio.channels.Channels.newInputStream(up)
                            val upOut = java.nio.channels.Channels.newOutputStream(up)
                            fun cp(inp: java.io.InputStream, out: java.io.OutputStream) {
                                val buf = ByteArray(16 * 1024)
                                while (true) {
                                    val n = inp.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    out.flush()
                                }
                            }
                            val t2 = Thread({
                                try { cp(cIn, upOut) } catch (_: Throwable) {} finally { runCatching { up.shutdownOutput() } }
                            }, "cs-proxy-bridge-c2u")
                            t2.isDaemon = true
                            t2.start()
                            try { cp(upIn, cOut) } catch (_: Throwable) {} finally { runCatching { c.shutdownOutput() } }
                            runCatching { t2.join(2000) }
                        }
                    }
                } catch (_: Throwable) { }
            }, "cs-proxy-bridge-client").apply { isDaemon = true }.start()
        }
    }, "cs-proxy-bridge")
    t.isDaemon = true
    t.start()
    return port
}

internal object WorkerNewPipe {
    private val initialized = AtomicBoolean(false)
    @Volatile private var initError: String? = null

    fun ensureInitialized(proxyPort: Int?): String? {
        if (initialized.get()) return initError
        synchronized(this) {
            if (initialized.get()) return initError
            // Never silently replace an existing downloader.
            val existing = runCatching { NewPipe.getDownloader() }.getOrNull()
            if (existing != null) {
                initialized.set(true)
                initError = null
                return null
            }
            return try {
                val downloader = RestrictedProxyNewPipeDownloader(proxyPort)
                NewPipe.init(downloader, Localization.DEFAULT, ContentCountry.DEFAULT)
                val installed = runCatching { NewPipe.getDownloader() }.getOrNull()
                    ?: error("NewPipe downloader is null after init")
                if (installed !is RestrictedProxyNewPipeDownloader) {
                    error("Unexpected NewPipe downloader type: ${installed::class.java.name}")
                }
                initialized.set(true)
                initError = null
                null
            } catch (t: Throwable) {
                val msg = WorkerErrorDiagnostics.redact(t.message ?: t::class.java.simpleName)
                initError = msg
                initialized.set(true) // mark attempted; do not silently retry/replace
                msg
            }
        }
    }

    fun isInitialized(): Boolean = initialized.get() && initError == null
    fun initializationError(): String? = initError
}

/** Downloader that routes only via the worker's localhost restricted proxy bridge (when configured).
 *  No direct socket/proxy bypass; proxy enforces allowlist/SSRF rules. */
internal class RestrictedProxyNewPipeDownloader(private val proxyPort: Int?) : Downloader() {
    private val client: HttpClient? = if (proxyPort != null) {
        HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10))
            .proxy(ProxySelector.of(java.net.InetSocketAddress("127.0.0.1", proxyPort)))
            .build()
    } else null

    override fun execute(request: Request): Response {
        val method = (request.httpMethod() ?: "GET").uppercase()
        val url = request.url() ?: throw IOException("Missing request URL")
        val headers = request.headers() ?: emptyMap()
        val bodyBytes = request.dataToSend()
        // Fail closed: no unrestricted egress. Without restricted proxy, requests are denied explicitly.
        if (proxyPort == null || client == null) {
            throw IOException("Network disabled: restricted proxy not configured (direct egress denied)")
        }
        val rb = HttpRequest.newBuilder(URI(url))
            .timeout(Duration.ofSeconds(30))
        // Headers
        val filtered = linkedMapOf<String, MutableList<String>>()
        headers.forEach { (k, vs) ->
            val name = k ?: return@forEach
            if (name.equals("User-Agent", true) || name.equals("Content-Length", true) || name.equals("Host", true)) return@forEach
            vs.forEach { v -> if (v != null) filtered.getOrPut(name) { mutableListOf() }.add(v) }
        }
        filtered.forEach { (k, vs) -> vs.forEach { v -> runCatching { rb.header(k, v) } } }
        rb.header("User-Agent", USER_AGENT)
        val bodyPublisher = if (bodyBytes != null) HttpRequest.BodyPublishers.ofByteArray(bodyBytes) else HttpRequest.BodyPublishers.noBody()
        rb.method(method, bodyPublisher)
        val httpReq = rb.build()
        try {
            val resp = client.send(httpReq, HttpResponse.BodyHandlers.ofString())
            val code = resp.statusCode()
            if (code == 429) {
                throw IOException("HTTP 429 reCaptcha challenge requested")
            }
            val respHeaders = linkedMapOf<String, MutableList<String>>()
            resp.headers().map().forEach { (k, vs) ->
                if (k != null) respHeaders[k] = vs?.toMutableList() ?: mutableListOf()
            }
            val latestUrl = resp.uri()?.toString() ?: url
            return Response(code, "", respHeaders, resp.body() ?: "", latestUrl)
        } catch (e: IOException) {
            throw e
            throw e
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Interrupted", e)
        } catch (e: RuntimeException) {
            // fail closed with explicit error (no silent empty)
            throw IOException("Request failed: ${WorkerErrorDiagnostics.redact(e.message ?: e::class.java.simpleName)}", e)
        }
    }

    companion object {
        private const val USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}

internal object WorkerErrorDiagnostics {
    private val secretPatterns = listOf(
        Regex("(?i)(authorization|proxy-authorization)\\s*[:=]\\s*(?:bearer\\s+)?[^\\s,;]+"),
        Regex("(?i)(cookie|set-cookie)\\s*[:=]\\s*[^\\r\\n;]+"),
        Regex("(?i)(token|sig|signature|key|access_token|refresh_token|password|secret)=([^&\\s]+)"),
        Regex("(?i)https?://[^\\s]+")
    )

    fun redact(message: String, maxLen: Int = 500): String {
        var s = message
        secretPatterns.forEach { r ->
            s = when {
                r.pattern.contains("https?") -> s.replace(r) { m -> redactUrl(m.value) }
                r.pattern.contains("token|sig") -> s.replace(r) { m -> m.groupValues[1] + "=<redacted>" }
                else -> s.replace(r) { m -> m.groupValues[1] + ": <redacted>" }
            }
        }
        s = s.replace(Regex("[\r\n\t]+"), " ").trim()
        if (s.length > maxLen) s = s.take(maxLen) + "…"
        return s
    }

    fun redactUrl(url: String): String {
        return runCatching {
            val u = URI(url)
            val scheme = u.scheme ?: "url"
            val host = u.host ?: "<redacted-host>"
            val port = if (u.port > 0 && u.port != 80 && u.port != 443) ":${u.port}" else ""
            // Do not expose path/query/fragment (may contain signed tokens).
            "$scheme://$host$port/<redacted>"
        }.getOrElse { "<redacted-url>" }
    }

    fun causeChain(t: Throwable, maxDepth: Int = 6): List<WorkerErrorCause> {
        val out = mutableListOf<WorkerErrorCause>()
        val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
        var cur: Throwable? = t
        var depth = 0
        while (cur != null && depth < maxDepth && seen.add(cur)) {
            out += WorkerErrorCause(
                type = cur::class.java.name,
                message = redact(cur.message ?: cur::class.java.simpleName)
            )
            cur = cur.cause
            depth++
        }
        if (cur != null) {
            out += WorkerErrorCause(type = "cycle_or_depth_limited", message = "cause chain truncated")
        }
        return out
    }

    fun codeFor(t: Throwable): String = when {
        t is IOException && (t.message?.contains("429") == true || t.message?.contains("reCaptcha", true) == true) -> "UPSTREAM_CHALLENGE"
        t is IOException -> "IO_FAILURE"
        t is IllegalArgumentException -> "INVALID_ARGUMENT"
        t is SecurityException -> "SECURITY_DENIED"
        else -> "UNEXPECTED_FAILURE"
    }
}

fun main(args: Array<String>) {
    // Reserve real stdout for protocol frames only. Redirect System.out to stderr so
    // plugin/library println() calls cannot corrupt the IPC stream.
    // Also dup fd1 to a dedicated protocol fd and point fd1->fd2 so JVM/native writes
    // to stdout cannot corrupt the framed IPC stream (M3.3i).
    val protocolOut = installProtocolStdout()
    runCatching { System.setOut(java.io.PrintStream(System.err, true, Charsets.UTF_8)) }

    val fixtureRoot2 = argValue(args, "--fixture-root")?.let { File(it) }
    val dexEnabled = args.contains("--dex-enabled") || argValue(args, "--dex-enabled") == "true"
    val dexCmd = argValue(args, "--dex-converter-cmd")?.trim()?.takeIf { it.isNotEmpty() }?.split(Regex("\\s+")).orEmpty()
    val dexVersion = argValue(args, "--dex-converter-version") ?: "unknown"
    val dexWorkDir = argValue(args, "--dex-work-dir")?.let { File(it) }
    val proxySocket = argValue(args, "--restricted-proxy-socket")?.let { File(it) }
    var proxyPort: Int? = null
    if (proxySocket != null) {
        proxyPort = startRestrictedProxyBridge(proxySocket)
        System.setProperty("http.proxyHost", "127.0.0.1")
        System.setProperty("http.proxyPort", proxyPort.toString())
        System.setProperty("https.proxyHost", "127.0.0.1")
        System.setProperty("https.proxyPort", proxyPort.toString())
        // Avoid localhost bypass for proxy.
        System.setProperty("http.nonProxyHosts", "")
    }
    val newPipeInitError = WorkerNewPipe.ensureInitialized(proxyPort)
    if (newPipeInitError != null) {
        // Fail closed for NewPipe usage: init error recorded; downloader absent/unusable.
        // Worker stays up so non-NewPipe operations still report normally; NewPipe calls fail explicitly.
        System.err.println("worker: NewPipe init failed (fail-closed, NewPipe unavailable): $newPipeInitError")
    } else {
        System.err.println("worker: NewPipe initialized (restrictedProxy=${proxyPort != null}, directEgress=${proxyPort == null})")
    }

    val app = WorkerApp(
        input = System.`in`,
        output = protocolOut,
        err = System.err,
        json = WorkerJson.instance,
        fixtureRoot = fixtureRoot2,
        dexConfig = WorkerDexConfig(enabled = dexEnabled, converterCommand = dexCmd, converterVersion = dexVersion, workDir = dexWorkDir),
    )
    val code = app.run()
    if (code != 0) kotlin.system.exitProcess(code)
}

object WorkerJson {
    val instance: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
        classDiscriminator = "kind"
    }
}

enum class WorkerState { NOT_STARTED, STARTING, RUNNING, STOPPING, TERMINATED, FAILED }

class WorkerApp(
    private val input: InputStream,
    private val output: OutputStream,
    private val err: Appendable = System.err,
    private val json: Json = WorkerJson.instance,
    private val framing: WorkerFraming = WorkerFraming(json),
    /** When non-null, LOAD_EXTENSION is allowed only for regular files under this canonical root. Test harness only. */
    private val fixtureRoot: File? = null,
    private val loader: JvmPluginLoader = JvmPluginLoader(json = Json { ignoreUnknownKeys = true }),
    private val dexConfig: WorkerDexConfig = WorkerDexConfig(),
) {
    private val stateRef = AtomicReference(WorkerState.NOT_STARTED)
    private val loadedPlugins = mutableListOf<LoadedPlugin>()
    private val providersByName = linkedMapOf<String, MainAPI>()

    val state: WorkerState get() = stateRef.get()

    fun run(): Int {
        if (!stateRef.compareAndSet(WorkerState.NOT_STARTED, WorkerState.STARTING)) {
            return 2
        }
        runCatching {
            val args = java.lang.management.ManagementFactory.getRuntimeMXBean().inputArguments
            log("worker: jvmArgs=$args")
        }
        try {
            // Expect HELLO as the first frame.
            val hello = readFrameOrNull() ?: run {
                log("worker: no HELLO received (EOF)")
                stateRef.set(WorkerState.FAILED)
                return 2
            }
            val helloResponse = handleHello(hello)
            writeFrame(helloResponse)
            if (helloResponse.type == WorkerMessageType.ERROR) {
                stateRef.set(WorkerState.FAILED)
                return 2
            }
            stateRef.set(WorkerState.RUNNING)

            while (true) {
                val frame = try {
                    readFrameOrNull()
                } catch (t: Throwable) {
                    log("worker: framing/read error: ${t.message}")
                    val code = if (t.message?.contains("Unsupported protocol version") == true) "INCOMPATIBLE_PROTOCOL" else "MALFORMED_REQUEST"
                    // Try to emit a fatal error; stream may be desynced so exit afterward.
                    runCatching {
                        writeFrame(errorFrame(null, code, "Frame read error: ${t.message}", fatal = true, operation = "read_frame", cause = t))
                    }
                    stateRef.set(WorkerState.FAILED)
                    return 2
                } ?: run {
                    log("worker: stdin closed")
                    cleanupLoadedPlugins("stdin-closed")
                    stateRef.set(WorkerState.TERMINATED)
                    return 0
                }

                val response = handleFrame(frame)
                writeFrame(response)
                if (response.type == WorkerMessageType.SHUTDOWN_OK) {
                    cleanupLoadedPlugins("shutdown")
                    stateRef.set(WorkerState.TERMINATED)
                    return 0
                }
                if (response.type == WorkerMessageType.ERROR && response.payload?.let { isFatal(it) } == true) {
                    cleanupLoadedPlugins("fatal-error")
                    stateRef.set(WorkerState.FAILED)
                    return 2
                }
            }
        } catch (t: Throwable) {
            log("worker: fatal: ${t.message}")
            runCatching { cleanupLoadedPlugins("fatal") }
            stateRef.set(WorkerState.FAILED)
            return 1
        }
    }

    private fun handleHello(frame: WorkerFrame): WorkerFrame {
        if (frame.type != WorkerMessageType.HELLO) {
            return errorFrame(frame.requestId, "PROTOCOL_ERROR", "Expected HELLO as first frame, got ${frame.type}", fatal = true)
        }
        // Version is already validated by WorkerFraming.decode; be explicit anyway.
        if (frame.protocolVersion != WorkerProtocol.VERSION) {
            return errorFrame(frame.requestId, "INCOMPATIBLE_PROTOCOL", "Unsupported protocol version ${frame.protocolVersion}", fatal = true)
        }
        val helloPayload = HelloPayload(workerVersion = "m3.3b-dev", pid = ProcessHandle.current().pid())
        return WorkerFrame(
            requestId = frame.requestId,
            type = WorkerMessageType.HELLO_OK,
            payload = json.encodeToJsonElement(helloPayload)
        )
    }

    private fun handleFrame(frame: WorkerFrame): WorkerFrame {
        if (frame.protocolVersion != WorkerProtocol.VERSION) {
            return errorFrame(frame.requestId, "INCOMPATIBLE_PROTOCOL", "Unsupported protocol version ${frame.protocolVersion}", fatal = true)
        }
        return when (frame.type) {
            WorkerMessageType.HELLO -> errorFrame(frame.requestId, "PROTOCOL_ERROR", "HELLO already completed", fatal = false)
            WorkerMessageType.SHUTDOWN -> {
                stateRef.set(WorkerState.STOPPING)
                WorkerFrame(requestId = frame.requestId, type = WorkerMessageType.SHUTDOWN_OK, payload = null)
            }
            WorkerMessageType.LOAD_EXTENSION -> handleLoadExtension(frame)
            WorkerMessageType.LIST_PROVIDERS -> handleListProviders(frame)
            WorkerMessageType.SEARCH -> handleSearch(frame)
            WorkerMessageType.LOAD_DETAILS -> handleLoadDetails(frame)
            WorkerMessageType.LOAD_LINKS -> handleLoadLinks(frame)
            WorkerMessageType.GET_MAIN_PAGE -> {
                errorFrame(frame.requestId, "NOT_IMPLEMENTED", "GET_MAIN_PAGE is not implemented in M4 worker", fatal = false)
            }
            WorkerMessageType.CANCEL -> {
                // Synchronous one-in-flight model: cannot cancel an operation mid-execution.
                errorFrame(frame.requestId, "NOT_IMPLEMENTED", "CANCEL is not supported in M3.3b synchronous worker model", fatal = false)
            }
            WorkerMessageType.HELLO_OK,
            WorkerMessageType.EXTENSION_LOADED,
            WorkerMessageType.PROVIDERS,
            WorkerMessageType.SEARCH_RESULTS,
            WorkerMessageType.MAIN_PAGE_RESULT,
            WorkerMessageType.DETAILS_RESULT,
            WorkerMessageType.LINKS_RESULT,
            WorkerMessageType.SHUTDOWN_OK,
            WorkerMessageType.ERROR -> {
                errorFrame(frame.requestId, "INVALID_REQUEST", "Unexpected request type from host: ${frame.type}", fatal = false)
            }
        }
    }

    private fun handleLoadExtension(frame: WorkerFrame): WorkerFrame {
        val payload = decodePayload<LoadExtensionPayload>(frame) ?: return errorFrame(frame.requestId, "INVALID_REQUEST", "LOAD_EXTENSION payload missing/invalid", false)
        val root = fixtureRoot
            ?: return errorFrame(frame.requestId, "EXTENSION_LOAD_DISABLED", "Plugin loading is disabled (no fixture root configured)", false)

        val artifact = try {
            validateArtifactPath(payload.pluginPath, root)
        } catch (t: IllegalArgumentException) {
            log("worker: rejected artifact path: ${t.message}")
            return errorFrame(frame.requestId, "INVALID_ARTIFACT", t.message ?: "Invalid artifact", false)
        }

        val started = System.currentTimeMillis()
        log("worker: loading fixture artifact=${artifact.name} sha256=${sha256Hex(artifact)} pid=${ProcessHandle.current().pid()}")

        val ext = artifact.extension.lowercase()
        val toLoad: File = if (ext == "cs3" || ext == "zip") {
            if (!dexConfig.enabled) {
                return errorFrame(frame.requestId, "UNSUPPORTED_ARTIFACT_FORMAT", "DEX .cs3 loading is disabled (experimental opt-in required)", false)
            }
            if (dexConfig.converterCommand.isEmpty()) {
                return errorFrame(frame.requestId, "DEX_CONVERTER_NOT_CONFIGURED", "DEX converter command is not configured", false)
            }
            val preflight = try {
                DexCompatibilityPreflight().inspect(artifact)
            } catch (t: Throwable) {
                log("worker: dex preflight failed: ${t.message}")
                return errorFrame(frame.requestId, "DEX_PREFLIGHT_REJECTED", "Preflight failed: ${t.message}", false, operation = "dex_preflight", cause = t)
            }
            if (!preflight.accepted) {
                val reason = preflight.reasons.joinToString("; ") { "${it.code}: ${it.message}" }
                return errorFrame(frame.requestId, "DEX_PREFLIGHT_REJECTED", reason, false)
            }
            // Default to writable temp area (sandbox mounts /sandbox-tmp as TMPDIR). Never default to staging root (may be ro).
            val workBase = (dexConfig.workDir ?: File(System.getProperty("java.io.tmpdir"), "cs-dex2jvm")).canonicalFile
            workBase.mkdirs()
            val convDir = File(workBase, (preflight.sourceSha256 ?: sha256Hex(artifact)).take(12)).apply { mkdirs() }
            val outJar = File(convDir, artifact.nameWithoutExtension + ".jar")
            val sidecar = File(convDir, artifact.name)
            runCatching { if (!sidecar.exists()) artifact.copyTo(sidecar, overwrite = false) }
            try {
                val conv = Dex2JvmToolRunner(version = dexConfig.converterVersion).convert(
                    DexConversionRequest(
                        sourceCs3 = artifact,
                        outputJar = outJar,
                        converterCommand = dexConfig.converterCommand,
                        converterId = "dex2jvm",
                        converterVersion = dexConfig.converterVersion,
                        timeoutSeconds = 120,
                    )
                )
                log("worker: dex converted ${artifact.name} -> ${conv.outputJar.name} sha256=${conv.outputSha256} durationMs=${conv.durationMs}")
                conv.outputJar
            } catch (t: Throwable) {
                runCatching { outJar.delete() }
                log("worker: dex conversion failed: ${t.message}")
                return errorFrame(frame.requestId, "DEX_CONVERSION_FAILED", "DEX conversion failed: ${t.message}", false, operation = "dex_conversion", cause = t)
            }
        } else {
            artifact
        }

        val result = try {
            loader.loadJar(toLoad)
        } catch (t: Throwable) {
            log("worker: load exception: ${t.message}")
            return errorFrame(frame.requestId, "CLASS_LOADING_FAILURE", "Plugin load threw: ${t.message}", false, operation = "load_extension", cause = t)
        }

        return when (result) {
            is PluginLoadResult.Failure -> {
                log("worker: load failed class=${result.className} error=${result.error}")
                errorFrame(frame.requestId, "PLUGIN_LOAD_FAILURE", result.error, false, operation = "load_extension")
            }
            is PluginLoadResult.Success -> {
                val loaded = result.loaded
                loadedPlugins += loaded
                // Collect providers registered by this plugin (BasePlugin.registerMainAPI adds to APIHolder).
                val registered = APIHolder.allProviders.filter { it.sourcePlugin == loaded.plugin.filename }
                if (registered.isEmpty()) {
                    // Fallback: no sourcePlugin tagging match; don't guess.
                    log("worker: plugin loaded but no providers registered with sourcePlugin=${loaded.plugin.filename}")
                }
                registered.forEach { p -> providersByName[p.name] = p }
                val providerInfos = registered.map { p ->
                    ProviderInfo(name = p.name, mainUrl = p.mainUrl, lang = p.lang)
                }
                log("worker: loaded plugin class=${loaded.className} providers=${providerInfos.map { it.name }} durationMs=${System.currentTimeMillis() - started}")
                WorkerFrame(
                    requestId = frame.requestId,
                    type = WorkerMessageType.EXTENSION_LOADED,
                    payload = json.encodeToJsonElement(
                        ExtensionLoadedPayload(
                            pluginClassName = loaded.className,
                            manifestName = loaded.manifestName,
                            manifestVersion = loaded.manifestVersion,
                            providers = providerInfos
                        )
                    )
                )
            }
        }
    }

    private fun handleListProviders(frame: WorkerFrame): WorkerFrame {
        val infos = providersByName.values.map { p -> ProviderInfo(name = p.name, mainUrl = p.mainUrl, lang = p.lang) }
        return WorkerFrame(
            requestId = frame.requestId,
            type = WorkerMessageType.PROVIDERS,
            payload = json.encodeToJsonElement(ProvidersPayload(infos))
        )
    }

    private fun handleSearch(frame: WorkerFrame): WorkerFrame {
        val payload = decodePayload<SearchPayload>(frame) ?: return errorFrame(frame.requestId, "INVALID_REQUEST", "SEARCH payload missing/invalid", false)
        val provider = resolveProvider(payload.providerName)
            ?: return errorFrame(frame.requestId, "PROVIDER_NOT_FOUND", "Provider not found: ${payload.providerName}", false)

        val started = System.currentTimeMillis()
        return try {
            val items = runBlocking {
                val list = provider.search(payload.query, payload.page)
                list?.items.orEmpty()
            }
            val mapped = items.map { item ->
                SearchResultItem(
                    name = item.name,
                    url = item.url,
                    apiName = item.apiName,
                    type = item.type?.name
                )
            }
            log("worker: search provider=${provider.name} queryLen=${payload.query.length} page=${payload.page} results=${mapped.size} durationMs=${System.currentTimeMillis() - started} pid=${ProcessHandle.current().pid()}")
            WorkerFrame(
                requestId = frame.requestId,
                type = WorkerMessageType.SEARCH_RESULTS,
                payload = json.encodeToJsonElement(SearchResultsPayload(items = mapped))
            )
        } catch (t: Throwable) {
            log("worker: search failed provider=${provider.name}: ${t.message}")
            errorFrame(frame.requestId, "PROVIDER_OPERATION_FAILURE", "Search failed: ${t.message}", false, operation = "search", cause = t)
        }
    }

    private fun handleLoadDetails(frame: WorkerFrame): WorkerFrame {
        val payload = decodePayload<LoadDetailsPayload>(frame)
            ?: return errorFrame(frame.requestId, "INVALID_REQUEST", "LOAD_DETAILS payload missing/invalid", false)
        val provider = resolveProvider(payload.providerName)
            ?: return errorFrame(frame.requestId, "PROVIDER_NOT_FOUND", "Provider not found: ${payload.providerName}", false)
        return try {
            val detail = runBlocking { provider.load(payload.url) }
                ?: return errorFrame(frame.requestId, "NOT_FOUND", "No details for url=${payload.url}", false)
            val episodes: List<EpisodeResultItem> = when (detail) {
                is com.lagradost.cloudstream3.TvSeriesLoadResponse -> detail.episodes.map { ep: com.lagradost.cloudstream3.Episode ->
                    EpisodeResultItem(name = ep.name, season = ep.season, episode = ep.episode, data = ep.data)
                }
                is com.lagradost.cloudstream3.AnimeLoadResponse -> detail.episodes.values.flatten().map { ep: com.lagradost.cloudstream3.Episode ->
                    EpisodeResultItem(name = ep.name, season = ep.season, episode = ep.episode, data = ep.data)
                }
                else -> emptyList()
            }
            val dataUrl = when (detail) {
                is com.lagradost.cloudstream3.MovieLoadResponse -> detail.dataUrl
                is com.lagradost.cloudstream3.LiveStreamLoadResponse -> detail.dataUrl
                is com.lagradost.cloudstream3.TvSeriesLoadResponse -> null
                is com.lagradost.cloudstream3.AnimeLoadResponse -> null
                else -> null
            }
            log("worker: loadDetails provider=${provider.name} urlLen=${payload.url.length} episodes=${episodes.size} pid=${ProcessHandle.current().pid()}")
            WorkerFrame(
                requestId = frame.requestId,
                type = WorkerMessageType.DETAILS_RESULT,
                payload = json.encodeToJsonElement(
                    DetailsResultPayload(
                        name = detail.name,
                        url = detail.url,
                        plot = detail.plot,
                        year = detail.year,
                        type = detail.type.name,
                        dataUrl = dataUrl,
                        episodes = episodes
                    )
                )
            )
        } catch (t: Throwable) {
            log("worker: loadDetails failed provider=${provider.name}: ${t.message}")
            errorFrame(frame.requestId, "PROVIDER_OPERATION_FAILURE", "Load details failed: ${t.message}", false, operation = "load_details", cause = t)
        }
    }

    private fun handleLoadLinks(frame: WorkerFrame): WorkerFrame {
        val payload = decodePayload<LoadLinksPayload>(frame)
            ?: return errorFrame(frame.requestId, "INVALID_REQUEST", "LOAD_LINKS payload missing/invalid", false)
        val provider = resolveProvider(payload.providerName)
            ?: return errorFrame(frame.requestId, "PROVIDER_NOT_FOUND", "Provider not found: ${payload.providerName}", false)
        return try {
            val links = mutableListOf<LinkItem>()
            val executed = runBlocking {
                provider.loadLinks(
                    data = payload.data,
                    isCasting = false,
                    subtitleCallback = { _ -> },
                    callback = { link ->
                        links += LinkItem(
                            name = link.name,
                            url = link.url,
                            quality = link.quality,
                            referer = link.referer,
                            isM3u8 = link.isM3u8,
                            isDash = link.isDash,
                            headers = link.headers
                        )
                    }
                )
            }
            log("worker: loadLinks provider=${provider.name} links=${links.size} executed=$executed pid=${ProcessHandle.current().pid()}")
            WorkerFrame(
                requestId = frame.requestId,
                type = WorkerMessageType.LINKS_RESULT,
                payload = json.encodeToJsonElement(LinksResultPayload(links = links, executed = executed))
            )
        } catch (t: Throwable) {
            log("worker: loadLinks failed provider=${provider.name}: ${t.message}")
            errorFrame(frame.requestId, "PROVIDER_OPERATION_FAILURE", "Load links failed: ${t.message}", false, operation = "load_links", cause = t)
        }
    }

    private fun resolveProvider(name: String?): MainAPI? {
        if (name != null) return providersByName[name]
        return providersByName.values.firstOrNull()
    }

    private fun validateArtifactPath(path: String, root: File): File {
        val rootCanonical = root.canonicalFile
        val file = File(path)
        if (!file.isAbsolute) throw IllegalArgumentException("Artifact path must be absolute")
        val canonical = file.canonicalFile
        val rootPath = rootCanonical.path
        val filePath = canonical.path
        if (filePath != rootPath && !filePath.startsWith(rootPath + File.separator)) {
            throw IllegalArgumentException("Artifact path is outside allowed fixture root")
        }
        if (!canonical.exists() || !canonical.isFile) throw IllegalArgumentException("Artifact file does not exist: $filePath")
        // Reject symlink escapes: canonical path already resolved; also reject if original is symlink.
        if (isSymlink(file) || isSymlink(canonical)) throw IllegalArgumentException("Symlinked artifact paths are not allowed")
        val ext = canonical.extension.lowercase()
        val allowed = ext == "jar" || ((ext == "cs3" || ext == "zip") && dexConfig.enabled)
        if (!allowed) {
            if (ext == "cs3" || ext == "zip") throw IllegalArgumentException("DEX .cs3 artifacts require experimental opt-in (--dex-enabled)")
            throw IllegalArgumentException("Only .jar artifacts are allowed (or .cs3/.zip with --dex-enabled)")
        }
        val size = canonical.length()
        val max = 64L * 1024L * 1024L
        if (size <= 0L || size > max) throw IllegalArgumentException("Artifact size out of bounds: $size")
        return canonical
    }

    private fun isSymlink(file: File): Boolean {
        return runCatching {
            val p = file.toPath()
            java.nio.file.Files.isSymbolicLink(p)
        }.getOrDefault(false)
    }

    private fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun cleanupLoadedPlugins(reason: String) {
        if (loadedPlugins.isEmpty()) return
        log("worker: cleaning up ${loadedPlugins.size} loaded plugin(s) reason=$reason")
        loadedPlugins.asReversed().forEach { loaded ->
            val source = loaded.plugin.filename
            runCatching { loaded.close() }
            // Remove providers registered by this plugin from global holder to avoid leaks across tests/runs.
            if (source != null) {
                val toRemove = APIHolder.allProviders.filter { it.sourcePlugin == source }.toSet()
                toRemove.forEach { p ->
                    val keys = providersByName.entries.filter { it.value === p }.map { it.key }
                    keys.forEach { providersByName.remove(it) }
                }
                APIHolder.allProviders.removeAll(toRemove)
            }
        }
        loadedPlugins.clear()
    }

    private inline fun <reified T> decodePayload(frame: WorkerFrame): T? {
        val p = frame.payload ?: return null
        return runCatching { json.decodeFromJsonElement<T>(p) }.getOrNull()
    }

    private fun isFatal(payload: JsonElement): Boolean {
        return runCatching { json.decodeFromJsonElement<ErrorPayload>(payload).fatal }.getOrDefault(false)
    }

    private fun errorFrame(
        requestId: String?,
        code: String,
        message: String,
        fatal: Boolean,
        operation: String? = null,
        cause: Throwable? = null,
    ): WorkerFrame {
        val redacted = WorkerErrorDiagnostics.redact(message)
        val causes = cause?.let { WorkerErrorDiagnostics.causeChain(it) } ?: emptyList()
        val exClass = cause?.javaClass?.name
        return WorkerFrame(
            requestId = requestId,
            type = WorkerMessageType.ERROR,
            payload = json.encodeToJsonElement(
                ErrorPayload(
                    code = code,
                    message = redacted,
                    fatal = fatal,
                    operation = operation,
                    exceptionClass = exClass,
                    causes = causes,
                )
            )
        )
    }

    private fun readFrameOrNull(): WorkerFrame? = framing.read(input)

    private fun writeFrame(frame: WorkerFrame) {
        synchronized(output) {
            framing.write(output, frame)
        }
    }

    private fun log(message: String) {
        runCatching {
            err.append(message).append('\n')
            if (err is java.io.Flushable) (err as java.io.Flushable).flush()
        }
    }
}
