package com.example.cloudstream.desktop.worker

import com.example.cloudstream.desktop.worker.fixture.SandboxProbePlugin
import com.example.cloudstream.desktop.worker.fixture.SandboxProbeProvider
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * D5a: actual host-process shutdown integration.
 * Uses a disposable JVM fixture that wires [DesktopWorkerLifecycle] the same way production does.
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class DesktopWorkerLifecycleShutdownTest {
    private val tempDirs = mutableListOf<File>()

    @BeforeEach
    fun setUp() {}
    @AfterEach
    fun tearDown() { tempDirs.asReversed().forEach { runCatching { it.deleteRecursively() } } }

    private fun assumeLinux() { assumeTrue(System.getProperty("os.name").lowercase().contains("linux")) }
    private fun hasBwrap(): Boolean = File("/usr/bin/bwrap").canExecute()
    private fun hasSystemdRun(): Boolean = File("/usr/bin/systemd-run").canExecute()
    private fun testClasspath(): List<String> = System.getProperty("java.class.path").split(File.pathSeparator).filter { it.isNotBlank() }

    private fun fixtureJar(): File {
        val jarFile = Files.createTempFile("d5a-probe", ".jar").toFile(); tempDirs += jarFile
        java.util.jar.JarOutputStream(Files.newOutputStream(jarFile.toPath())).use { jos ->
            val manifest = """{"name":"FixturePlugin","pluginClassName":"com.example.cloudstream.desktop.worker.fixture.SandboxProbePlugin","version":1,"requiresResources":false}"""
            jos.putNextEntry(java.util.jar.JarEntry("manifest.json")); jos.write(manifest.toByteArray()); jos.closeEntry()
            for ((entry, clazz) in listOf(
                "com/example/cloudstream/desktop/worker/fixture/SandboxProbePlugin.class" to SandboxProbePlugin::class.java,
                "com/example/cloudstream/desktop/worker/fixture/SandboxProbeProvider.class" to SandboxProbeProvider::class.java,
            )) { jos.putNextEntry(java.util.jar.JarEntry(entry)); jos.write(clazz.classLoader.getResourceAsStream(entry)!!.readBytes()); jos.closeEntry() }
        }
        return jarFile
    }

    private fun scopeState(unit: String): Map<String, String> {
        return try {
            val p = ProcessBuilder("systemctl", "--user", "show", unit, "--property=ActiveState,SubState,ControlGroup,MainPID")
                .redirectErrorStream(true).start()
            val out = runCatching { p.inputStream.bufferedReader().readText() }.getOrDefault("")
            p.waitFor(5, TimeUnit.SECONDS)
            out.lineSequence().filter { it.contains('=') }.associate { val (k,v)=it.split("=", limit=2); k.trim() to v.trim() }
        } catch (_: Throwable) { emptyMap() }
    }

    private fun cgroupProcs(controlGroup: String): List<String> {
        if (controlGroup.isBlank() || controlGroup == "/") return emptyList()
        val f = File("/sys/fs/cgroup$controlGroup/cgroup.procs")
        if (!f.exists()) return emptyList()
        return f.readLines().filter { it.isNotBlank() }
    }

    private fun isAlive(pid: Long): Boolean = ProcessHandle.of(pid).map { it.isAlive }.orElse(false)
    private fun startTicks(pid: Long): String = runCatching {
        val stat = File("/proc/$pid/stat").readText()
        stat.substringAfterLast(") ").trim().split(Regex("\\s+")).getOrNull(19) ?: ""
    }.getOrDefault("")

    private data class Identity(
        val appPid: Long, val appStart: Long, val workerPid: Long, val workerStart: Long,
        val sandboxChildPid: String, val hostSleepChildPid: Long?, val hostSleepChildStartTicks: String,
        val unit: String, val cg: String, val cgProcs: List<String>, val raw: String
    )

    private fun parseIdentity(line: String): Identity {
        fun v(key: String) = Regex("""$key=([^\s]+)""").find(line)?.groupValues?.get(1) ?: ""
        return Identity(
            appPid = v("appPid").toLong(),
            appStart = v("appStart").toLong(),
            workerPid = v("workerPid").toLong(),
            workerStart = v("workerStart").toLong(),
            sandboxChildPid = v("sandboxChildPid"),
            hostSleepChildPid = v("hostSleepChildPid").toLongOrNull()?.takeIf { it > 0 },
            hostSleepChildStartTicks = v("hostSleepChildStartTicks"),
            unit = v("unit"),
            cg = v("cg"),
            cgProcs = v("cgProcs").split(",").filter { it.isNotBlank() },
            raw = line,
        )
    }

    private fun startFixture(mode: String, unit: String): Pair<Process, Identity> {
        val stagingRoot = Files.createTempDirectory("d5a-stage").toFile(); tempDirs += stagingRoot
        val jar = fixtureJar()
        val staged = WorkerArtifactStager.stageJar(jar, stagingRoot)
        val cmd = mutableListOf(
            WorkerProcessManager.defaultJavaCommand(),
            "-Xlog:all=warning:stderr",
            "-cp", testClasspath().joinToString(File.pathSeparator),
            "com.example.cloudstream.desktop.worker.DesktopWorkerLifecycleFixture",
            "--mode=$mode",
            "--staging-root=${stagingRoot.absolutePath}",
            "--fixture-jar=${staged.stagedPath.toAbsolutePath()}",
            "--unit=$unit",
        )
        val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
        // Read identity line (with timeout).
        val reader = proc.inputStream.bufferedReader()
        var identityLine: String? = null
        val deadline = System.currentTimeMillis() + 60_000
        while (System.currentTimeMillis() < deadline) {
            val line = runCatching { reader.readLine() }.getOrNull() ?: break
            println("D5a fixture[$mode]: $line")
            if (line.startsWith("IDENTITY ")) { identityLine = line; break }
        }
        assertNotNull(identityLine, "fixture did not emit IDENTITY (mode=$mode)")
        // Drain remaining output in background to avoid blocking.
        Thread({
            runCatching { reader.forEachLine { println("D5a fixture[$mode] tail: $it") } }
        }, "d5a-drain-$mode").apply { isDaemon = true }.start()
        return proc to parseIdentity(identityLine!!)
    }

    private fun waitForExit(proc: Process, seconds: Long): Boolean = proc.waitFor(seconds, TimeUnit.SECONDS)

    private fun assertCleanupAfterShutdown(id: Identity, label: String, appExitCode: Int?) {
        // After production shutdown: capture evidence first.
        val childAliveAfter = id.hostSleepChildPid?.let { isAlive(it) } ?: false
        val childTicksAfter = id.hostSleepChildPid?.let { startTicks(it) } ?: ""
        val workerAliveAfter = isAlive(id.workerPid)
        val appAliveAfter = isAlive(id.appPid)
        val procsAfter = cgroupProcs(id.cg)
        val st = scopeState(id.unit)
        println("D5a $label AFTER appAlive=$appAliveAfter workerAlive=$workerAliveAfter childAlive=$childAliveAfter childTicksAfter=$childTicksAfter procsAfter=$procsAfter scope=$st appExit=$appExitCode unit=${id.unit} cg=${id.cg}")
        // Safety kill only after evidence capture.
        if (id.hostSleepChildPid != null && isAlive(id.hostSleepChildPid)) {
            println("D5a $label SAFETY_KILL childPid=${id.hostSleepChildPid} (post-evidence only)")
            ProcessHandle.of(id.hostSleepChildPid).ifPresent { it.destroyForcibly() }
        }
        assertFalse(appAliveAfter, "host app process must be gone: ${id.appPid}")
        assertFalse(workerAliveAfter, "worker process must be gone: ${id.workerPid}")
        assertFalse(childAliveAfter, "worker descendant must be gone after production shutdown: ${id.hostSleepChildPid}")
        assertTrue(procsAfter.isEmpty(), "cgroup must be empty after production shutdown: $procsAfter (unit=${id.unit})")
        val active = st["ActiveState"] ?: ""
        assertTrue(active == "inactive" || active == "failed" || active.isBlank(), "scope must be inactive/failed/gone: $st")
    }

    @Test
    fun `normal lifecycle termination cleans worker scope and descendants`() {
        assumeLinux(); assumeTrue(hasBwrap() && hasSystemdRun())
        val unit = "cs-d5a-normal-${System.nanoTime()}.scope"
        val (proc, id) = startFixture("normal", unit)
        println("D5a normal BEFORE identity=$id")
        assertTrue(isAlive(id.appPid), "fixture app must be alive before shutdown")
        assertTrue(isAlive(id.workerPid), "worker must be alive before shutdown")
        assertNotNull(id.hostSleepChildPid, "host sleep child must be identified: $id")
        assertTrue(isAlive(id.hostSleepChildPid!!), "child must be alive before shutdown")
        assertTrue(id.cgProcs.contains(id.workerPid.toString()), "worker pid in cgroup before: ${id.cgProcs}")
        assertTrue(id.cgProcs.contains(id.hostSleepChildPid.toString()), "child pid in cgroup before: ${id.cgProcs}")

        // Trigger normal lifecycle termination (fixture closes lifecycle then exits).
        proc.outputStream.bufferedWriter().apply { write("EXIT\n"); flush() }
        val exited = waitForExit(proc, 30)
        val exitCode = if (exited) proc.exitValue() else null
        if (!exited) { proc.destroyForcibly(); waitForExit(proc, 5) }
        assertTrue(exited, "fixture must exit normally")
        assertEquals(0, exitCode, "fixture normal exit code")

        assertCleanupAfterShutdown(id, "normal", exitCode)
    }

    @Test
    fun `jvm sigterm shutdown hook cleans worker scope and descendants`() {
        assumeLinux(); assumeTrue(hasBwrap() && hasSystemdRun())
        val unit = "cs-d5a-sigterm-${System.nanoTime()}.scope"
        val (proc, id) = startFixture("sigterm", unit)
        println("D5a sigterm BEFORE identity=$id")
        assertTrue(isAlive(id.appPid), "fixture app must be alive before SIGTERM")
        assertTrue(isAlive(id.workerPid), "worker must be alive before SIGTERM")
        assertNotNull(id.hostSleepChildPid, "host sleep child must be identified: $id")
        assertTrue(isAlive(id.hostSleepChildPid!!), "child must be alive before SIGTERM")

        // Trigger actual normal JVM termination request (SIGTERM) -> shutdown hook.
        proc.destroy() // SIGTERM
        val exited = waitForExit(proc, 30)
        val exitCode = if (exited) proc.exitValue() else null
        if (!exited) { proc.destroyForcibly(); waitForExit(proc, 5) }
        assertTrue(exited, "fixture must exit after SIGTERM")

        assertCleanupAfterShutdown(id, "sigterm", exitCode)
        // Do not claim SIGKILL/power-loss; this is SIGTERM only.
    }
}
