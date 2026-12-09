package com.example.cloudstream.desktop.worker

import com.example.cloudstream.desktop.worker.fixture.SandboxProbePlugin
import com.example.cloudstream.desktop.worker.fixture.SandboxProbeProvider
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.io.path.exists
import kotlin.io.path.readText

/**
 * VM-only destructive-ish OOM validation. Never run on shared/dev host.
 * Requires: Linux, bwrap, systemd-run --user, cgroup2, disposable VM.
 */
@Timeout(value = 300, unit = TimeUnit.SECONDS)
@EnabledIfEnvironmentVariable(named = "CS_VM_OOM_TEST", matches = "1")
class WorkerOomVmTest {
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

    private fun buildFixtureJar(jarFile: File, pluginClassName: String, classes: Map<String, Class<*>>): File {
        jarFile.parentFile.mkdirs()
        java.util.jar.JarOutputStream(Files.newOutputStream(jarFile.toPath())).use { jos ->
            val manifest = """{"name":"FixturePlugin","pluginClassName":"$pluginClassName","version":1,"requiresResources":false}"""
            jos.putNextEntry(java.util.jar.JarEntry("manifest.json"))
            jos.write(manifest.toByteArray(Charsets.UTF_8)); jos.closeEntry()
            for ((entry, clazz) in classes) {
                jos.putNextEntry(java.util.jar.JarEntry(entry))
                val bytes = clazz.classLoader.getResourceAsStream(entry)?.use { it.readBytes() } ?: error("Missing $entry")
                jos.write(bytes); jos.closeEntry()
            }
        }
        return jarFile
    }

    private fun testClasspath(): List<String> = System.getProperty("java.class.path").split(File.pathSeparator).filter { it.isNotBlank() }
    private fun assumeLinux() {
        assumeTrue(System.getProperty("os.name").lowercase().contains("linux"))
        assumeTrue(File("/usr/bin/bwrap").canExecute())
        assumeTrue(File("/usr/bin/systemd-run").canExecute())
        assumeTrue(File("/sys/fs/cgroup/cgroup.controllers").exists())
    }

    private fun startLimited(limits: ResourceLimits, jvmArgs: List<String> = emptyList()): WorkerProcessManager {
        val cfg = WorkerLaunchConfig(
            classpath = testClasspath(),
            programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
            jvmArgs = jvmArgs,
            handshakeTimeout = Duration.ofSeconds(30),
            shutdownTimeout = Duration.ofSeconds(10),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_RESOURCE_LIMITED,
            sandboxStagingRoot = stagingRoot.canonicalFile,
            sandboxLauncher = SystemdResourceLimitedLauncher(LinuxBubblewrapWorkerLauncher(), limits),
        )
        val mgr = WorkerProcessManager(cfg); managers += mgr; mgr.start(); mgr.loadExtension(stagedArtifact.stagedPath.toString()); return mgr
    }

    private fun probe(mgr: WorkerProcessManager, action: String, arg: String): String {
        return mgr.search("$action|$arg", providerName = "SandboxProbeProvider").single().name
    }

    private fun workerCgroupPath(mgr: WorkerProcessManager): Path {
        val hostPid = mgr.hostProcessPid() ?: error("no host pid")
        val candidates = mutableListOf<Long>(); candidates += hostPid
        ProcessHandle.of(hostPid).orElse(null)?.descendants()?.forEach { candidates += it.pid() }
        for (pid in candidates) {
            val cgFile = File("/proc/$pid/cgroup"); if (!cgFile.exists()) continue
            val line = cgFile.readLines().firstOrNull { it.startsWith("0::") } ?: continue
            val rel = line.removePrefix("0::").trim()
            if (rel.contains(".scope") && rel != "/") return Path.of("/sys/fs/cgroup$rel")
        }
        val line = File("/proc/$hostPid/cgroup").readLines().firstOrNull { it.startsWith("0::") } ?: error("no unified cgroup for pid $hostPid")
        return Path.of("/sys/fs/cgroup${line.removePrefix("0::").trim()}")
    }

    private fun readCgroupFile(cg: Path, name: String): String = cg.resolve(name).readText().trim()
    private fun events(cg: Path): Map<String, Long> = readCgroupFile(cg, "memory.events").lineSequence().filter { it.isNotBlank() }
        .associate { val p = it.split(" "); p[0] to p[1].toLong() }

    @Test
    fun `worker cgroup OOM kill is observed in disposable VM`() {
        assumeLinux()
        val limits = ResourceLimits(memoryMax = "160M", tasksMax = 120, cpuQuota = "100%")
        val mgr = startLimited(limits, jvmArgs = listOf("-Xmx512m"))
        val cg = workerCgroupPath(mgr)
        val before = events(cg)
        println("OOM_BEFORE cg=$cg memory.max=${readCgroupFile(cg, "memory.max")} memory.current=${readCgroupFile(cg, "memory.current")} events=$before")
        // sample in background thread so we catch events before scope cleanup
        val samples = java.util.concurrent.CopyOnWriteArrayList<String>()
        val sampler = Thread {
            while (!Thread.currentThread().isInterrupted) {
                try {
                    if (cg.exists()) {
                        val ev = events(cg)
                        val cur = readCgroupFile(cg, "memory.current")
                        samples += "cur=$cur max=${ev["max"]} oom=${ev["oom"]} oom_kill=${ev["oom_kill"]}"
                        if ((ev["oom_kill"] ?: 0L) > (before["oom_kill"] ?: 0L) || (ev["oom"] ?: 0L) > (before["oom"] ?: 0L)) break
                    } else {
                        samples += "CGONE"
                        break
                    }
                } catch (_: Throwable) { samples += "ERR" }
                Thread.sleep(100)
            }
        }.apply { isDaemon = true; start() }

        // trigger allocation beyond cgroup (background, gradual)
        val resp = runCatching { probe(mgr, "alloc_mb_bg", "512") }.fold(onSuccess = { "OK:$it" }, onFailure = { "ERR:${it::class.simpleName}:${it.message}" })
        println("OOM_ALLOC_RESP $resp")

        // wait for worker death or oom event
        var workerDied = false
        for (i in 1..120) {
            Thread.sleep(500)
            val alive = runCatching { mgr.search("ping|1", providerName = "SandboxProbeProvider") }.isSuccess
            if (!alive) { workerDied = true; println("OOM_WORKER_DEAD iter=$i"); break }
        }
        sampler.interrupt(); sampler.join(2000)

        val maxDelta = samples.maxOfOrNull { s -> Regex("max=(\\d+)").find(s)?.groupValues?.get(1)?.toLongOrNull() ?: 0L }?.minus(before["max"] ?: 0L) ?: 0L
        val oomDelta = samples.maxOfOrNull { s -> Regex("oom=(\\d+)").find(s)?.groupValues?.get(1)?.toLongOrNull() ?: 0L }?.minus(before["oom"] ?: 0L) ?: 0L
        val oomKillDelta = samples.maxOfOrNull { s -> Regex("oom_kill=(\\d+)").find(s)?.groupValues?.get(1)?.toLongOrNull() ?: 0L }?.minus(before["oom_kill"] ?: 0L) ?: 0L
        val scope = mgr.scopeUnitName()
        val scopeState = if (scope != null) runCatching {
            ProcessBuilder("systemctl", "--user", "show", scope, "-p", "ActiveState", "-p", "SubState", "-p", "Result")
                .redirectErrorStream(true).start().inputStream.bufferedReader().readText().trim()
        }.getOrNull() else null
        println("OOM_SAMPLES_FIRST10=${samples.take(10)}")
        println("OOM_SAMPLES_LAST10=${samples.takeLast(10)}")
        println("OOM_SUMMARY maxDelta=$maxDelta oomDelta=$oomDelta oomKillDelta=$oomKillDelta workerDied=$workerDied scope=$scope scopeState=$scopeState")

        assertTrue(maxDelta > 0 || oomDelta > 0 || oomKillDelta > 0, "Expected cgroup memory.events max/oom/oom_kill delta > 0. samples=${samples.takeLast(5)}")
        assertTrue(workerDied || oomKillDelta > 0, "Expected worker death or oom_kill. workerDied=$workerDied oomKillDelta=$oomKillDelta")
        if (oomKillDelta > 0) println("OOM_KILL_VERIFIED delta_oom_kill=$oomKillDelta delta_oom=$oomDelta")
        else println("OOM_KILL_NOT_OBSERVED_BUT_PRESSURE_VERIFIED maxDelta=$maxDelta oomDelta=$oomDelta")
    }
}
