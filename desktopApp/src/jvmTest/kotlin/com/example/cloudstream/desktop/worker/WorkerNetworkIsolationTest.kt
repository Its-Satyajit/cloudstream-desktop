package com.example.cloudstream.desktop.worker

import com.example.cloudstream.desktop.worker.fixture.SandboxProbePlugin
import com.example.cloudstream.desktop.worker.fixture.SandboxProbeProvider
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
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

/**
 * M3.3g3: network isolation verification (Linux netns via bwrap).
 * Literal IPs only; DNS tested separately. External tests are best-effort/gated.
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class WorkerNetworkIsolationTest {

    @TempDir lateinit var temp: Path
    private val managers = mutableListOf<WorkerProcessManager>()
    private lateinit var stagingRoot: File
    private lateinit var stagedArtifact: StagedArtifact

    @BeforeEach
    fun setUp() {
        stagingRoot = temp.resolve("staging").toFile().apply { mkdirs() }
        val pluginDir = temp.resolve("fixture-plugin").toFile().apply { mkdirs() }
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
        managers.clear()
    }

    private fun assumeLinuxBwrap() {
        assumeTrue(System.getProperty("os.name").lowercase().contains("linux"), "Linux only")
        assumeTrue(File("/usr/bin/bwrap").canExecute(), "bwrap not available")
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

    private fun startSandboxed(): WorkerProcessManager {
        val cfg = WorkerLaunchConfig(
            classpath = testClasspath(),
            programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
            handshakeTimeout = Duration.ofSeconds(10),
            shutdownTimeout = Duration.ofSeconds(3),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_SANDBOXED,
            sandboxStagingRoot = stagingRoot.canonicalFile,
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
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }?.hostAddress

    private fun hostLanIpv6(): String? = NetworkInterface.getNetworkInterfaces().toList()
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet6Address>()
        .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }?.hostAddress?.substringBefore('%')

    @Test
    fun `host loopback ipv4 is denied`() {
        assumeLinuxBwrap()
        val mgr = startSandboxed()
        ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val res = probe(mgr, "connect", "127.0.0.1:${server.localPort}")
            assertTrue(res.startsWith("CONNECT_DENIED:"), "loopback IPv4 must be denied: $res")
        }
    }

    @Test
    fun `host lan ipv4 is denied or unverified`() {
        assumeLinuxBwrap()
        val lan = hostLanIpv4()
        assumeTrue(lan != null, "UNVERIFIED: no non-loopback IPv4 on host")
        val mgr = startSandboxed()
        val res = probe(mgr, "connect", "$lan:9") // discard port
        println("M3.3g3 lan ipv4 target=$lan result=$res")
        assertTrue(res.startsWith("CONNECT_DENIED:"), "LAN IPv4 must be denied: $res")
    }

    @Test
    fun `external ipv4 literal is denied`() {
        assumeLinuxBwrap()
        val mgr = startSandboxed()
        val res = probe(mgr, "connect", "1.1.1.1:443")
        println("M3.3g3 external ipv4 result=$res")
        assertTrue(res.startsWith("CONNECT_DENIED:"), "external IPv4 must be denied in netns: $res")
    }

    @Test
    fun `host loopback ipv6 is denied`() {
        assumeLinuxBwrap()
        val mgr = startSandboxed()
        val res = probe(mgr, "connect", "[::1]:9")
        println("M3.3g3 loopback ipv6 result=$res")
        // If IPv6 not supported in namespace, connection attempt should fail anyway.
        assertTrue(res.startsWith("CONNECT_DENIED:"), "loopback IPv6 must be denied: $res")
    }

    @Test
    fun `host lan ipv6 is denied or unverified`() {
        assumeLinuxBwrap()
        val lan = hostLanIpv6()
        assumeTrue(lan != null, "UNVERIFIED: no non-loopback IPv6 on host")
        val mgr = startSandboxed()
        val res = probe(mgr, "connect", "[$lan]:9")
        println("M3.3g3 lan ipv6 target=$lan result=$res")
        assertTrue(res.startsWith("CONNECT_DENIED:"), "LAN IPv6 must be denied: $res")
    }

    @Test
    fun `external ipv6 literal is denied`() {
        assumeLinuxBwrap()
        val mgr = startSandboxed()
        val res = probe(mgr, "connect", "[2606:4700:4700::1111]:443")
        println("M3.3g3 external ipv6 result=$res")
        assertTrue(res.startsWith("CONNECT_DENIED:"), "external IPv6 must be denied: $res")
    }

    @Test
    fun `dns udp is denied`() {
        assumeLinuxBwrap()
        val mgr = startSandboxed()
        val res = probe(mgr, "udp_send", "1.1.1.1:53")
        println("M3.3g3 dns udp result=$res")
        assertTrue(res.startsWith("UDP_DENIED:") || res.startsWith("UDP_SENT"),
            "unexpected result: $res")
        // In isolated netns there is no route; UDP send typically fails with NetworkUnreachable.
        assertTrue(res.startsWith("UDP_DENIED:"), "DNS UDP should be denied in netns: $res")
    }

    @Test
    fun `dns tcp is denied`() {
        assumeLinuxBwrap()
        val mgr = startSandboxed()
        val res = probe(mgr, "dns_tcp", "1.1.1.1:53")
        println("M3.3g3 dns tcp result=$res")
        assertTrue(res.startsWith("DNS_TCP_DENIED:"), "DNS TCP should be denied in netns: $res")
    }

    @Test
    fun `host interfaces and routes are not visible`() {
        assumeLinuxBwrap()
        val mgr = startSandboxed()
        val ifaces = probe(mgr, "iface_info", "")
        println("M3.3g3 ifaces: $ifaces")
        // In a fresh netns only loopback exists (and it may be down/unnamed).
        assertTrue(ifaces.startsWith("IFACES:"), "iface_info should return: $ifaces")
        val nonLo = ifaces.removePrefix("IFACES:").split(";")
            .filter { it.isNotBlank() }
            .filter { !it.startsWith("lo:") }
        assertTrue(nonLo.isEmpty(), "no host interfaces should be visible: $ifaces")

        val routes = probe(mgr, "routes", "")
        println("M3.3g3 routes: $routes")
        assertTrue(routes.startsWith("ROUTES4="), "routes probe should return: $routes")
        // /proc/net/route has 1 header line when no routes; ipv6_route may have local entries but no external routes.
        val v4count = Regex("ROUTES4=(\\d+)").find(routes)?.groupValues?.get(1)?.toIntOrNull() ?: -1
        assertTrue(v4count <= 1, "no IPv4 host routes should be present (header only): $routes")
    }
}
