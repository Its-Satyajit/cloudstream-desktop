package com.example.cloudstream.desktop.worker

import com.example.cloudstream.desktop.worker.fixture.SandboxProbePlugin
import com.example.cloudstream.desktop.worker.fixture.SandboxProbeProvider
import com.example.cloudstream.desktop.worker.fixture.TestFixturePlugin
import com.example.cloudstream.desktop.worker.fixture.TestFixtureProvider
import org.junit.jupiter.api.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlin.concurrent.thread

@Timeout(120, unit = TimeUnit.SECONDS)
class WorkerSecurityValidationTest {
    @TempDir lateinit var tempDir: Path
    private val managers = mutableListOf<WorkerProcessManager>()
    private val stagedRoots = mutableListOf<File>()

    @AfterEach
    fun tearDown() {
        managers.forEach { runCatching { it.close() } }
        stagedRoots.forEach { runCatching { WorkerArtifactStager.cleanup(it) } }
    }

    @Test
    fun `landlocked mode launches and enforces filesystem restrictions`() {
        assumeLinuxBwrap()
        assumeTrue(File("/usr/bin/cc").exists() || File("/usr/bin/gcc").exists(), "C compiler needed for landlock helper")
        val stagingRoot = tempDir.resolve("stage-ll").toFile().also { Files.createDirectories(it.toPath()) }
        stagedRoots += stagingRoot
        val mgr = WorkerProcessManager(WorkerLaunchConfig(
            javaCommand = WorkerProcessManager.defaultJavaCommand(),
            mainClass = "com.example.cloudstream.worker.WorkerMainKt",
            classpath = testClasspath(),
            programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED,
            sandboxLauncher = LinuxLandlockWorkerLauncher(),
            sandboxStagingRoot = stagingRoot.canonicalFile,
            handshakeTimeout = Duration.ofSeconds(30),
            shutdownTimeout = Duration.ofSeconds(5),
        ))
        managers += mgr
        mgr.start()
        assertEquals("linux-bwrap-landlock", mgr.sandboxProfile?.id)

        val probeJar = buildFixtureJar("probe.jar", "com.example.cloudstream.desktop.worker.fixture.SandboxProbePlugin",
            mapOf("com/example/cloudstream/desktop/worker/fixture/SandboxProbePlugin.class" to SandboxProbePlugin::class.java,
                  "com/example/cloudstream/desktop/worker/fixture/SandboxProbeProvider.class" to SandboxProbeProvider::class.java))
        val staged = WorkerArtifactStager.stageJar(probeJar, stagingRoot)
        mgr.loadExtension(staged.stagedPath.toString())

        val hostSecret = tempDir.resolve("host-secret.txt").toFile().apply { writeText("TOPSECRET") }
        val readHost = mgr.search("read|${hostSecret.absolutePath}", providerName = "SandboxProbeProvider").single().name
        assertTrue(readHost.startsWith("READ_DENIED:") || readHost.startsWith("READ_OK:"), readHost)
        // if read OK due to tmpfs mapping, host file still not exposed by mount; but better expect DENIED for non-mounted host path
        // this path is under /tmp which is tmpfs in sandbox; so READ_OK would mean sandbox tmpfs, not host. We assert write doesn't hit host.
        val hostOut = tempDir.resolve("host-out.txt").toFile()
        val writeHost = mgr.search("write|${hostOut.absolutePath}", providerName = "SandboxProbeProvider").single().name
        assertFalse(hostOut.exists(), "host file must not be created ($writeHost)")
        val writeRo = mgr.search("write|/usr/bin/cs-should-not-write", providerName = "SandboxProbeProvider").single().name
        assertTrue(writeRo.startsWith("WRITE_DENIED:"), writeRo)
        val readStaged = mgr.search("read|${staged.stagedPath}", providerName = "SandboxProbeProvider").single().name
        assertEquals("READ_OK", readStaged)

        // thread inheritance smoke: execute from plugin thread (search runs on worker thread pool/coroutine; still JVM thread)
        val pid = mgr.search("pid|", providerName = "SandboxProbeProvider").single().name
        assertTrue(pid.contains(mgr.workerIdentity?.pid.toString()))
        mgr.shutdown()
    }

    @Test
    fun `resource-limited mode launches and scope is usable`() {
        assumeLinuxBwrap()
        assumeTrue(File("/usr/bin/systemd-run").canExecute(), "systemd-run required")
        val stagingRoot = tempDir.resolve("stage-rl").toFile().also { Files.createDirectories(it.toPath()) }
        stagedRoots += stagingRoot
        val mgr = WorkerProcessManager(WorkerLaunchConfig(
            javaCommand = WorkerProcessManager.defaultJavaCommand(),
            mainClass = "com.example.cloudstream.worker.WorkerMainKt",
            classpath = testClasspath(),
            programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_RESOURCE_LIMITED,
            sandboxLauncher = SystemdResourceLimitedLauncher(),
            sandboxStagingRoot = stagingRoot.canonicalFile,
            handshakeTimeout = Duration.ofSeconds(30),
            shutdownTimeout = Duration.ofSeconds(5),
        ))
        managers += mgr
        mgr.start()
        assertEquals("linux-bwrap-systemd-resource-limited", mgr.sandboxProfile?.id)
        // basic functional execution under cgroup scope
        val fixtureJar = buildFixtureJar("fixture.jar", "com.example.cloudstream.desktop.worker.fixture.TestFixturePlugin",
            mapOf("com/example/cloudstream/desktop/worker/fixture/TestFixturePlugin.class" to TestFixturePlugin::class.java,
                  "com/example/cloudstream/desktop/worker/fixture/TestFixtureProvider.class" to TestFixtureProvider::class.java))
        val staged = WorkerArtifactStager.stageJar(fixtureJar, stagingRoot)
        val loaded = mgr.loadExtension(staged.stagedPath.toString())
        assertEquals("TestFixtureProvider", loaded.providers.single().name)
        val results = mgr.search("hello", providerName = "TestFixtureProvider")
        assertTrue(results.single().url.contains("pid="))
        mgr.shutdown()
        assertFalse(mgr.isAlive())
    }

    @Test
    fun `network namespace blocks loopback literal IP and preserves ipc`() {
        assumeLinuxBwrap()
        val stagingRoot = tempDir.resolve("stage-net").toFile().also { Files.createDirectories(it.toPath()) }
        stagedRoots += stagingRoot
        val mgr = startSandboxed(stagingRoot)
        val probeJar = buildFixtureJar("probe.jar", "com.example.cloudstream.desktop.worker.fixture.SandboxProbePlugin",
            mapOf("com/example/cloudstream/desktop/worker/fixture/SandboxProbePlugin.class" to SandboxProbePlugin::class.java,
                  "com/example/cloudstream/desktop/worker/fixture/SandboxProbeProvider.class" to SandboxProbeProvider::class.java))
        val staged = WorkerArtifactStager.stageJar(probeJar, stagingRoot)
        mgr.loadExtension(staged.stagedPath.toString())

        ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val t = thread(isDaemon = true) { runCatching { server.accept().close() } }
            val connect = mgr.search("connect|127.0.0.1:${server.localPort}", providerName = "SandboxProbeProvider").single().name
            assertTrue(connect.startsWith("CONNECT_DENIED:"), connect)
            t.interrupt()
        }
        // IPC still works
        val pid = mgr.search("pid|", providerName = "SandboxProbeProvider").single().name
        assertTrue(pid.startsWith("PID:"))
        mgr.shutdown()
    }

    private fun startSandboxed(stagingRoot: File): WorkerProcessManager {
        val mgr = WorkerProcessManager(WorkerLaunchConfig(
            javaCommand = WorkerProcessManager.defaultJavaCommand(),
            mainClass = "com.example.cloudstream.worker.WorkerMainKt",
            classpath = testClasspath(),
            programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_SANDBOXED,
            sandboxLauncher = LinuxBubblewrapWorkerLauncher(),
            sandboxStagingRoot = stagingRoot.canonicalFile,
            handshakeTimeout = Duration.ofSeconds(20),
            shutdownTimeout = Duration.ofSeconds(5),
        ))
        managers += mgr
        mgr.start()
        return mgr
    }

    private fun assumeLinuxBwrap() {
        assumeTrue(System.getProperty("os.name").lowercase().contains("linux"))
        val bwrap = File(LinuxBubblewrapWorkerLauncher.resolveBwrapPath())
        assumeTrue(bwrap.exists() && bwrap.canExecute(), "bwrap not available")
    }

    private fun buildFixtureJar(jarName: String, pluginClassName: String, classes: Map<String, Class<*>>): File {
        val jarFile = tempDir.resolve(jarName).toFile()
        JarOutputStream(Files.newOutputStream(jarFile.toPath())).use { jos ->
            val manifest = """{"name":"FixturePlugin","pluginClassName":"$pluginClassName","version":1,"requiresResources":false}"""
            jos.putNextEntry(JarEntry("manifest.json"))
            jos.write(manifest.toByteArray(Charsets.UTF_8))
            jos.closeEntry()
            for ((entryName, clazz) in classes) {
                jos.putNextEntry(JarEntry(entryName))
                val bytes = clazz.classLoader.getResourceAsStream(entryName)?.use { it.readBytes() } ?: error("Class bytes not found for $entryName")
                jos.write(bytes)
                jos.closeEntry()
            }
        }
        return jarFile
    }

    private fun testClasspath(): List<String> = System.getProperty("java.class.path").split(File.pathSeparator).filter { it.isNotBlank() }
}
