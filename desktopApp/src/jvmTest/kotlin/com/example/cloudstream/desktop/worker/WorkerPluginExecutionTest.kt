package com.example.cloudstream.desktop.worker

import com.example.cloudstream.desktop.worker.fixture.FailingInitPlugin
import com.example.cloudstream.desktop.worker.fixture.TestFixturePlugin
import com.example.cloudstream.desktop.worker.fixture.TestFixtureProvider
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

@Timeout(120, unit = TimeUnit.SECONDS)
class WorkerPluginExecutionTest {
    @TempDir
    lateinit var tempDir: Path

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
    fun `loads fixture plugin executes search in worker and returns actual results`() {
        val fixtureJar = buildFixtureJar(
            "fixture-plugin.jar",
            "com.example.cloudstream.desktop.worker.fixture.TestFixturePlugin",
            mapOf(
                "com/example/cloudstream/desktop/worker/fixture/TestFixturePlugin.class" to TestFixturePlugin::class.java,
                "com/example/cloudstream/desktop/worker/fixture/TestFixtureProvider.class" to TestFixtureProvider::class.java,
            )
        )
        val stagingRoot = tempDir.resolve("stage").toFile()
        stagedRoots += stagingRoot
        val staged = WorkerArtifactStager.stageJar(fixtureJar, stagingRoot)

        assertTrue(Files.exists(staged.stagedPath))
        assertTrue(staged.sha256.length == 64)
        assertTrue(staged.sizeBytes > 0)

        val mgr = startWorkerWithFixtureRoot(stagingRoot)
        val loaded = mgr.loadExtension(staged.stagedPath.toString())

        assertEquals("com.example.cloudstream.desktop.worker.fixture.TestFixturePlugin", loaded.pluginClassName)
        assertEquals("FixturePlugin", loaded.manifestName)
        assertEquals(1, loaded.manifestVersion)
        assertEquals(listOf("TestFixtureProvider"), loaded.providers.map { it.name })
        assertEquals("https://fixture.local", loaded.providers.single().mainUrl)
        assertEquals("en", loaded.providers.single().lang)

        val providers = mgr.listProviders()
        assertEquals(listOf("TestFixtureProvider"), providers.map { it.name })

        val results = mgr.search("hello", providerName = "TestFixtureProvider")
        assertEquals(1, results.size)
        assertEquals("Fixture match for hello", results[0].name)
        assertEquals("https://fixture.local/item/hello?pid=${mgr.workerIdentity?.pid}", results[0].url)
        assertEquals("TestFixtureProvider", results[0].apiName)
        assertEquals("Movie", results[0].type)

        // Prove execution happened in worker PID, not host PID.
        assertNotNull(mgr.workerIdentity?.pid)
        assertTrue(results[0].url.contains("pid=${mgr.workerIdentity?.pid}"))
        assertFalse(results[0].url.contains("pid=${ProcessHandle.current().pid()}"))

        mgr.shutdown()
        val stderr = mgr.stderrSnapshot().joinToString("\n")
        assertTrue(stderr.contains("loading fixture artifact="), stderr)
        assertTrue(stderr.contains("cleaning up 1 loaded plugin(s) reason=shutdown"), stderr)
        assertFalse(stderr.contains("\"type\":\"SEARCH_RESULTS\""), "protocol frames must not leak to stderr")
    }

    @Test
    fun `invalid fixture path and symlink escape are rejected`() {
        val fixtureJar = buildFixtureJar(
            "fixture-plugin.jar",
            "com.example.cloudstream.desktop.worker.fixture.TestFixturePlugin",
            mapOf(
                "com/example/cloudstream/desktop/worker/fixture/TestFixturePlugin.class" to TestFixturePlugin::class.java,
                "com/example/cloudstream/desktop/worker/fixture/TestFixtureProvider.class" to TestFixtureProvider::class.java,
            )
        )
        val stagingRoot = tempDir.resolve("stage").toFile()
        stagedRoots += stagingRoot
        WorkerArtifactStager.stageJar(fixtureJar, stagingRoot)

        val mgr = startWorkerWithFixtureRoot(stagingRoot)

        // Outside root
        val outside = tempDir.resolve("outside.jar").toFile()
        Files.copy(fixtureJar.toPath(), outside.toPath())
        val exOutside = assertThrows(WorkerCallException::class.java) {
            mgr.loadExtension(outside.absolutePath)
        }
        assertEquals("INVALID_ARTIFACT", exOutside.code)
        assertTrue(exOutside.message.contains("outside allowed fixture root", ignoreCase = true))

        // Symlink escape inside root
        val link = stagingRoot.toPath().resolve("escape.jar")
        try {
            Files.createSymbolicLink(link, outside.toPath())
        } catch (_: Throwable) {
            // If symlinks cannot be created in environment, skip symlink-specific assertion but keep outside-root check.
            return
        }
        val exLink = assertThrows(WorkerCallException::class.java) {
            mgr.loadExtension(link.toFile().absolutePath)
        }
        assertEquals("INVALID_ARTIFACT", exLink.code)
        assertTrue(exLink.message.contains("symlink", ignoreCase = true) || exLink.message.contains("outside", ignoreCase = true))

        mgr.shutdown()
    }

    @Test
    fun `invalid artifact is rejected by stager`() {
        val stagingRoot = tempDir.resolve("stage").toFile()
        stagedRoots += stagingRoot

        val notJar = tempDir.resolve("notes.txt").toFile().also { it.writeText("nope") }
        assertThrows(IllegalArgumentException::class.java) { WorkerArtifactStager.stageJar(notJar, stagingRoot) }

        val missing = tempDir.resolve("missing.jar").toFile()
        assertThrows(IllegalArgumentException::class.java) { WorkerArtifactStager.stageJar(missing, stagingRoot) }
    }

    @Test
    fun `plugin initialization failure is reported`() {
        val failingJar = buildFixtureJar(
            "failing-plugin.jar",
            "com.example.cloudstream.desktop.worker.fixture.FailingInitPlugin",
            mapOf(
                "com/example/cloudstream/desktop/worker/fixture/FailingInitPlugin.class" to FailingInitPlugin::class.java,
            )
        )
        val stagingRoot = tempDir.resolve("stage").toFile()
        stagedRoots += stagingRoot
        val staged = WorkerArtifactStager.stageJar(failingJar, stagingRoot)
        val mgr = startWorkerWithFixtureRoot(stagingRoot)

        val ex = assertThrows(WorkerCallException::class.java) {
            mgr.loadExtension(staged.stagedPath.toString())
        }
        assertEquals("PLUGIN_LOAD_FAILURE", ex.code)
        assertTrue(ex.message.contains("Failed to load plugin", ignoreCase = true) || ex.message.contains("boom", ignoreCase = true))

        // worker should still be alive for follow-up calls
        assertTrue(mgr.isAlive())
        assertEquals(WorkerProcessState.RUNNING, mgr.state)
        mgr.shutdown()
    }

    @Test
    fun `worker crash during operation is detected by host`() {
        val mgr = startWorkerWithFixtureRoot(tempDir.resolve("stage").toFile().also { it.mkdirs(); stagedRoots += it })
        // Use the fixture-control behavior by launching a dedicated crashing worker is covered in WorkerProcessManagerTest.
        // Here we verify host reports failure when worker dies mid-request by killing process.
        val pid = mgr.workerIdentity?.pid!!
        val handle = ProcessHandle.of(pid).orElseThrow()
        assertTrue(handle.destroyForcibly())
        val ex = assertThrows(WorkerProcessException::class.java) {
            mgr.listProviders(Duration.ofSeconds(5))
        }
        assertNotNull(ex.message)
        assertEquals(WorkerProcessState.FAILED, mgr.state)
    }

    @Test
    fun `staged artifacts are cleaned up`() {
        val fixtureJar = buildFixtureJar(
            "fixture-plugin.jar",
            "com.example.cloudstream.desktop.worker.fixture.TestFixturePlugin",
            mapOf(
                "com/example/cloudstream/desktop/worker/fixture/TestFixturePlugin.class" to TestFixturePlugin::class.java,
                "com/example/cloudstream/desktop/worker/fixture/TestFixtureProvider.class" to TestFixtureProvider::class.java,
            )
        )
        val stagingRoot = tempDir.resolve("stage-clean").toFile()
        val staged = WorkerArtifactStager.stageJar(fixtureJar, stagingRoot)
        assertTrue(Files.exists(staged.stagedPath))
        WorkerArtifactStager.cleanup(stagingRoot)
        assertFalse(stagingRoot.exists())
    }

    @Test
    fun `loading is disabled when worker has no fixture root`() {
        val fixtureJar = buildFixtureJar(
            "fixture-plugin.jar",
            "com.example.cloudstream.desktop.worker.fixture.TestFixturePlugin",
            mapOf(
                "com/example/cloudstream/desktop/worker/fixture/TestFixturePlugin.class" to TestFixturePlugin::class.java,
                "com/example/cloudstream/desktop/worker/fixture/TestFixtureProvider.class" to TestFixtureProvider::class.java,
            )
        )
        val stagingRoot = tempDir.resolve("stage-no-root").toFile()
        stagedRoots += stagingRoot
        val staged = WorkerArtifactStager.stageJar(fixtureJar, stagingRoot)

        val mgr = WorkerProcessManager(
            WorkerLaunchConfig(
                javaCommand = WorkerProcessManager.defaultJavaCommand(),
                mainClass = "com.example.cloudstream.worker.WorkerMainKt",
                classpath = testClasspath(),
                // no --fixture-root arg
                handshakeTimeout = Duration.ofSeconds(10),
                shutdownTimeout = Duration.ofSeconds(2),
            )
        )
        managers += mgr
        mgr.start()
        val ex = assertThrows(WorkerCallException::class.java) { mgr.loadExtension(staged.stagedPath.toString()) }
        assertEquals("EXTENSION_LOAD_DISABLED", ex.code)
        mgr.shutdown()
    }

    private fun startWorkerWithFixtureRoot(root: File): WorkerProcessManager {
        val mgr = WorkerProcessManager(
            WorkerLaunchConfig(
                javaCommand = WorkerProcessManager.defaultJavaCommand(),
                mainClass = "com.example.cloudstream.worker.WorkerMainKt",
                classpath = testClasspath(),
                programArgs = listOf("--fixture-root=${root.canonicalFile.absolutePath}"),
                handshakeTimeout = Duration.ofSeconds(10),
                shutdownTimeout = Duration.ofSeconds(3),
            )
        )
        managers += mgr
        mgr.start()
        return mgr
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
                val bytes = clazz.classLoader.getResourceAsStream(entryName)?.use { it.readBytes() }
                    ?: error("Class bytes not found for $entryName")
                jos.write(bytes)
                jos.closeEntry()
            }
        }
        return jarFile
    }

    private fun testClasspath(): List<String> {
        return System.getProperty("java.class.path")
            .split(File.pathSeparator)
            .filter { it.isNotBlank() }
    }
}
