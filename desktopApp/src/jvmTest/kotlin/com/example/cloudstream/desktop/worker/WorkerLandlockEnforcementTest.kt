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
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * M3.3g1: verify Landlock filesystem enforcement is real OS-level restriction.
 * Distinguishes bwrap mount restrictions from Landlock by bind-mounting a host
 * sentinel path through bwrap (extraBinds) but NOT granting a Landlock rule.
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class WorkerLandlockEnforcementTest {

    @TempDir
    lateinit var temp: Path

    private val managers = mutableListOf<WorkerProcessManager>()
    private lateinit var stagingRoot: File
    private lateinit var stagedJar: File
    private lateinit var stagedArtifact: StagedArtifact
    private lateinit var sentinelDir: File
    private lateinit var sentinelFile: File
    private lateinit var sentinelWritableDir: File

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
        stagedJar = stagedArtifact.stagedPath.toFile()

        // IMPORTANT: sentinel must NOT be under /tmp because Landlock allows /tmp.
        // Place under project build dir (not mounted by bwrap, not allowed by landlock) then bind-mount via extraBinds.
        val base = File("build/ll-test-sentinels").apply { mkdirs() }
        sentinelDir = java.nio.file.Files.createTempDirectory(base.toPath(), "ro-").toFile()
        sentinelFile = File(sentinelDir, "secret.txt").apply { writeText("TOP_SECRET") }
        sentinelWritableDir = java.nio.file.Files.createTempDirectory(base.toPath(), "rw-").toFile()
        File(sentinelWritableDir, "victim.txt").apply { writeText("ORIGINAL") }
    }

    @AfterEach
    fun tearDown() {
        managers.forEach { runCatching { it.close() } }
        managers.clear()
        runCatching { sentinelDir.deleteRecursively() }
        runCatching { sentinelWritableDir.deleteRecursively() }
    }

    private fun buildFixtureJar(jarFile: File, pluginClassName: String, classes: Map<String, Class<*>>): File {
        jarFile.parentFile.mkdirs()
        java.util.jar.JarOutputStream(java.nio.file.Files.newOutputStream(jarFile.toPath())).use { jos ->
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

    private fun startManager(mode: WorkerExecutionMode, extraBinds: List<Pair<File, Boolean>> = emptyList()): WorkerProcessManager {
        val cfg = WorkerLaunchConfig(
            classpath = testClasspath(),
            programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
            handshakeTimeout = Duration.ofSeconds(10),
            shutdownTimeout = Duration.ofSeconds(3),
            executionMode = mode,
            sandboxStagingRoot = stagingRoot.canonicalFile,
            extraBinds = extraBinds,
        )
        assumeTrue(System.getProperty("os.name").lowercase().contains("linux"), "Linux only")
        assumeTrue(File("/usr/bin/bwrap").canExecute(), "bwrap not available")
        assumeTrue(File("/usr/bin/cc").exists() || File("/usr/bin/gcc").exists(), "cc needed")
        val mgr = WorkerProcessManager(cfg)
        managers += mgr
        mgr.start()
        return mgr
    }

    private fun loadProbe(mgr: WorkerProcessManager) {
        mgr.loadExtension(stagedArtifact.stagedPath.toString())
    }

    private fun probe(mgr: WorkerProcessManager, action: String, arg: String): String {
        return mgr.search("$action|$arg", providerName = "SandboxProbeProvider").single().name
    }

    @Test
    fun `bwrap control extra bind is visible without landlock`() {
        val mgr = startManager(WorkerExecutionMode.LINUX_BUBBLEWRAP_SANDBOXED, extraBinds = listOf(sentinelDir to false, sentinelWritableDir to true))
        loadProbe(mgr)
        assertEquals("READ_OK", probe(mgr, "read", sentinelFile.absolutePath), "bwrap control: sentinel should be readable when bind-mounted")
        assertEquals("WRITE_OK", probe(mgr, "write", File(sentinelWritableDir, "probe.txt").absolutePath), "bwrap control: writable bind should be writable")
    }

    @Test
    fun `landlock denies read of bwrap-visible sentinel`() {
        val mgr = startManager(WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED, extraBinds = listOf(sentinelDir to false))
        loadProbe(mgr)
        val res = probe(mgr, "read", sentinelFile.absolutePath)
        assertTrue(res.startsWith("READ_DENIED:"), "Landlock should deny read of sentinel not in rules: $res")
        assertTrue(sentinelFile.exists(), "host sentinel must remain")
    }

    @Test
    fun `landlock denies write create delete in bwrap-writable bind without landlock rw rule`() {
        val mgr = startManager(WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED, extraBinds = listOf(sentinelWritableDir to true))
        loadProbe(mgr)
        val target = File(sentinelWritableDir, "landlock-should-block.txt").absolutePath
        val write = probe(mgr, "write", target)
        assertTrue(write.startsWith("WRITE_DENIED:"), "Landlock should deny write: $write")
        assertFalse(File(target).exists(), "blocked write must not create host file")

        val create = probe(mgr, "create", File(sentinelWritableDir, "created.txt").absolutePath)
        assertTrue(create.startsWith("CREATE_DENIED:"), "Landlock should deny create: $create")

        val del = probe(mgr, "delete", File(sentinelWritableDir, "victim.txt").absolutePath)
        assertTrue(del.startsWith("DELETE_DENIED:"), "Landlock should deny delete: $del")
        assertTrue(File(sentinelWritableDir, "victim.txt").exists(), "victim must remain after denied delete")
    }

    @Test
    fun `landlock allows approved reads and workspace writes`() {
        val mgr = startManager(WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED)
        loadProbe(mgr)
        assertEquals("READ_OK", probe(mgr, "read", stagedJar.absolutePath), "staged plugin jar should be readable")
        // approved runtime file (java executable) is readable/executable path was allowed
        val javaPath = ProcessHandle.current().info().command().orElse("/usr/bin/java")
        val readJava = probe(mgr, "read", javaPath)
        // may be READ_OK or READ_DENIED if java is outside allowed paths; record as evidence in name only
        assertTrue(readJava.startsWith("READ_OK") || readJava.startsWith("READ_DENIED:"), "probe returned: $readJava")
        val wTmp = probe(mgr, "write", "/tmp/ll-allowed.txt")
        assertEquals("WRITE_OK", wTmp, "/tmp should be writable: $wTmp")
        val wWork = probe(mgr, "write", "/sandbox-work/ll-allowed.txt")
        assertEquals("WRITE_OK", wWork, "/sandbox-work should be writable: $wWork")
        assertTrue(probe(mgr, "pid", "").startsWith("PID:"), "worker should respond")
    }

    @Test
    fun `landlock denies modification of staged plugin artifact`() {
        val mgr = startManager(WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED)
        loadProbe(mgr)
        val res = probe(mgr, "write", stagedJar.absolutePath)
        assertTrue(res.startsWith("WRITE_DENIED:"), "staged plugin artifact must not be modifiable: $res")
        val del = probe(mgr, "delete", stagedJar.absolutePath)
        assertTrue(del.startsWith("DELETE_DENIED:"), "staged plugin artifact must not be deletable: $del")
        assertTrue(stagedJar.exists(), "staged jar must still exist on host")
    }

    @Test
    fun `landlock restrictions apply to new java threads and concurrent threads`() {
        val mgr = startManager(WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED, extraBinds = listOf(sentinelDir to false))
        loadProbe(mgr)
        assertTrue(probe(mgr, "read", sentinelFile.absolutePath).startsWith("READ_DENIED:"), "main thread should be denied")
        val threadRead = probe(mgr, "read_thread", sentinelFile.absolutePath)
        assertTrue(threadRead.startsWith("READ_DENIED:"), "new Java thread should inherit Landlock denial: $threadRead")
        val many = probe(mgr, "read_many_threads", sentinelFile.absolutePath)
        assertTrue(many.split(",").isNotEmpty() && many.split(",").all { it.startsWith("READ_DENIED:") }, "all concurrent threads denied: $many")
    }

    @Test
    fun `landlock denies plugin-thread write to protected writable bind`() {
        val mgr = startManager(WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED, extraBinds = listOf(sentinelWritableDir to true))
        loadProbe(mgr)
        val target = File(sentinelWritableDir, "thread-write.txt").absolutePath
        val res = probe(mgr, "write_thread", target)
        assertTrue(res.startsWith("WRITE_DENIED:"), "plugin-created thread should be denied: $res")
        assertFalse(File(target).exists(), "denied thread write must not create file")
    }

    @Test
    fun `fd audit detects deliberately leaked host descriptor - positive control`() {
        // Positive control for the fd-isolation check (must stay alongside it):
        // same wrapper-injected, deliberately non-CLOEXEC host fd (bash `exec 97<file`
        // keeps the descriptor across exec), but launched through plain bwrap WITHOUT
        // the landlock_exec helper — so nothing closes the fd and the secret is
        // genuinely readable inside the sandbox. The audit MUST detect the marker,
        // proving the strengthened check is not vacuous: if this test ever fails,
        // the detection mechanism itself is broken.
        val hostSecret = temp.resolve("host-fd-secret-control.txt").toFile().apply { writeText("HOST_FD_SECRET") }
        val wrapper = temp.resolve("fd-wrapper-control.sh").toFile().apply {
            // bash fd opened this way has no FD_CLOEXEC: it survives exec by design.
            writeText("#!/usr/bin/env bash\nset -euo pipefail\nexec 97<\"${hostSecret.absolutePath}\"\nexec \"$@\"\n")
            setExecutable(true)
        }
        val baseLauncher = LinuxBubblewrapWorkerLauncher()
        val cfg = WorkerLaunchConfig(
            classpath = testClasspath(),
            programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
            handshakeTimeout = Duration.ofSeconds(10),
            shutdownTimeout = Duration.ofSeconds(3),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_SANDBOXED,
            sandboxStagingRoot = stagingRoot.canonicalFile,
            sandboxLauncher = object : WorkerSandboxLauncher {
                override val mode = WorkerExecutionMode.LINUX_BUBBLEWRAP_SANDBOXED
                override fun prepare(
                    javaCommand: String, jvmArgs: List<String>, classpath: List<String>,
                    mainClass: String, programArgs: List<String>, stagingRoot: File?,
                    extraBinds: List<Pair<File, Boolean>>, restrictedProxySocket: File?,
                ): PreparedSandboxCommand {
                    val real = baseLauncher.prepare(javaCommand, jvmArgs, classpath, mainClass, programArgs, stagingRoot, extraBinds, restrictedProxySocket)
                    return real.copy(command = listOf(wrapper.absolutePath) + real.command)
                }
                override fun cleanup(prepared: PreparedSandboxCommand) = baseLauncher.cleanup(prepared)
            },
        )
        assumeTrue(System.getProperty("os.name").lowercase().contains("linux"), "Linux only")
        assumeTrue(File("/usr/bin/bwrap").canExecute(), "bwrap not available")
        val mgr = WorkerProcessManager(cfg)
        managers += mgr
        mgr.start()
        loadProbe(mgr)

        val audit = probe(mgr, "fd_audit", "97:HOST_FD_SECRET")
        System.err.println("LL_FD_AUDIT_CONTROL $audit")
        assertTrue(audit.contains("marker=true"), "control must demonstrate the audit detects a real host-fd leak: $audit")
        assertTrue(audit.contains("exists=true"), "control fd must be open inside the sandbox: $audit")
        // NOTE: target cannot be asserted to equal the host path — inside the sandbox's
        // PID-namespaced procfs, /proc/self canonically resolves to /proc/<ns-pid>
        // (observed: /proc/2/fd/97). The content marker is the discriminating evidence.
    }

    @Test
    fun `inherited fd is not usable inside landlocked worker`() {
        // Prove an intentionally inherited host-only FD does not survive.
        // Wrapper opens fd 97 on a host file, then execs bwrap chain. landlock_exec closes 3..maxfd before execvp(java).
        val hostSecret = temp.resolve("host-fd-secret.txt").toFile().apply { writeText("HOST_FD_SECRET") }
        val wrapper = temp.resolve("fd-wrapper.sh").toFile().apply {
            writeText("#!/usr/bin/env bash\nset -euo pipefail\nexec 97<\"${hostSecret.absolutePath}\"\nexec \"$@\"\n")
            setExecutable(true)
        }
        val baseLauncher = LinuxLandlockWorkerLauncher()
        val cfg = WorkerLaunchConfig(
            classpath = testClasspath(),
            programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
            handshakeTimeout = Duration.ofSeconds(10),
            shutdownTimeout = Duration.ofSeconds(3),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED,
            sandboxStagingRoot = stagingRoot.canonicalFile,
            sandboxLauncher = object : WorkerSandboxLauncher {
                override val mode = WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED
                override fun prepare(
                    javaCommand: String, jvmArgs: List<String>, classpath: List<String>,
                    mainClass: String, programArgs: List<String>, stagingRoot: File?,
                    extraBinds: List<Pair<File, Boolean>>, restrictedProxySocket: File?,
                ): PreparedSandboxCommand {
                    val real = baseLauncher.prepare(javaCommand, jvmArgs, classpath, mainClass, programArgs, stagingRoot, extraBinds, restrictedProxySocket)
                    return real.copy(command = listOf(wrapper.absolutePath) + real.command)
                }
                override fun cleanup(prepared: PreparedSandboxCommand) = baseLauncher.cleanup(prepared)
            },
        )
        assumeTrue(System.getProperty("os.name").lowercase().contains("linux"), "Linux only")
        assumeTrue(File("/usr/bin/bwrap").canExecute(), "bwrap not available")
        assumeTrue(File("/usr/bin/cc").exists() || File("/usr/bin/gcc").exists(), "cc needed")
        val mgr = WorkerProcessManager(cfg)
        managers += mgr
        mgr.start()
        loadProbe(mgr)

        val fdExists = probe(mgr, "fd_exists", "97")
        assertFalse(fdExists.contains("HOST_FD_SECRET"), "inherited host fd must not expose host secret: $fdExists")
        // Content-based invariant: whatever occupies fd number 97 at any moment must never be
        // (or resolve to) the host secret file. A number-blind FD_READ_DENIED assertion was a
        // false-positive generator: the worker JVM legitimately opens its own transient fds,
        // and any of them can occupy number 97 by the time a later probe runs — that is not
        // a leak. landlock_exec closes 3..maxfd before execvp; probe repeated to sample
        // across transient fd churn.
        repeat(10) { i ->
            val audit = probe(mgr, "fd_audit", "97:HOST_FD_SECRET")
            System.err.println("LL_FD_AUDIT probe=$i $audit")
            assertFalse(
                audit.contains("marker=true"),
                "host secret content readable via fd 97 at probe $i: $audit",
            )
        }
        // Sanity: the audit actually sees the worker's fd table (not a vacuous pass).
        val sample = probe(mgr, "fd_audit", "97:HOST_FD_SECRET")
        assertTrue(sample.contains("openfds="), "audit returned no fd-table evidence: $sample")
    }
}
