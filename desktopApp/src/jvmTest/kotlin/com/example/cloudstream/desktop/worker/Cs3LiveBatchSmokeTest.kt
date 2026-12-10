package com.example.cloudstream.desktop.worker

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.time.Duration

/**
 * Gated live S11 batch smoke: one .cs3 plugin through sandboxed worker + restricted proxy + pinned dex2jvm.
 * Not default CI. Requires Linux+bwrap+systemd-run, network, and pinned dex2jvm jar.
 *
 * Env:
 *  CS_LIVE_PROVIDER_TEST=1
 *  CS_DEX2JVM_JAR=/path/to/dex2jvm.jar (default /tmp/opencode/dex2jvm-6041373/build/dex2jvm.jar)
 *  CS_CS3_FILE=<local .cs3 path> (preferred; skips download)
 *  CS_CS3_URL=<artifact url> (used only when CS_CS3_FILE missing)
 *  CS_CS3_NAME=<display name> (default Bollyflix)
 *  CS_CS3_QUERY=<search query> (default "bahubali")
 *  CS_CS3_PROVIDER=<provider name> (optional; defaults to first registered)
 */
@EnabledIfEnvironmentVariable(named = "CS_LIVE_PROVIDER_TEST", matches = "1")
class Cs3LiveBatchSmokeTest {

    @Test
    fun `sandboxed worker loads cs3 and performs search`() {
        assumeLinux()
        val dexJar = File(System.getenv("CS_DEX2JVM_JAR") ?: "/tmp/opencode/dex2jvm-6041373/build/dex2jvm.jar")
        assumeTrue(dexJar.isFile, "pinned dex2jvm jar missing: ${dexJar.absolutePath}")

        val name = System.getenv("CS_CS3_NAME") ?: "Bollyflix"
        val local = System.getenv("CS_CS3_FILE")?.let(::File)
        val url = System.getenv("CS_CS3_URL") ?: "https://raw.githubusercontent.com/SaurabhKaperwan/CSX/builds/Bollyflix.cs3"
        val query = System.getenv("CS_CS3_QUERY") ?: "bahubali"

        val stagingRoot = Files.createTempDirectory("cs-s11-cs3-").toFile()
        val artifact = File(stagingRoot, "$name.cs3")
        if (local != null && local.isFile) {
            Files.copy(local.toPath(), artifact.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } else {
            download(url, artifact)
        }
        val sha = WorkerArtifactStager.sha256Hex(artifact)
        val size = artifact.length()
        assumeTrue(size > 0 && size <= 64L * 1024L * 1024L, "artifact size out of bounds: $size")
        // Redacted evidence line (no URL/token)
        System.err.println("S11_SMOKE artifact=$name sha256=$sha bytes=$size source=${if (local?.isFile == true) "local" else "download"}")

        val socket = Files.createTempDirectory("cs-s11-proxy-").resolve("proxy.sock")
        val proxy = RestrictedPublicHttpProxy(socket)
        proxy.start()
        try {
            val classpath = System.getProperty("java.class.path").split(File.pathSeparator).filter { it.isNotBlank() }
            val cmd = listOf("java", "-jar", dexJar.absolutePath).joinToString(" ")
            val config = WorkerLaunchConfig(
                classpath = classpath,
                programArgs = listOf(
                    "--fixture-root", stagingRoot.canonicalFile.absolutePath,
                    "--dex-enabled", "true",
                    "--dex-converter-cmd", cmd,
                    "--dex-converter-version", "6041373e6403cf4f742fd3198b8328c1bcc53b9b",
                    "--dex-work-dir", File(stagingRoot, "dexwork").apply { mkdirs() }.absolutePath,
                ),
                sandboxStagingRoot = stagingRoot.canonicalFile,
                handshakeTimeout = Duration.ofSeconds(20),
                shutdownTimeout = Duration.ofSeconds(5),
                executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_RESOURCE_LIMITED,
                sandboxLauncher = SystemdResourceLimitedLauncher(),
                networkMode = WorkerNetworkMode.RESTRICTED_PUBLIC_PROXY,
                restrictedProxySocket = proxy.socketFile(),
            )

            WorkerProcessManager(config).use { mgr ->
                mgr.start()
                val loaded = mgr.loadExtension(artifact.canonicalFile.absolutePath, requestTimeout = Duration.ofSeconds(120))
                System.err.println("S11_SMOKE loaded providers=${loaded.providers.map { it.name }}")
                assertTrue(loaded.providers.isNotEmpty(), "no providers registered")

                val wanted = System.getenv("CS_CS3_PROVIDER")?.takeIf { it.isNotBlank() }
                val providerName = wanted?.let { w -> loaded.providers.firstOrNull { it.name.equals(w, ignoreCase = true) }?.name ?: error("requested provider not found: $w; available=${loaded.providers.map { it.name }}") }
                    ?: loaded.providers.first().name
                val results = mgr.search(query, providerName = providerName, requestTimeout = Duration.ofSeconds(60))
                System.err.println("S11_SMOKE search provider=$providerName count=${results.size}")
                // Search may be empty due to site/network; do not fail hard on empty, but record.
                if (results.isNotEmpty()) {
                    val first = results.first()
                    val details = mgr.loadDetails(first.url, providerName = providerName, requestTimeout = Duration.ofSeconds(60))
                    val data = details.dataUrl ?: details.episodes.firstOrNull()?.data
                    System.err.println("S11_SMOKE details namePresent=${!details.name.isNullOrBlank()} hasData=${!data.isNullOrBlank()} episodes=${details.episodes.size}")
                    if (!data.isNullOrBlank()) {
                        val links = mgr.loadLinks(data, providerName = providerName, requestTimeout = Duration.ofSeconds(60))
                        System.err.println("S11_SMOKE links=${links.size}")
                    }
                }
                mgr.shutdown()
            }
        } finally {
            runCatching { proxy.close() }
            runCatching { stagingRoot.deleteRecursively() }
            runCatching { socket.parent?.toFile()?.deleteRecursively() }
        }
    }

    private fun assumeLinux() {
        assumeTrue(System.getProperty("os.name").lowercase().contains("linux"))
        assumeTrue(File("/usr/bin/bwrap").canExecute(), "bwrap missing")
        assumeTrue(File("/usr/bin/systemd-run").canExecute(), "systemd-run missing")
        val probe = ProcessBuilder(listOf("/usr/bin/systemd-run", "--user", "--quiet", "--collect", "--scope", "-p", "MemoryMax=64M", "-p", "TasksMax=20", "/usr/bin/true"))
            .redirectErrorStream(true).start()
        assumeTrue(probe.waitFor(10, java.util.concurrent.TimeUnit.SECONDS) && probe.exitValue() == 0, "systemd-run --user unavailable")
    }

    private fun download(url: String, dest: File) {
        val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(20)).build()
        val req = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(60)).GET().build()
        val res = client.send(req, HttpResponse.BodyHandlers.ofByteArray())
        if (res.statusCode() !in 200..299) error("download failed status=${res.statusCode()}")
        Files.write(dest.toPath(), res.body())
    }
}
