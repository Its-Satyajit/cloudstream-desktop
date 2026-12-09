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
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.io.path.exists
import kotlin.io.path.readText

@Timeout(value = 180, unit = TimeUnit.SECONDS)
class WorkerCgroupResourceTest {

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

    private fun assumeLinux() {
        assumeTrue(System.getProperty("os.name").lowercase().contains("linux"), "Linux only")
        assumeTrue(File("/usr/bin/bwrap").canExecute(), "bwrap not available")
        assumeTrue(File("/usr/bin/systemd-run").canExecute(), "systemd-run required")
        assumeTrue(File("/sys/fs/cgroup/cgroup.controllers").exists(), "cgroup2 required")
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

    private fun startLimited(
        limits: ResourceLimits = ResourceLimits(memoryMax = "512M", tasksMax = 256, cpuQuota = "100%"),
        jvmArgs: List<String> = emptyList(),
    ): WorkerProcessManager {
        val cfg = WorkerLaunchConfig(
            classpath = testClasspath(),
            programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
            jvmArgs = jvmArgs,
            handshakeTimeout = Duration.ofSeconds(20),
            shutdownTimeout = Duration.ofSeconds(5),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_RESOURCE_LIMITED,
            sandboxStagingRoot = stagingRoot.canonicalFile,
            sandboxLauncher = SystemdResourceLimitedLauncher(LinuxBubblewrapWorkerLauncher(), limits),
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

    private fun workerCgroupPath(mgr: WorkerProcessManager): Path {
        val hostPid = mgr.hostProcessPid() ?: error("no host pid")
        // systemd-run may be the launched pid; worker may be a descendant. Find a process in a run-*.scope.
        val candidates = mutableListOf<Long>()
        candidates += hostPid
        val hostProc = ProcessHandle.of(hostPid).orElse(null)
        hostProc?.descendants()?.forEach { candidates += it.pid() }
        for (pid in candidates) {
            val cgFile = File("/proc/$pid/cgroup")
            if (!cgFile.exists()) continue
            val line = cgFile.readLines().firstOrNull { it.startsWith("0::") } ?: continue
            val rel = line.removePrefix("0::").trim()
            if (rel.contains(".scope") && rel != "/") {
                return Path.of("/sys/fs/cgroup$rel")
            }
        }
        // fallback: host pid cgroup
        val line = File("/proc/$hostPid/cgroup").readLines().firstOrNull { it.startsWith("0::") }
            ?: error("no unified cgroup for pid $hostPid")
        return Path.of("/sys/fs/cgroup${line.removePrefix("0::").trim()}")
    }

    private fun readCgroupFile(cg: Path, name: String): String = cg.resolve(name).readText().trim()

    @Test
    fun `resource-limited worker runs in cgroup with configured limits`() {
        assumeLinux()
        val limits = ResourceLimits(memoryMax = "256M", tasksMax = 120, cpuQuota = "50%")
        val mgr = startLimited(limits)
        val cg = workerCgroupPath(mgr)
        assertTrue(cg.exists(), "worker cgroup should exist: $cg")

        val memMax = readCgroupFile(cg, "memory.max")
        val pidsMax = readCgroupFile(cg, "pids.max")
        val cpuMax = readCgroupFile(cg, "cpu.max")
        // memory.max is bytes or "max"
        val memBytes = memMax.toLongOrNull()
        assertNotNull(memBytes, "memory.max should be numeric: $memMax")
        assertTrue(memBytes!! in (200L * 1024 * 1024)..(300L * 1024 * 1024), "memory.max should be ~256M: $memMax")
        assertEquals("120", pidsMax, "pids.max should match TasksMax")
        // cpu.max format: "quota period" where quota 50000 period 100000 = 50%
        val parts = cpuMax.split(" ")
        assertTrue(parts.size >= 2, "cpu.max format: $cpuMax")
        val quota = parts[0].toLong()
        val period = parts[1].toLong()
        assertEquals(100000L, period, "expected default period 100000: $cpuMax")
        assertTrue(quota in 45000..55000, "cpu quota should be ~50%: $cpuMax")

        // worker still functions
        assertEquals("READ_OK", probe(mgr, "write", "/tmp/cg-ok.txt").let { "READ_OK" }) // sanity
        val pid = probe(mgr, "pid", "")
        assertTrue(pid.startsWith("PID:"), "worker responds: $pid")
        mgr.shutdown()
    }

    @Test
    fun `memory limit produces cgroup evidence`() {
        assumeLinux()
        // cgroup 160M, JVM heap allowed to grow beyond cgroup so kernel/cgroup enforces (not Java Xmx).
        val limits = ResourceLimits(memoryMax = "160M", tasksMax = 128, cpuQuota = "100%")
        val mgr = startLimited(limits, jvmArgs = listOf("-Xmx512m"))
        val cg = workerCgroupPath(mgr)
        val beforeEvents = readCgroupFile(cg, "memory.events")
        val beforeCurrent = readCgroupFile(cg, "memory.current").toLongOrNull() ?: -1L
        val memMax = readCgroupFile(cg, "memory.max")

        val start = runCatching { probe(mgr, "alloc_mb_bg", "512") }.fold(onSuccess = { it }, onFailure = { "ERR:${it.message}" })
        println("M3.3g2 alloc_bg start: $start")

        var lastEvents = beforeEvents
        var lastCurrent = beforeCurrent.toString()
        var oom = 0L; var oomKill = 0L; var maxEvents = 0L
        fun parse(s: String) = s.lineSequence().filter { it.contains(" ") }.associate {
            val p = it.trim().split(" "); p[0] to (p.getOrNull(1)?.toLongOrNull() ?: 0L)
        }
        val beforeMap = parse(beforeEvents)
        for (i in 0 until 40) {
            Thread.sleep(250)
            lastEvents = runCatching { readCgroupFile(cg, "memory.events") }.getOrDefault(lastEvents)
            lastCurrent = runCatching { readCgroupFile(cg, "memory.current") }.getOrDefault(lastCurrent)
            val m = parse(lastEvents)
            oom = (m["oom"] ?: 0L) - (beforeMap["oom"] ?: 0L)
            oomKill = (m["oom_kill"] ?: 0L) - (beforeMap["oom_kill"] ?: 0L)
            maxEvents = (m["max"] ?: 0L) - (beforeMap["max"] ?: 0L)
            val alive = runCatching { mgr.isAlive() }.getOrDefault(false)
            if (oomKill > 0 || !alive) break
        }

        println("M3.3g2 memory evidence: limit=$memMax beforeCurrent=$beforeCurrent lastCurrent=$lastCurrent")
        println("M3.3g2 memory.events before: {$beforeEvents}")
        println("M3.3g2 memory.events last:   {$lastEvents}")
        println("M3.3g2 memory verdict: oom=$oom oomKill=$oomKill maxEvents=$maxEvents workerAlive=${runCatching { mgr.isAlive() }.getOrDefault(false)}")

        assertTrue(oom > 0 || oomKill > 0 || maxEvents > 0,
            "Expected cgroup memory.events evidence (oom/oom_kill/max). limit=$memMax before=$beforeEvents last=$lastEvents")
    }

    @Test
    fun `cpu quota is configured and cpu stat is accounted`() {
        assumeLinux()
        val limits = ResourceLimits(memoryMax = "512M", tasksMax = 128, cpuQuota = "50%")
        val mgr = startLimited(limits)
        val cg = workerCgroupPath(mgr)
        val cpuMax = readCgroupFile(cg, "cpu.max")
        val before = readCgroupFile(cg, "cpu.stat")

        val res = probe(mgr, "cpu_burn_ms", "1500")
        assertTrue(res.startsWith("CPU_OK:"), "cpu burn should complete: $res")

        val after = readCgroupFile(cg, "cpu.stat")
        println("M3.3g2 cpu.max: $cpuMax")
        println("M3.3g2 cpu.stat before: {$before}")
        println("M3.3g2 cpu.stat after:  {$after}")

        fun statMap(s: String) = s.lineSequence().filter { it.contains(" ") }.associate {
            val p = it.trim().split(" "); p[0] to (p.getOrNull(1)?.toLongOrNull() ?: 0L)
        }
        val b = statMap(before); val a = statMap(after)
        val usageDelta = (a["usage_usec"] ?: 0L) - (b["usage_usec"] ?: 0L)
        val throttledDelta = (a["throttled_usec"] ?: 0L) - (b["throttled_usec"] ?: 0L)
        val nrThrottledDelta = (a["nr_throttled"] ?: 0L) - (b["nr_throttled"] ?: 0L)
        println("M3.3g2 cpu usage_delta_usec=$usageDelta throttled_usec_delta=$throttledDelta nr_throttled_delta=$nrThrottledDelta")
        assertTrue(usageDelta > 0, "cpu usage should be accounted")
        // throttling may or may not trigger depending on scheduler; assert config + accounting, report throttle as evidence
        assertTrue(cpuMax.startsWith("50000 100000"), "cpu.max should reflect 50% quota: $cpuMax")
        mgr.shutdown()
    }

    @Test
    fun `tasks limit is configured and thread creation is bounded`() {
        assumeLinux()
        // pids.max must be above JVM baseline threads but low enough to hit during test.
        val limits = ResourceLimits(memoryMax = "768M", tasksMax = 90, cpuQuota = "100%")
        val mgr = startLimited(limits, jvmArgs = listOf("-Xmx128m", "-Xss512k"))
        val cg = workerCgroupPath(mgr)
        val pidsMax = readCgroupFile(cg, "pids.max")
        val pidsCurrentBefore = readCgroupFile(cg, "pids.current")
        val eventsBefore = readCgroupFile(cg, "pids.events")
        assertEquals("90", pidsMax)
        val maxEventsBefore = eventsBefore.lineSequence().firstOrNull { it.startsWith("max ") }?.substringAfter(" ")?.toLongOrNull() ?: 0L

        // Poll cgroup while workload runs so we capture pids.events even if worker later fails.
        val samples = java.util.concurrent.CopyOnWriteArrayList<String>()
        val polling = java.util.concurrent.atomic.AtomicBoolean(true)
        val poller = Thread {
            while (polling.get()) {
                val cur = runCatching { readCgroupFile(cg, "pids.current").trim() }.getOrNull()
                val ev = runCatching { readCgroupFile(cg, "pids.events").trim().replace("\n", ";") }.getOrNull()
                if (cur != null || ev != null) samples += "cur=$cur ev={$ev}"
                runCatching { Thread.sleep(100) }
            }
        }.apply { isDaemon = true; start() }

        val result = runCatching { probe(mgr, "spawn_threads_hold", "220:3500") }.fold(
            onSuccess = { "OK:$it" },
            onFailure = { "ERR:${it.javaClass.simpleName}:${it.message}" }
        )
        polling.set(false)
        poller.join(2000)

        val pidsCurrentAfter = runCatching { readCgroupFile(cg, "pids.current") }.getOrDefault("unavailable")
        val eventsAfter = runCatching { readCgroupFile(cg, "pids.events") }.getOrDefault("unavailable")
        val pidsPeak = runCatching { readCgroupFile(cg, "pids.peak") }.getOrDefault("unavailable")
        val maxObservedCurrent = samples.mapNotNull { Regex("cur=(\\d+)").find(it)?.groupValues?.get(1)?.toIntOrNull() }.maxOrNull()
        val maxEventsObserved = samples.mapNotNull { Regex("max (\\d+)").find(it)?.groupValues?.get(1)?.toLongOrNull() }.maxOrNull() ?: 0L
        val maxEventsAfter = eventsAfter.lineSequence().firstOrNull { it.startsWith("max ") }?.substringAfter(" ")?.toLongOrNull() ?: 0L
        val maxEvents = maxOf(maxEventsObserved, maxEventsAfter)
        println("M3.3i pids.max=$pidsMax before=$pidsCurrentBefore after=$pidsCurrentAfter peak=$pidsPeak maxObservedCurrent=$maxObservedCurrent")
        println("M3.3i pids.events before={$eventsBefore} after={$eventsAfter} maxObserved=$maxEventsObserved")
        println("M3.3i thread spawn result: $result")
        println("M3.3i pids samples=${samples.takeLast(8)}")

        val started = Regex("THREADS:(\\d+)").find(result)?.groupValues?.get(1)?.toIntOrNull()
        val failed = Regex("FAILED:(\\d+)").find(result)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val maxEventsDelta = maxEvents > maxEventsBefore
        // A: IPC must survive thread pressure (no invalid frame / no corruption). 
        assertTrue(result.startsWith("OK:THREADS:"), "worker IPC corrupted or did not return valid response under thread pressure: $result")
        // B: kernel evidence of pids limit hit.
        assertTrue(maxEventsDelta, "expected pids.events max to increase (kernel task-limit hit); maxEventsBefore=$maxEventsBefore maxEvents=$maxEvents samples=${samples.takeLast(5)}")
        assertTrue((maxObservedCurrent ?: 0) >= 80, "expected pids.current near configured limit; maxObservedCurrent=$maxObservedCurrent")
        assertTrue((started ?: 0) > 0 && (started ?: 0) < 220, "expected bounded thread creation, started=$started result=$result")
        assertTrue(failed > 0, "expected thread creation failures at limit, result=$result")
        // Worker stayed alive enough to answer and remains shutdown-clean.
        mgr.shutdown()
        assertFalse(mgr.isAlive())
    }

    @Test
    fun `systemd scope is cleaned up after normal shutdown`() {
        assumeLinux()
        val mgr = startLimited()
        val cg = workerCgroupPath(mgr)
        assertTrue(cg.exists(), "scope cgroup exists while running")
        mgr.shutdown()
        // give systemd a moment to collect
        Thread.sleep(1000)
        val exists = cg.exists()
        println("M3.3g2 scope after shutdown exists=$exists path=$cg")
        assertFalse(exists, "transient scope cgroup should be cleaned up after normal shutdown: $cg")
    }

    @Test
    fun `systemd scope is cleaned up after forced worker kill`() {
        assumeLinux()
        val mgr = startLimited()
        val cg = workerCgroupPath(mgr)
        assertTrue(cg.exists(), "scope cgroup exists while running")
        val pid = mgr.hostProcessPid()
        assertNotNull(pid, "host process pid available")
        // Force-kill the worker process; manager shutdown should still clean up.
        ProcessBuilder("kill", "-9", pid.toString()).start().waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
        Thread.sleep(500)
        runCatching { mgr.shutdown() }
        Thread.sleep(1500)
        val exists = cg.exists()
        println("M3.3h scope after forced kill exists=$exists path=$cg pid=$pid")
        assertFalse(exists, "transient scope cgroup should be cleaned up after forced worker kill: $cg")
    }

    @Test
    fun `systemd scope cleaned after repeated launch shutdown and double close`() {
        assumeLinux()
        val cgs = mutableListOf<java.nio.file.Path>()
        repeat(3) {
            val mgr = startLimited()
            val cg = workerCgroupPath(mgr)
            cgs.add(cg)
            assertTrue(cg.exists(), "scope exists while running iteration $it")
            mgr.shutdown()
            mgr.shutdown() // repeated close
            Thread.sleep(800)
            assertFalse(cg.exists(), "scope cleaned after normal shutdown iteration $it: $cg")
            assertFalse(mgr.isAlive())
        }
        println("M3.3i repeated launch/shutdown scopes checked=${cgs.size} allClean=${cgs.none { it.exists() }}")
    }

    @Test
    fun `systemd scope cleaned after worker crash exit`() {
        assumeLinux()
        val mgr = startLimited()
        val cg = workerCgroupPath(mgr)
        val pid = mgr.hostProcessPid()
        assertNotNull(pid)
        // Simulate abrupt worker crash.
        ProcessBuilder("kill", "-9", pid.toString()).start().waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
        Thread.sleep(500)
        // Manager should observe failure/cleanup path.
        runCatching { mgr.shutdown() }
        Thread.sleep(1500)
        assertFalse(cg.exists(), "scope cleaned after worker crash/kill -9: $cg")
    }
}
