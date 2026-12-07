package com.example.cloudstream.desktop.worker

import com.example.cloudstream.desktop.worker.fixture.SandboxProbePlugin
import com.example.cloudstream.desktop.worker.fixture.SandboxProbeProvider
import com.example.cloudstream.desktop.worker.fixture.TestFixturePlugin
import com.example.cloudstream.desktop.worker.fixture.TestFixtureProvider
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import kotlin.concurrent.thread

@Timeout(120, unit = TimeUnit.SECONDS)
class WorkerSandboxLinuxTest {
    @TempDir lateinit var tempDir: Path
    private val managers = mutableListOf<WorkerProcessManager>()
    private val stagedRoots = mutableListOf<File>()

    @AfterEach
    fun tearDown() {
        managers.forEach { runCatching { it.close() } }
        managers.clear()
        stagedRoots.forEach { runCatching { WorkerArtifactStager.cleanup(it) } }
        stagedRoots.clear()
    }

    @Test
    fun `sandboxed worker launches handshakes loads fixture and executes search`() {
        assumeLinuxBwrap()
        val (mgr, stagingRoot) = startSandboxedWithFixture()
        val fixtureJar = buildFixtureJar("fixture-plugin.jar", "com.example.cloudstream.desktop.worker.fixture.TestFixturePlugin",
            mapOf("com/example/cloudstream/desktop/worker/fixture/TestFixturePlugin.class" to TestFixturePlugin::class.java,
                  "com/example/cloudstream/desktop/worker/fixture/TestFixtureProvider.class" to TestFixtureProvider::class.java))
        stagedRoots += stagingRoot
        val staged = WorkerArtifactStager.stageJar(fixtureJar, stagingRoot)

        val loaded = mgr.loadExtension(staged.stagedPath.toString())
        assertEquals("TestFixtureProvider", loaded.providers.single().name)
        val results = mgr.search("hello", providerName = "TestFixtureProvider")
        assertEquals(1, results.size)
        assertTrue(results[0].url.contains("pid=${mgr.workerIdentity?.pid}"))
        assertNotEquals(ProcessHandle.current().pid(), mgr.workerIdentity?.pid)
        assertEquals("linux-bubblewrap", mgr.sandboxProfile?.id)
        assertEquals(false, mgr.sandboxProfile?.networkEnabled)
        mgr.shutdown()
    }

    @Test
    fun `sandbox blocks host sentinel reads writes and loopback network but allows staged artifact and ipc`() {
        assumeLinuxBwrap()
        val hostSecret = tempDir.resolve("host-secret.txt").toFile().apply { writeText("TOPSECRET") }
        val hostOut = tempDir.resolve("host-outside.txt").toFile()

        val stagingRoot = tempDir.resolve("stage").toFile().also { Files.createDirectories(it.toPath()) }
        stagedRoots += stagingRoot
        val (mgr, _) = startSandboxedWithFixture(stagingRoot)

        val probeJar = buildFixtureJar("probe.jar", "com.example.cloudstream.desktop.worker.fixture.SandboxProbePlugin",
            mapOf("com/example/cloudstream/desktop/worker/fixture/SandboxProbePlugin.class" to SandboxProbePlugin::class.java,
                  "com/example/cloudstream/desktop/worker/fixture/SandboxProbeProvider.class" to SandboxProbeProvider::class.java))
        val staged = WorkerArtifactStager.stageJar(probeJar, stagingRoot)
        mgr.loadExtension(staged.stagedPath.toString())

        // Host sentinel file should not be readable inside sandbox (not mounted).
        val read = mgr.search("read|${hostSecret.absolutePath}", providerName = "SandboxProbeProvider").single().name
        assertTrue(read.startsWith("READ_DENIED:"), read)

        // Writing to host-only path must not affect host filesystem.
        val writeHost = mgr.search("write|${hostOut.absolutePath}", providerName = "SandboxProbeProvider").single().name
        // /tmp is sandbox-local tmpfs, so write may "succeed" inside sandbox but must not create host file.
        assertFalse(hostOut.exists(), "host file must not be created (got $writeHost)")

        // Writing outside sandbox writable workspace (read-only mounted area) should fail.
        val writeRo = mgr.search("write|/usr/bin/cs-sandbox-should-not-write", providerName = "SandboxProbeProvider").single().name
        assertTrue(writeRo.startsWith("WRITE_DENIED:"), writeRo)

        // Staged plugin artifact is readable inside sandbox (mounted read-only).
        val readStaged = mgr.search("read|${staged.stagedPath}", providerName = "SandboxProbeProvider").single().name
        assertEquals("READ_OK", readStaged)

        // Cannot modify staged plugin artifact (read-only bind).
        val writeStaged = mgr.search("write|${staged.stagedPath}", providerName = "SandboxProbeProvider").single().name
        assertTrue(writeStaged.startsWith("WRITE_DENIED:"), writeStaged)

        // Cannot reach host loopback test server (network namespace isolated).
        ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { server ->
            val port = server.localPort
            val accepted = java.util.concurrent.atomic.AtomicBoolean(false)
            val t = thread(isDaemon = true) {
                try { server.accept().use { accepted.set(true) } } catch (_: Throwable) {}
            }
            val connect = mgr.search("connect|127.0.0.1:$port", providerName = "SandboxProbeProvider").single().name
            assertTrue(connect.startsWith("CONNECT_DENIED:"), connect)
            t.interrupt()
        }

        // IPC still works after probes.
        val pid = mgr.search("pid|", providerName = "SandboxProbeProvider").single().name
        assertTrue(pid.startsWith("PID:${mgr.workerIdentity?.pid}"))
        mgr.shutdown()
    }

    @Test
    fun `missing bwrap fails closed with no fallback`() {
        val config = WorkerLaunchConfig(
            javaCommand = WorkerProcessManager.defaultJavaCommand(),
            classpath = testClasspath(),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_SANDBOXED,
            sandboxLauncher = LinuxBubblewrapWorkerLauncher(bwrapPath = "/definitely/missing/bwrap"),
        )
        val mgr = WorkerProcessManager(config)
        managers += mgr
        val ex = assertThrows(WorkerProcessException::class.java) { mgr.start() }
        assertTrue(ex.message!!.contains("Bubblewrap", ignoreCase = true))
        assertEquals(WorkerProcessState.FAILED, mgr.state)
        assertNull(mgr.workerIdentity)
        assertFalse(mgr.isAlive())
    }

    @Test
    fun `namespace probe failure fails closed`() {
        // Fake bwrap that reports version but fails probes.
        val fake = tempDir.resolve("fake-bwrap.sh").toFile()
        fake.writeText("""#!/usr/bin/env bash
if [[ "$1" == "--version" ]]; then echo "bubblewrap 0.0-fake"; exit 0; fi
if [[ "$1" == "--help" ]]; then echo "--unshare-user --disable-userns"; exit 0; fi
echo "simulated namespace failure" >&2
exit 1
""")
        fake.setExecutable(true)
        val config = WorkerLaunchConfig(
            javaCommand = WorkerProcessManager.defaultJavaCommand(),
            classpath = testClasspath(),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_SANDBOXED,
            sandboxLauncher = LinuxBubblewrapWorkerLauncher(bwrapPath = fake.absolutePath),
        )
        val mgr = WorkerProcessManager(config)
        managers += mgr
        val ex = assertThrows(WorkerProcessException::class.java) { mgr.start() }
        assertTrue(ex.message!!.contains("fail-closed", ignoreCase = true) || ex.message!!.contains("probe failed", ignoreCase = true))
        assertEquals(WorkerProcessState.FAILED, mgr.state)
        assertFalse(mgr.isAlive())
    }

    private fun startSandboxedWithFixture(stagingRoot: File = tempDir.resolve("stage").toFile().also { Files.createDirectories(it.toPath()); stagedRoots += it }): Pair<WorkerProcessManager, File> {
        val mgr = WorkerProcessManager(
            WorkerLaunchConfig(
                javaCommand = WorkerProcessManager.defaultJavaCommand(),
                mainClass = "com.example.cloudstream.worker.WorkerMainKt",
                classpath = testClasspath(),
                programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
                executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_SANDBOXED,
                sandboxLauncher = LinuxBubblewrapWorkerLauncher(),
                sandboxStagingRoot = stagingRoot.canonicalFile,
                handshakeTimeout = Duration.ofSeconds(20),
                shutdownTimeout = Duration.ofSeconds(5),
            )
        )
        managers += mgr
        mgr.start()
        return mgr to stagingRoot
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
