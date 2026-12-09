package com.example.cloudstream.desktop.worker

import com.example.cloudstream.worker.ErrorPayload
import com.example.cloudstream.worker.HelloPayload
import com.example.cloudstream.worker.WorkerFraming
import com.example.cloudstream.worker.WorkerFrame
import com.example.cloudstream.worker.WorkerJson
import com.example.cloudstream.worker.WorkerMessageType
import com.example.cloudstream.worker.WorkerProtocol
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import java.io.BufferedReader
import java.io.Closeable
import java.io.File
import java.io.InputStreamReader
import java.time.Duration
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference

enum class WorkerProcessState {
    NOT_STARTED,
    STARTING,
    RUNNING,
    STOPPING,
    TERMINATED,
    FAILED
}

data class WorkerIdentity(
    val pid: Long?,
    val workerVersion: String?,
    val protocolVersion: Int,
)

data class WorkerLaunchConfig(
    /** Explicit java executable. Defaults to the current JVM's java command. */
    val javaCommand: String = WorkerProcessManager.defaultJavaCommand(),
    val mainClass: String = "com.example.cloudstream.worker.WorkerMainKt",
    val classpath: List<String>,
    val jvmArgs: List<String> = emptyList(),
    val programArgs: List<String> = emptyList(),
    val env: Map<String, String> = emptyMap(),
    val workingDirectory: File? = null,
    val handshakeTimeout: Duration = Duration.ofSeconds(10),
    val shutdownTimeout: Duration = Duration.ofSeconds(3),
    val maxStderrLines: Int = 200,
    val executionMode: WorkerExecutionMode = WorkerExecutionMode.UNSANDBOXED_DEVELOPMENT_TEST,
    val sandboxLauncher: WorkerSandboxLauncher? = null,
    /** Staged artifact root to expose read-only inside sandbox (if any). */
    val sandboxStagingRoot: File? = null,
    /** Extra host binds for security validation tests (hostPath, writable). */
    val extraBinds: List<Pair<File, Boolean>> = emptyList(),
    /** Explicit network mode. Default keeps --unshare-net with no egress. */
    val networkMode: WorkerNetworkMode = WorkerNetworkMode.DISABLED,
    /** Host unix-socket path for restricted proxy (used only when networkMode=RESTRICTED_PUBLIC_PROXY). */
    val restrictedProxySocket: File? = null,
) {
    init {
        require(javaCommand.isNotBlank()) { "javaCommand must not be blank" }
        require(mainClass.isNotBlank()) { "mainClass must not be blank" }
        require(classpath.isNotEmpty()) { "classpath must not be empty" }
        require(handshakeTimeout.toMillis() > 0) { "handshakeTimeout must be positive" }
        require(shutdownTimeout.toMillis() > 0) { "shutdownTimeout must be positive" }
        require(maxStderrLines > 0) { "maxStderrLines must be positive" }
        if (networkMode == WorkerNetworkMode.RESTRICTED_PUBLIC_PROXY) {
            require(restrictedProxySocket != null) { "restrictedProxySocket required for RESTRICTED_PUBLIC_PROXY" }
        } else {
            require(restrictedProxySocket == null) { "restrictedProxySocket only valid for RESTRICTED_PUBLIC_PROXY" }
        }
    }
}

class WorkerProcessException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class WorkerProtocolException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

class WorkerCallException(
    val operation: String,
    val code: String,
    override val message: String,
    val fatal: Boolean = false,
    val exceptionClass: String? = null,
    val causes: List<com.example.cloudstream.worker.WorkerErrorCause> = emptyList(),
) : RuntimeException(buildString {
    append("$operation failed [$code]: $message")
    if (exceptionClass != null) append(" (cause=$exceptionClass)")
    if (causes.isNotEmpty()) append(" chain=" + causes.joinToString(" <- ") { it.type + ":" + it.message })
})

data class ProviderDescriptor(
    val name: String,
    val mainUrl: String?,
    val lang: String?,
)

data class ExtensionLoadedResult(
    val pluginClassName: String,
    val manifestName: String?,
    val manifestVersion: Int?,
    val providers: List<ProviderDescriptor>,
)

data class SearchResult(
    val name: String,
    val url: String,
    val apiName: String?,
    val type: String?,
)

data class EpisodeResult(
    val name: String?,
    val season: Int?,
    val episode: Int?,
    val data: String?,
)

data class DetailsResult(
    val name: String?,
    val url: String?,
    val plot: String?,
    val year: Int?,
    val type: String?,
    val dataUrl: String?,
    val episodes: List<EpisodeResult>,
)

data class LinkResult(
    val name: String?,
    val url: String,
    val quality: Int?,
    val referer: String?,
    val isM3u8: Boolean,
    val isDash: Boolean,
    val headers: Map<String, String>,
)

/**
 * Host-side process manager for the M3.3 plugin worker.
 *
 * Owns process launch/monitoring/termination. Not a security sandbox.
 */
class WorkerProcessManager(
    private val config: WorkerLaunchConfig,
    private val json: Json = WorkerJson.instance,
    private val framing: WorkerFraming = WorkerFraming(json),
) : Closeable {

    private val stateRef = AtomicReference(WorkerProcessState.NOT_STARTED)
    private val stderrLines: ArrayDeque<String> = ArrayDeque()
    private val stderrLock = Any()

    @Volatile
    private var process: Process? = null

    @Volatile
    private var stderrThread: Thread? = null

    @Volatile
    private var identity: WorkerIdentity? = null

    @Volatile
    private var sandboxPrepared: PreparedSandboxCommand? = null

    @Volatile
    var sandboxProfile: SandboxProfile? = null
        private set

    val state: WorkerProcessState get() = stateRef.get()
    val workerIdentity: WorkerIdentity? get() = identity
    /** Host OS PID of the launched worker process (may differ from sandbox-internal PID). */
    fun hostProcessPid(): Long? = process?.pid()

    fun scopeUnitName(): String? = sandboxPrepared?.scopeUnitName

    fun stderrSnapshot(): List<String> = synchronized(stderrLock) { stderrLines.toList() }

    @Synchronized
    fun start() {
        transition(WorkerProcessState.NOT_STARTED, WorkerProcessState.STARTING)
        try {
            val launcher = resolveLauncher()
            // shortcut: force JVM UL warnings to stderr so fd1 stays protocol-only (see M3.3i IPC corruption).
            val base = mutableListOf<String>()
            if (config.jvmArgs.none { it.startsWith("-Xlog") }) base += "-Xlog:all=warning:stderr"
            if (config.jvmArgs.none { it.startsWith("--enable-native-access") }) base += "--enable-native-access=ALL-UNNAMED"
            val effectiveJvmArgs = base + config.jvmArgs
            val prepared = launcher.prepare(
                javaCommand = config.javaCommand,
                jvmArgs = effectiveJvmArgs,
                classpath = config.classpath,
                mainClass = config.mainClass,
                programArgs = config.programArgs,
                stagingRoot = config.sandboxStagingRoot,
                extraBinds = config.extraBinds,
                restrictedProxySocket = config.restrictedProxySocket,
            )
            sandboxPrepared = prepared
            sandboxProfile = prepared.profile

            val pb = ProcessBuilder(prepared.command)
            // For sandboxed mode env/dir are controlled by launcher args; for unsandboxed keep config.
            if (config.executionMode == WorkerExecutionMode.UNSANDBOXED_DEVELOPMENT_TEST) {
                config.workingDirectory?.let { pb.directory(it) }
                if (config.env.isNotEmpty()) pb.environment().putAll(config.env)
            }
            pb.redirectErrorStream(false)

            val proc = pb.start()
            process = proc
            startStderrDrain(proc)

            // Handshake: send HELLO, expect HELLO_OK.
            sendFrame(
                WorkerFrame(
                    requestId = newRequestId("hello"),
                    type = WorkerMessageType.HELLO,
                    payload = json.encodeToJsonElement(HelloPayload(workerVersion = "host-m3.3a", pid = ProcessHandle.current().pid()))
                )
            )

            val helloOk = try {
                readFrameWithTimeout(config.handshakeTimeout)
            } catch (t: TimeoutException) {
                failAndTerminate("Handshake timeout after ${config.handshakeTimeout.toMillis()}ms", t)
                throw WorkerProcessException("Worker handshake timed out", t)
            } catch (t: Throwable) {
                failAndTerminate("Handshake failed: ${t.message}", t)
                throw WorkerProcessException("Worker handshake failed: ${t.message}", t)
            }

            validateHelloResponse(helloOk)
            val payload = helloOk.payload?.let {
                runCatching { json.decodeFromJsonElement<HelloPayload>(it) }.getOrNull()
            }
            identity = WorkerIdentity(
                pid = payload?.pid ?: proc.pid(),
                workerVersion = payload?.workerVersion,
                protocolVersion = helloOk.protocolVersion,
            )
            stateRef.set(WorkerProcessState.RUNNING)
        } catch (t: WorkerProcessException) {
            runCatching { failAndTerminate("Worker start failed: ${t.message}", t) }
            throw t
        } catch (t: Throwable) {
            failAndTerminate("Failed to start worker: ${t.message}", t)
            throw WorkerProcessException("Failed to start worker: ${t.message}", t)
        }
    }

    @Synchronized
    fun sendRequest(frame: WorkerFrame, timeout: Duration = Duration.ofSeconds(30)): WorkerFrame {
        ensureRunning()
        sendFrame(frame)
        return try {
            val response = readFrameWithTimeout(timeout)
            validateResponseProtocol(response)
            response
        } catch (t: TimeoutException) {
            failAndTerminate("Worker timed out waiting for response to ${frame.type}", t)
            throw WorkerProcessException("Worker timed out for ${frame.type}", t)
        } catch (t: Throwable) {
            if (stateRef.get() == WorkerProcessState.STOPPING) throw t
            failAndTerminate("Worker communication failed: ${t.message}", t)
            throw WorkerProcessException("Worker communication failed: ${t.message}", t)
        }
    }

    @Synchronized
    fun shutdown() {
        val current = stateRef.get()
        if (current == WorkerProcessState.TERMINATED || current == WorkerProcessState.NOT_STARTED) {
            stateRef.set(WorkerProcessState.TERMINATED)
            cleanupProcess()
            return
        }
        if (current == WorkerProcessState.FAILED) {
            cleanupProcess()
            return
        }
        stateRef.set(WorkerProcessState.STOPPING)
        val proc = process
        if (proc == null || !proc.isAlive) {
            stateRef.set(WorkerProcessState.TERMINATED)
            cleanupProcess()
            return
        }
        try {
            // Best-effort graceful shutdown request.
            runCatching {
                sendFrame(WorkerFrame(requestId = newRequestId("shutdown"), type = WorkerMessageType.SHUTDOWN))
                // Try to read SHUTDOWN_OK but don't require it if process exits cleanly.
                runCatching { readFrameWithTimeout(config.shutdownTimeout) }
            }
            if (!proc.waitFor(config.shutdownTimeout.toMillis(), TimeUnit.MILLISECONDS)) {
                proc.destroy()
                if (!proc.waitFor(2, TimeUnit.SECONDS)) {
                    proc.destroyForcibly()
                    proc.waitFor(2, TimeUnit.SECONDS)
                }
            }
        } finally {
            cleanupProcess()
            stateRef.set(WorkerProcessState.TERMINATED)
        }
    }

    fun isAlive(): Boolean = process?.isAlive == true

    @Synchronized
    fun loadExtension(artifactPath: String, requestTimeout: Duration = Duration.ofSeconds(30)): ExtensionLoadedResult {
        ensureRunning()
        val reqId = newRequestId("load")
        val response = sendRequest(
            WorkerFrame(
                requestId = reqId,
                type = WorkerMessageType.LOAD_EXTENSION,
                payload = json.encodeToJsonElement(com.example.cloudstream.worker.LoadExtensionPayload(pluginPath = artifactPath))
            ),
            timeout = requestTimeout
        )
        return when (response.type) {
            WorkerMessageType.EXTENSION_LOADED -> {
                val payload = response.payload?.let { json.decodeFromJsonElement<com.example.cloudstream.worker.ExtensionLoadedPayload>(it) }
                    ?: throw WorkerProtocolException("EXTENSION_LOADED missing payload")
                ExtensionLoadedResult(
                    pluginClassName = payload.pluginClassName,
                    manifestName = payload.manifestName,
                    manifestVersion = payload.manifestVersion,
                    providers = payload.providers.map { ProviderDescriptor(it.name, it.mainUrl, it.lang) }
                )
            }
            WorkerMessageType.ERROR -> throw workerError("loadExtension", response)
            else -> throw WorkerProtocolException("Unexpected response to LOAD_EXTENSION: ${response.type}")
        }
    }

    @Synchronized
    fun listProviders(requestTimeout: Duration = Duration.ofSeconds(10)): List<ProviderDescriptor> {
        ensureRunning()
        val response = sendRequest(
            WorkerFrame(requestId = newRequestId("providers"), type = WorkerMessageType.LIST_PROVIDERS),
            timeout = requestTimeout
        )
        return when (response.type) {
            WorkerMessageType.PROVIDERS -> {
                val payload = response.payload?.let { json.decodeFromJsonElement<com.example.cloudstream.worker.ProvidersPayload>(it) }
                    ?: throw WorkerProtocolException("PROVIDERS missing payload")
                payload.providers.map { ProviderDescriptor(it.name, it.mainUrl, it.lang) }
            }
            WorkerMessageType.ERROR -> throw workerError("listProviders", response)
            else -> throw WorkerProtocolException("Unexpected response to LIST_PROVIDERS: ${response.type}")
        }
    }

    @Synchronized
    fun search(query: String, providerName: String? = null, page: Int = 1, requestTimeout: Duration = Duration.ofSeconds(30)): List<SearchResult> {
        ensureRunning()
        val response = sendRequest(
            WorkerFrame(
                requestId = newRequestId("search"),
                type = WorkerMessageType.SEARCH,
                payload = json.encodeToJsonElement(com.example.cloudstream.worker.SearchPayload(query = query, providerName = providerName, page = page))
            ),
            timeout = requestTimeout
        )
        return when (response.type) {
            WorkerMessageType.SEARCH_RESULTS -> {
                val payload = response.payload?.let { json.decodeFromJsonElement<com.example.cloudstream.worker.SearchResultsPayload>(it) }
                    ?: throw WorkerProtocolException("SEARCH_RESULTS missing payload")
                payload.items.map { SearchResult(name = it.name, url = it.url, apiName = it.apiName, type = it.type) }
            }
            WorkerMessageType.ERROR -> throw workerError("search", response)
            else -> throw WorkerProtocolException("Unexpected response to SEARCH: ${response.type}")
        }
    }

    @Synchronized
    fun loadDetails(url: String, providerName: String? = null, requestTimeout: Duration = Duration.ofSeconds(30)): DetailsResult {
        ensureRunning()
        val response = sendRequest(
            WorkerFrame(
                requestId = newRequestId("details"),
                type = WorkerMessageType.LOAD_DETAILS,
                payload = json.encodeToJsonElement(com.example.cloudstream.worker.LoadDetailsPayload(providerName = providerName ?: "", url = url))
            ),
            timeout = requestTimeout
        )
        return when (response.type) {
            WorkerMessageType.DETAILS_RESULT -> {
                val p = response.payload?.let { json.decodeFromJsonElement<com.example.cloudstream.worker.DetailsResultPayload>(it) }
                    ?: throw WorkerProtocolException("DETAILS_RESULT missing payload")
                DetailsResult(
                    name = p.name, url = p.url, plot = p.plot, year = p.year, type = p.type, dataUrl = p.dataUrl,
                    episodes = p.episodes.map { EpisodeResult(it.name, it.season, it.episode, it.data) }
                )
            }
            WorkerMessageType.ERROR -> throw workerError("loadDetails", response)
            else -> throw WorkerProtocolException("Unexpected response to LOAD_DETAILS: ${response.type}")
        }
    }

    @Synchronized
    fun loadLinks(data: String, providerName: String? = null, requestTimeout: Duration = Duration.ofSeconds(45)): List<LinkResult> {
        ensureRunning()
        val response = sendRequest(
            WorkerFrame(
                requestId = newRequestId("links"),
                type = WorkerMessageType.LOAD_LINKS,
                payload = json.encodeToJsonElement(com.example.cloudstream.worker.LoadLinksPayload(providerName = providerName ?: "", data = data))
            ),
            timeout = requestTimeout
        )
        return when (response.type) {
            WorkerMessageType.LINKS_RESULT -> {
                val p = response.payload?.let { json.decodeFromJsonElement<com.example.cloudstream.worker.LinksResultPayload>(it) }
                    ?: throw WorkerProtocolException("LINKS_RESULT missing payload")
                p.links.map { LinkResult(it.name, it.url, it.quality, it.referer, it.isM3u8, it.isDash, it.headers) }
            }
            WorkerMessageType.ERROR -> throw workerError("loadLinks", response)
            else -> throw WorkerProtocolException("Unexpected response to LOAD_LINKS: ${response.type}")
        }
    }

    private fun workerError(operation: String, frame: WorkerFrame): WorkerCallException {
        val err = frame.payload?.let { runCatching { json.decodeFromJsonElement<ErrorPayload>(it) }.getOrNull() }
        return WorkerCallException(
            operation = err?.operation ?: operation,
            code = err?.code ?: "UNKNOWN_ERROR",
            message = err?.message ?: "Worker returned ERROR without payload",
            fatal = err?.fatal ?: false,
            exceptionClass = err?.exceptionClass,
            causes = err?.causes ?: emptyList(),
        )
    }

    override fun close() {
        runCatching { shutdown() }
    }

    private fun ensureRunning() {
        val s = stateRef.get()
        if (s != WorkerProcessState.RUNNING) {
            throw WorkerProcessException("Worker is not running (state=$s)")
        }
        val proc = process ?: throw WorkerProcessException("Worker process missing")
        if (!proc.isAlive) {
            stateRef.set(WorkerProcessState.FAILED)
            throw WorkerProcessException("Worker process exited unexpectedly (exit=${proc.exitValueSafe()})")
        }
    }

    private fun buildCommand(): List<String> {
        val cp = config.classpath.joinToString(File.pathSeparator)
        val cmd = mutableListOf<String>()
        cmd += config.javaCommand
        // shortcut: force JVM UL warnings to stderr so fd1 stays protocol-only (see M3.3i IPC corruption).
        if (config.jvmArgs.none { it.startsWith("-Xlog") }) {
            cmd += "-Xlog:all=warning:stderr"
        }
        cmd += config.jvmArgs
        cmd += listOf("-cp", cp, config.mainClass)
        cmd += config.programArgs
        return cmd
    }

    private fun resolveLauncher(): WorkerSandboxLauncher {
        val launcher = config.sandboxLauncher ?: when (config.executionMode) {
            WorkerExecutionMode.UNSANDBOXED_DEVELOPMENT_TEST -> UnsandboxedWorkerLauncher
            WorkerExecutionMode.LINUX_BUBBLEWRAP_SANDBOXED -> LinuxBubblewrapWorkerLauncher()
            WorkerExecutionMode.LINUX_BUBBLEWRAP_RESOURCE_LIMITED -> SystemdResourceLimitedLauncher()
            WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED -> LinuxLandlockWorkerLauncher()
        }
        // Fail closed: secure mode must not silently downgrade.
        if (config.executionMode == WorkerExecutionMode.LINUX_BUBBLEWRAP_SANDBOXED &&
            launcher.mode != WorkerExecutionMode.LINUX_BUBBLEWRAP_SANDBOXED
        ) {
            throw WorkerProcessException("Secure sandbox mode requested but launcher is ${launcher.mode}")
        }
        if (config.executionMode == WorkerExecutionMode.LINUX_BUBBLEWRAP_RESOURCE_LIMITED &&
            launcher.mode != WorkerExecutionMode.LINUX_BUBBLEWRAP_RESOURCE_LIMITED
        ) {
            throw WorkerProcessException("Resource-limited sandbox mode requested but launcher is ${launcher.mode}")
        }
        if (config.executionMode == WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED &&
            launcher.mode != WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED
        ) {
            throw WorkerProcessException("Landlock sandbox mode requested but launcher is ${launcher.mode}")
        }
        return launcher
    }

    private fun sendFrame(frame: WorkerFrame) {
        val proc = process ?: throw WorkerProcessException("Worker process not started")
        try {
            framing.write(proc.outputStream, frame)
        } catch (t: Throwable) {
            throw WorkerProcessException("Failed to write frame: ${t.message}", t)
        }
    }

    private fun readFrameWithTimeout(timeout: Duration): WorkerFrame {
        val proc = process ?: throw WorkerProcessException("Worker process not started")
        val future = CompletableFuture<WorkerFrame?>()
        val readerThread = Thread({
            try {
                future.complete(framing.read(proc.inputStream))
            } catch (t: Throwable) {
                future.completeExceptionally(t)
            }
        }, "worker-frame-reader")
        readerThread.isDaemon = true
        readerThread.start()
        try {
            val frame = future.get(timeout.toMillis(), TimeUnit.MILLISECONDS)
                ?: throw WorkerProcessException("Worker closed stdout (EOF)")
            return frame
        } catch (t: java.util.concurrent.ExecutionException) {
            val cause = t.cause ?: t
            if (cause is WorkerProcessException) throw cause
            throw WorkerProcessException("Failed to read frame: ${cause.message}", cause)
        } catch (t: TimeoutException) {
            // Interrupt reader thread best-effort; closing streams happens in cleanup/fail path.
            readerThread.interrupt()
            throw t
        }
    }

    private fun validateHelloResponse(frame: WorkerFrame) {
        validateResponseProtocol(frame)
        when (frame.type) {
            WorkerMessageType.HELLO_OK -> return
            WorkerMessageType.ERROR -> {
                val err = frame.payload?.let { runCatching { json.decodeFromJsonElement<ErrorPayload>(it) }.getOrNull() }
                throw WorkerProtocolException("Worker returned error during handshake: ${err?.code}: ${err?.message}")
            }
            else -> throw WorkerProtocolException("Expected HELLO_OK, got ${frame.type}")
        }
    }

    private fun validateResponseProtocol(frame: WorkerFrame) {
        if (frame.protocolVersion != WorkerProtocol.VERSION) {
            throw WorkerProtocolException("Incompatible worker protocol version: ${frame.protocolVersion} (expected ${WorkerProtocol.VERSION})")
        }
    }

    private fun startStderrDrain(proc: Process) {
        val t = Thread({
            try {
                BufferedReader(InputStreamReader(proc.errorStream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        synchronized(stderrLock) {
                            if (stderrLines.size >= config.maxStderrLines) {
                                stderrLines.removeFirst()
                            }
                            stderrLines.addLast(line)
                        }
                    }
                }
            } catch (_: Throwable) {
                // Best-effort drain; process exit/cleanup may close stream.
            }
        }, "worker-stderr-drain")
        t.isDaemon = true
        t.start()
        stderrThread = t
    }

    private fun failAndTerminate(reason: String, cause: Throwable?) {
        stateRef.set(WorkerProcessState.FAILED)
        val proc = process
        if (proc != null && proc.isAlive) {
            runCatching { proc.destroy() }
            if (!runCatching { proc.waitFor(1, TimeUnit.SECONDS) }.getOrDefault(true)) {
                runCatching { proc.destroyForcibly() }
                runCatching { proc.waitFor(1, TimeUnit.SECONDS) }
            }
        }
        cleanupProcess()
        // reason/cause retained by caller exception; stderr snapshot is available.
    }

    private fun cleanupProcess() {
        val proc = process
        runCatching { proc?.outputStream?.close() }
        runCatching { proc?.inputStream?.close() }
        runCatching { proc?.errorStream?.close() }
        if (proc != null && proc.isAlive) {
            runCatching { proc.destroy() }
            if (!runCatching { proc.waitFor(500, TimeUnit.MILLISECONDS) }.getOrDefault(true)) {
                runCatching { proc.destroyForcibly() }
                runCatching { proc.waitFor(1, TimeUnit.SECONDS) }
            }
        }
        runCatching { stderrThread?.join(500) }
        process = null
        val prepared = sandboxPrepared
        sandboxPrepared = null
        if (prepared != null) {
            val launcher = config.sandboxLauncher ?: when (config.executionMode) {
                WorkerExecutionMode.UNSANDBOXED_DEVELOPMENT_TEST -> UnsandboxedWorkerLauncher
                WorkerExecutionMode.LINUX_BUBBLEWRAP_SANDBOXED -> LinuxBubblewrapWorkerLauncher()
                WorkerExecutionMode.LINUX_BUBBLEWRAP_RESOURCE_LIMITED -> SystemdResourceLimitedLauncher()
                WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED -> LinuxLandlockWorkerLauncher()
            }
            runCatching { launcher.cleanup(prepared) }
        }
    }

    private fun transition(expected: WorkerProcessState, next: WorkerProcessState) {
        if (!stateRef.compareAndSet(expected, next)) {
            throw WorkerProcessException("Invalid worker state transition: expected=$expected actual=${stateRef.get()} next=$next")
        }
    }

    private fun newRequestId(prefix: String): String = "$prefix-${UUID.randomUUID()}"

    private fun Process.exitValueSafe(): Int? = runCatching { this.exitValue() }.getOrNull()

    companion object {
        fun defaultJavaCommand(): String {
            val fromHandle = ProcessHandle.current().info().command().orElse(null)
            if (!fromHandle.isNullOrBlank()) return fromHandle
            val javaHome = System.getProperty("java.home")
            if (!javaHome.isNullOrBlank()) {
                val bin = File(javaHome, "bin/java")
                if (bin.exists()) return bin.absolutePath
            }
            return "java"
        }
    }
}
