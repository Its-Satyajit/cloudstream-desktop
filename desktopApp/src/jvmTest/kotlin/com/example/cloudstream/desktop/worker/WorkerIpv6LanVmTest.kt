package com.example.cloudstream.desktop.worker

import com.example.cloudstream.desktop.worker.fixture.SandboxProbePlugin
import com.example.cloudstream.desktop.worker.fixture.SandboxProbeProvider
import org.junit.jupiter.api.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.io.File
import java.io.FileOutputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@Timeout(value = 120, unit = TimeUnit.SECONDS)
@EnabledIfEnvironmentVariable(named = "CS_VM_IPV6_LAN_TEST", matches = "1")
class WorkerIpv6LanVmTest {
    private val tempDirs = mutableListOf<File>()
    private lateinit var stagingRoot: File
    private lateinit var stagedArtifact: StagedArtifact
    private val managers = mutableListOf<WorkerProcessManager>()

    @BeforeEach
    fun setUp() {
        stagingRoot = Files.createTempDirectory("worker-ipv6-staging").toFile(); tempDirs += stagingRoot
        stagedArtifact = WorkerArtifactStager.stageJar(fixtureJar(), stagingRoot)
    }
    @AfterEach
    fun tearDown() { managers.forEach { runCatching { it.shutdown() } }; tempDirs.asReversed().forEach { runCatching { it.deleteRecursively() } } }

    private fun assumeLinux() { assumeTrue(System.getProperty("os.name").lowercase().contains("linux")) }

    private fun fixtureJar(): File {
        val jarFile = Files.createTempFile("ipv6-probe", ".jar").toFile(); tempDirs += jarFile
        java.util.jar.JarOutputStream(Files.newOutputStream(jarFile.toPath())).use { jos ->
            val manifest = """{"name":"FixturePlugin","pluginClassName":"com.example.cloudstream.desktop.worker.fixture.SandboxProbePlugin","version":1,"requiresResources":false}"""
            jos.putNextEntry(java.util.jar.JarEntry("manifest.json")); jos.write(manifest.toByteArray()); jos.closeEntry()
            for ((entry, clazz) in listOf(
                "com/example/cloudstream/desktop/worker/fixture/SandboxProbePlugin.class" to SandboxProbePlugin::class.java,
                "com/example/cloudstream/desktop/worker/fixture/SandboxProbeProvider.class" to SandboxProbeProvider::class.java,
            )) { jos.putNextEntry(java.util.jar.JarEntry(entry)); jos.write(clazz.classLoader.getResourceAsStream(entry)!!.use { it.readBytes() }); jos.closeEntry() }
        }
        return jarFile
    }

    private fun testClasspath(): List<String> = System.getProperty("java.class.path").split(File.pathSeparator).filter { it.isNotBlank() }
    private fun probe(mgr: WorkerProcessManager, action: String, arg: String): String = mgr.search("$action|$arg", providerName = "SandboxProbeProvider").single().name

    @Test
    fun `actual worker cannot reach host ULA IPv6 endpoint`() {
        assumeLinux()
        val ula = System.getenv("CS_VM_IPV6_ULA") ?: "fd00:9::1"
        val accepted = AtomicInteger(0)
        val server = ServerSocket()
        server.bind(java.net.InetSocketAddress(InetAddress.getByName(ula), 0))
        val port = server.localPort
        val acceptFuture = CompletableFuture.supplyAsync {
            try { server.soTimeout = 3000; val s = server.accept(); accepted.incrementAndGet(); s.getOutputStream().write("ok".toByteArray()); s.close(); "ACCEPTED" } catch (t: Throwable) { "NO_ACCEPT:${t.javaClass.simpleName}" }
        }
        // positive control from host process
        val positive = runCatching {
            java.net.Socket().use { s -> s.connect(java.net.InetSocketAddress(InetAddress.getByName(ula), port), 1000); s.getOutputStream().write("hi".toByteArray()) ; "POSITIVE_OK" }
        }.getOrElse { "POSITIVE_ERR:${it.javaClass.simpleName}:${it.message}" }
        // consume positive accept
        val positiveAccept = runCatching { acceptFuture.get(4, TimeUnit.SECONDS) }.getOrElse { "NONE:${it.javaClass.simpleName}" }
        Assertions.assertTrue(positive.startsWith("POSITIVE_OK"), "positive control failed: $positive accept=$positiveAccept")

        // actual worker
        val cfg = WorkerLaunchConfig(
            classpath = testClasspath(),
            programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
            handshakeTimeout = Duration.ofSeconds(20),
            shutdownTimeout = Duration.ofSeconds(5),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_SANDBOXED,
            sandboxStagingRoot = stagingRoot.canonicalFile,
        )
        val mgr = WorkerProcessManager(cfg); managers += mgr; mgr.start(); mgr.loadExtension(stagedArtifact.stagedPath.toString())
        val ipcBefore = probe(mgr, "pid", "")
        val denied = probe(mgr, "connect", "[$ula]:$port")
        val ipcAfter = probe(mgr, "pid", "")
        server.close()
        println("M3.3mD IPV6_ULA positive=$positive positiveAccept=$positiveAccept denied=$denied ipcBefore=$ipcBefore ipcAfter=$ipcAfter accepted=${accepted.get()}")
        Assertions.assertTrue(denied.startsWith("CONNECT_DENIED"), "worker must not reach ULA: $denied")
        Assertions.assertTrue(ipcBefore.startsWith("PID") && ipcAfter.startsWith("PID"), "IPC must remain alive: before= after=")
        Assertions.assertEquals(1, accepted.get(), "only positive control should be accepted")
    }
}
