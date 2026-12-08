package com.example.cloudstream.desktop.worker

import com.example.cloudstream.desktop.worker.fixture.SandboxProbePlugin
import com.example.cloudstream.desktop.worker.fixture.SandboxProbeProvider
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit

/** M4.5.3.2: actual worker isolation matrix under RESTRICTED_PUBLIC_PROXY + resource-limited mode. */
class M4532IsolationMatrixTest {
    @TempDir lateinit var tempDir: Path
    private lateinit var stagedArtifact: StagedArtifact
    private lateinit var stagingRoot: File
    private val managers = mutableListOf<WorkerProcessManager>()
    private val proxies = mutableListOf<RestrictedPublicHttpProxy>()

    @BeforeEach
    fun setUp() {
        stagingRoot = tempDir.resolve("staging").toFile().apply { mkdirs() }
        val pluginDir = tempDir.resolve("fixture-plugin").toFile().apply { mkdirs() }
        val jar = buildFixtureJar(
            pluginDir.resolve("probe.jar"),
            "com.example.cloudstream.desktop.worker.fixture.SandboxProbePlugin",
            mapOf(
                "com/example/cloudstream/desktop/worker/fixture/SandboxProbePlugin.class" to SandboxProbePlugin::class.java,
                "com/example/cloudstream/desktop/worker/fixture/SandboxProbeProvider.class" to SandboxProbeProvider::class.java,
            ),
        )
        stagedArtifact = WorkerArtifactStager.stageJar(jar, stagingRoot)
    }

    @AfterEach
    fun tearDown() {
        managers.forEach { runCatching { it.close() } }
        proxies.forEach { runCatching { it.close() } }
    }

    private fun assumeLinux() {
        assumeTrue(System.getProperty("os.name").lowercase().contains("linux"))
        assumeTrue(File("/usr/bin/bwrap").canExecute(), "bwrap missing")
        assumeTrue(File("/usr/bin/systemd-run").canExecute(), "systemd-run missing")
        val probe = ProcessBuilder(listOf("/usr/bin/systemd-run","--user","--quiet","--collect","--scope","-p","MemoryMax=64M","-p","TasksMax=20","/usr/bin/true"))
            .redirectErrorStream(true).start()
        assumeTrue(probe.waitFor(10, TimeUnit.SECONDS) && probe.exitValue() == 0, "systemd-run --user unavailable")
    }

    private fun buildFixtureJar(jarFile: File, pluginClassName: String, classes: Map<String, Class<*>>): File {
        jarFile.parentFile.mkdirs()
        java.util.jar.JarOutputStream(Files.newOutputStream(jarFile.toPath())).use { jos ->
            val manifest = """{"name":"FixturePlugin","pluginClassName":"$pluginClassName","version":1,"requiresResources":false}"""
            jos.putNextEntry(java.util.jar.JarEntry("manifest.json"))
            jos.write(manifest.toByteArray(Charsets.UTF_8))
            jos.closeEntry()
            for ((entry, clazz) in classes) {
                jos.putNextEntry(java.util.jar.JarEntry(entry))
                val bytes = clazz.classLoader.getResourceAsStream(entry)?.use { it.readBytes() } ?: error("Missing $entry")
                jos.write(bytes)
                jos.closeEntry()
            }
        }
        return jarFile
    }

    private fun testClasspath(): List<String> = System.getProperty("java.class.path").split(File.pathSeparator).filter { it.isNotBlank() }

    private fun startRestricted(): WorkerProcessManager {
        val socket = tempDir.resolve("proxy.sock")
        val proxy = RestrictedPublicHttpProxy(socket)
        proxy.start()
        proxies += proxy
        val cfg = WorkerLaunchConfig(
            classpath = testClasspath(),
            programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
            handshakeTimeout = Duration.ofSeconds(10),
            shutdownTimeout = Duration.ofSeconds(3),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_RESOURCE_LIMITED,
            sandboxStagingRoot = stagingRoot.canonicalFile,
            networkMode = WorkerNetworkMode.RESTRICTED_PUBLIC_PROXY,
            restrictedProxySocket = proxy.socketFile(),
        )
        val mgr = WorkerProcessManager(cfg)
        managers += mgr
        mgr.start()
        mgr.loadExtension(stagedArtifact.stagedPath.toString())
        return mgr
    }

    private fun probe(mgr: WorkerProcessManager, action: String, arg: String): String {
        return mgr.search("$action|$arg", providerName = "SandboxProbeProvider").single().name
    }

    private fun hostLanIpv4(): String? = NetworkInterface.getNetworkInterfaces().toList()
        .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>()
        .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }?.hostAddress

    private fun hostLanIpv6(): String? = NetworkInterface.getNetworkInterfaces().toList()
        .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet6Address>()
        .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }?.hostAddress?.substringBefore('%')

    @Test fun ipv4_loopback_denied() {
        assumeLinux(); val mgr = startRestricted()
        ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val res = probe(mgr, "connect", "127.0.0.1:${server.localPort}")
            assertTrue(res.startsWith("CONNECT_DENIED:"), res)
        }
    }

    @Test fun ipv4_private_denied() {
        assumeLinux(); val mgr = startRestricted()
        val res = probe(mgr, "connect", "10.255.255.1:9")
        assertTrue(res.startsWith("CONNECT_DENIED:"), res)
    }

    @Test fun ipv4_cgnat_denied() {
        assumeLinux(); val mgr = startRestricted()
        val res = probe(mgr, "connect", "100.64.0.1:9")
        assertTrue(res.startsWith("CONNECT_DENIED:"), res)
    }

    @Test fun ipv4_metadata_denied() {
        assumeLinux(); val mgr = startRestricted()
        val res = probe(mgr, "connect", "169.254.169.254:80")
        assertTrue(res.startsWith("CONNECT_DENIED:"), res)
    }

    @Test fun ipv4_lan_denied_or_unverified() {
        assumeLinux(); val mgr = startRestricted()
        val lan = hostLanIpv4() ?: return
        val res = probe(mgr, "connect", "$lan:9")
        assertTrue(res.startsWith("CONNECT_DENIED:"), "LAN IPv4 must be denied: $res")
    }

    @Test fun ipv6_loopback_denied() {
        assumeLinux(); val mgr = startRestricted()
        val res = probe(mgr, "connect", "[::1]:9")
        assertTrue(res.startsWith("CONNECT_DENIED:"), res)
    }

    @Test fun ipv6_ula_denied() {
        assumeLinux(); val mgr = startRestricted()
        val res = probe(mgr, "connect", "[fd00::1]:9")
        assertTrue(res.startsWith("CONNECT_DENIED:"), res)
    }

    @Test fun ipv6_linklocal_denied() {
        assumeLinux(); val mgr = startRestricted()
        val res = probe(mgr, "connect", "[fe80::1%lo]:9")
        assertTrue(res.startsWith("CONNECT_DENIED:"), res)
    }

    @Test fun ipv6_lan_denied_or_unverified() {
        assumeLinux(); val mgr = startRestricted()
        val lan = hostLanIpv6() ?: return
        val res = probe(mgr, "connect", "[$lan]:9")
        assertTrue(res.startsWith("CONNECT_DENIED:"), "LAN IPv6 must be denied: $res")
    }

    @Test fun external_ipv4_literal_denied_under_netns() {
        assumeLinux(); val mgr = startRestricted()
        val res = probe(mgr, "connect", "1.1.1.1:443")
        // still under --unshare-net: direct socket connect must fail (no route / network unreachable)
        assertTrue(res.startsWith("CONNECT_DENIED:"), res)
    }

    @Test fun pathname_unix_socket_denied() {
        assumeLinux(); val mgr = startRestricted()
        // host socket path not bind-mounted (only proxy socket is). Should not exist / not connect.
        val res = probe(mgr, "unix_connect", "/tmp/host-nonexistent.sock")
        assertTrue(res.startsWith("UNIX_CONNECT_DENIED:"), res)
    }


}
