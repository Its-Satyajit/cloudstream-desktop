package com.example.cloudstream.desktop.worker

import com.example.cloudstream.desktop.worker.fixture.SandboxProbePlugin
import com.example.cloudstream.desktop.worker.fixture.SandboxProbeProvider
import com.example.cloudstream.desktop.worker.fixture.FailingInitChildProcessPlugin
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.TimeUnit

/** A main that sleeps forever (no HELLO) for handshake-timeout tests. */
object SleepMain {
    @JvmStatic
    fun main(args: Array<String>) {
        Thread.sleep(60_000)
    }
}

@Timeout(value = 120, unit = TimeUnit.SECONDS)
class WorkerScopeLifecycleTest {
    private val tempDirs = mutableListOf<File>()
    private lateinit var stagingRoot: File
    private lateinit var stagedArtifact: StagedArtifact
    private val managers = mutableListOf<WorkerProcessManager>()

    @BeforeEach
    fun setUp() {
        stagingRoot = Files.createTempDirectory("worker-scope-staging").toFile(); tempDirs += stagingRoot
        stagedArtifact = WorkerArtifactStager.stageJar(fixtureJar(), stagingRoot)
    }
    @AfterEach
    fun tearDown() {
        managers.forEach { runCatching { it.shutdown() } }
        tempDirs.asReversed().forEach { runCatching { it.deleteRecursively() } }
    }

    private fun assumeLinux() { assumeTrue(System.getProperty("os.name").lowercase().contains("linux")) }
    private fun hasBwrap(): Boolean = File("/usr/bin/bwrap").canExecute()
    private fun hasSystemdRun(): Boolean = File("/usr/bin/systemd-run").canExecute()

    private fun fixtureJar(): File {
        val jarFile = Files.createTempFile("scope-probe", ".jar").toFile(); tempDirs += jarFile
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

    private fun testClasspath(): List<String> = System.getProperty("java.class.path").split(File.pathSeparator).filter { it.isNotBlank() }

    private fun scopeState(unit: String): Map<String, String> {
        return try {
            val p = ProcessBuilder("systemctl", "--user", "show", unit, "--property=ActiveState,SubState,ControlGroup,MainPID")
                .redirectErrorStream(true).start()
            val out = runCatching { p.inputStream.bufferedReader().readText() }.getOrDefault("")
            p.waitFor(5, TimeUnit.SECONDS)
            out.lineSequence().filter { it.contains('=') }.associate { val (k,v)=it.split("=", limit=2); k.trim() to v.trim() }
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private fun cgroupProcs(controlGroup: String): List<String> {
        if (controlGroup.isBlank() || controlGroup == "/") return emptyList()
        val f = File("/sys/fs/cgroup$controlGroup/cgroup.procs")
        if (!f.exists()) return emptyList()
        return f.readLines().filter { it.isNotBlank() }
    }

    private fun cleanupEvidence(unit: String, label: String): String {
        // give systemd a moment to collect
        var st = scopeState(unit)
        for (i in 0..20) {
            val active = st["ActiveState"] ?: ""
            val cg = st["ControlGroup"] ?: ""
            val procs = cgroupProcs(cg)
            if ((active == "inactive" || active == "failed" || active.isBlank()) && procs.isEmpty()) break
            Thread.sleep(200)
            st = scopeState(unit)
        }
        val cg = st["ControlGroup"] ?: ""
        val procs = cgroupProcs(cg)
        val msg = "M3.3j SCOPE $label unit=$unit active=${st["ActiveState"]} sub=${st["SubState"]} cg=$cg mainPid=${st["MainPID"]} procs=$procs"
        println(msg)
        return msg
    }

    private fun startLimited(unit: String, javaCommand: String = WorkerProcessManager.defaultJavaCommand(), mainClass: String = "com.example.cloudstream.worker.WorkerMainKt", extraJvmArgs: List<String> = emptyList(), handshake: Duration = Duration.ofSeconds(10)): WorkerProcessManager {
        val launcher = SystemdResourceLimitedLauncher(
            delegate = LinuxBubblewrapWorkerLauncher(),
            limits = ResourceLimits(memoryMax = "256M", tasksMax = 120, cpuQuota = "100%"),
            unitName = unit,
        )
        val cfg = WorkerLaunchConfig(
            javaCommand = javaCommand,
            mainClass = mainClass,
            classpath = testClasspath(),
            jvmArgs = extraJvmArgs,
            programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
            handshakeTimeout = handshake,
            shutdownTimeout = Duration.ofSeconds(5),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_RESOURCE_LIMITED,
            sandboxLauncher = launcher,
            sandboxStagingRoot = stagingRoot.canonicalFile,
        )
        val mgr = WorkerProcessManager(cfg); managers += mgr; return mgr
    }

    @Test
    fun `scope cleaned after invalid java command startup failure`() {
        assumeLinux(); assumeTrue(hasBwrap() && hasSystemdRun())
        val unit = "cs-j1-badjava-${System.nanoTime()}.scope"
        val mgr = startLimited(unit, javaCommand = "/no/such/java")
        val ex = assertThrows(Throwable::class.java) { mgr.start() }
        println("M3.3j bad-java err=${ex.message}")
        val evidence = cleanupEvidence(unit, "bad-java")
        assertTrue(evidence.contains("procs=[]"), "no orphan procs: $evidence")
    }

    @Test
    fun `scope cleaned after handshake timeout`() {
        assumeLinux(); assumeTrue(hasBwrap() && hasSystemdRun())
        val unit = "cs-j1-handshake-${System.nanoTime()}.scope"
        // SleepMain sleeps, never speaks HELLO.
        val mgr = startLimited(unit, mainClass = "com.example.cloudstream.desktop.worker.WorkerScopeLifecycleTest\$SleepMain", handshake = Duration.ofSeconds(2))
        val ex = assertThrows(Throwable::class.java) { mgr.start() }
        println("M3.3j handshake-timeout err=${ex.message}")
        val evidence = cleanupEvidence(unit, "handshake-timeout")
        assertTrue(evidence.contains("procs=[]"), "no orphan procs: $evidence")
    }

    @Test
    fun `scope cleaned after request timeout`() {
        assumeLinux(); assumeTrue(hasBwrap() && hasSystemdRun())
        val unit = "cs-j1-reqtimeout-${System.nanoTime()}.scope"
        val mgr = startLimited(unit)
        mgr.start(); mgr.loadExtension(stagedArtifact.stagedPath.toString())
        val ex = assertThrows(Throwable::class.java) {
            mgr.search("cpu_burn_ms|10000", providerName = "SandboxProbeProvider", requestTimeout = Duration.ofSeconds(2))
        }
        println("M3.3j request-timeout err=${ex.message}")
        // manager may have marked failed; cleanup
        runCatching { mgr.shutdown() }
        val evidence = cleanupEvidence(unit, "request-timeout")
        assertTrue(evidence.contains("procs=[]"), "no orphan procs: $evidence")
    }

    @Test
    fun `scope cleaned after plugin init failure`() {
        assumeLinux(); assumeTrue(hasBwrap() && hasSystemdRun())
        val unit = "cs-j1-initfail-${System.nanoTime()}.scope"
        val mgr = startLimited(unit)
        mgr.start()
        // Bad plugin class name triggers init/load failure response, not worker crash
        val ex = assertThrows(Throwable::class.java) { mgr.loadExtension("/no/such.jar") }
        println("M3.3j init-fail err=${ex.message}")
        runCatching { mgr.shutdown() }
        val evidence = cleanupEvidence(unit, "init-fail")
        assertTrue(evidence.contains("procs=[]"), "no orphan procs: $evidence")
    }

    @Test
    fun `scope cleaned after bwrap startup failure`() {
        assumeLinux(); assumeTrue(hasSystemdRun())
        val unit = "cs-j1-badbwrap-${System.nanoTime()}.scope"
        val launcher = SystemdResourceLimitedLauncher(
            delegate = LinuxBubblewrapWorkerLauncher(bwrapPath = "/no/such/bwrap"),
            limits = ResourceLimits(memoryMax = "256M", tasksMax = 120, cpuQuota = "100%"),
            unitName = unit,
        )
        val cfg = WorkerLaunchConfig(
            classpath = testClasspath(),
            programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
            handshakeTimeout = Duration.ofSeconds(10),
            shutdownTimeout = Duration.ofSeconds(5),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_RESOURCE_LIMITED,
            sandboxLauncher = launcher,
            sandboxStagingRoot = stagingRoot.canonicalFile,
        )
        val mgr = WorkerProcessManager(cfg); managers += mgr
        val ex = assertThrows(Throwable::class.java) { mgr.start() }
        println("M3.3j bad-bwrap err=${ex.message}")
        val evidence = cleanupEvidence(unit, "bad-bwrap")
        assertTrue(evidence.contains("procs=[]"), "no orphan procs: $evidence")
    }

    @Test
    fun `no orphan scope when landlock helper source is missing`() {
        assumeLinux(); assumeTrue(hasBwrap() && hasSystemdRun())
        val unit = "cs-j1-badlandlock-${System.nanoTime()}.scope"
        val badLauncher = LinuxLandlockWorkerLauncher(helperSourcePath = "/no/such/landlock_exec.c")
        val launcher = SystemdResourceLimitedLauncher(
            delegate = badLauncher,
            limits = ResourceLimits(memoryMax = "256M", tasksMax = 120, cpuQuota = "100%"),
            unitName = unit,
        )
        val cfg = WorkerLaunchConfig(
            classpath = testClasspath(),
            programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
            handshakeTimeout = Duration.ofSeconds(10),
            shutdownTimeout = Duration.ofSeconds(5),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED,
            sandboxLauncher = launcher,
            sandboxStagingRoot = stagingRoot.canonicalFile,
        )
        val mgr = WorkerProcessManager(cfg); managers += mgr
        val ex = assertThrows(Throwable::class.java) { mgr.start() }
        println("M3.3m bad-landlock err=${ex.message}")
        val evidence = cleanupEvidence(unit, "bad-landlock-helper")
        println("M3.3m bad-landlock $evidence")
        assertTrue(evidence.contains("procs=[]"), "no orphan procs: $evidence")
        // fail-closed: no unsandboxed fallback, manager not running
        assertThrows(Throwable::class.java) { mgr.loadExtension(stagedArtifact.stagedPath.toString()) }
        // recovery
        val unit2 = "cs-j1-badlandlock-recover-${System.nanoTime()}.scope"
        val okLauncher = SystemdResourceLimitedLauncher(delegate = LinuxBubblewrapWorkerLauncher(), limits = ResourceLimits(memoryMax = "256M", tasksMax = 120, cpuQuota = "100%"), unitName = unit2)
        val cfg2 = WorkerLaunchConfig(classpath = testClasspath(), programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"), handshakeTimeout = Duration.ofSeconds(10), shutdownTimeout = Duration.ofSeconds(5), executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_RESOURCE_LIMITED, sandboxLauncher = okLauncher, sandboxStagingRoot = stagingRoot.canonicalFile)
        val mgr2 = WorkerProcessManager(cfg2); managers += mgr2
        mgr2.start(); mgr2.loadExtension(stagedArtifact.stagedPath.toString())
        val ok = mgr2.search("pid|", providerName = "SandboxProbeProvider").single().name
        assertTrue(ok.startsWith("PID:"))
        runCatching { mgr2.shutdown() }
    }

    @Test
    fun `no orphan scope when compiled landlock helper fails before exec`() {
        assumeLinux(); assumeTrue(hasBwrap() && hasSystemdRun())
        val badSrc = File(stagingRoot, "bad_landlock_exec.c")
        badSrc.writeText("#include <unistd.h>\nint main(void){ write(2,\"bad-helper\\n\",11); _exit(42); }\n")
        val unit = "cs-j1-badhelper-${System.nanoTime()}.scope"
        val badLauncher = LinuxLandlockWorkerLauncher(helperSourcePath = badSrc.absolutePath)
        val launcher = SystemdResourceLimitedLauncher(
            delegate = badLauncher,
            limits = ResourceLimits(memoryMax = "256M", tasksMax = 120, cpuQuota = "100%"),
            unitName = unit,
        )
        val cfg = WorkerLaunchConfig(
            classpath = testClasspath(),
            programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"),
            handshakeTimeout = Duration.ofSeconds(10),
            shutdownTimeout = Duration.ofSeconds(5),
            executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED,
            sandboxLauncher = launcher,
            sandboxStagingRoot = stagingRoot.canonicalFile,
        )
        val mgr = WorkerProcessManager(cfg); managers += mgr
        val ex = assertThrows(Throwable::class.java) { mgr.start() }
        println("M3.3m bad-helper err=${ex.message}")
        val evidence = cleanupEvidence(unit, "bad-landlock-helper-exec")
        println("M3.3m bad-helper $evidence")
        assertTrue(evidence.contains("procs=[]"), "no orphan procs: $evidence")
        // fail-closed: manager not running
        assertThrows(Throwable::class.java) { mgr.loadExtension(stagedArtifact.stagedPath.toString()) }
        // recovery
        val unit2 = "cs-j1-badhelper-recover-${System.nanoTime()}.scope"
        val okLauncher = SystemdResourceLimitedLauncher(delegate = LinuxBubblewrapWorkerLauncher(), limits = ResourceLimits(memoryMax = "256M", tasksMax = 120, cpuQuota = "100%"), unitName = unit2)
        val cfg2 = WorkerLaunchConfig(classpath = testClasspath(), programArgs = listOf("--fixture-root=${stagingRoot.canonicalFile.absolutePath}"), handshakeTimeout = Duration.ofSeconds(10), shutdownTimeout = Duration.ofSeconds(5), executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_RESOURCE_LIMITED, sandboxLauncher = okLauncher, sandboxStagingRoot = stagingRoot.canonicalFile)
        val mgr2 = WorkerProcessManager(cfg2); managers += mgr2
        mgr2.start(); mgr2.loadExtension(stagedArtifact.stagedPath.toString())
        val ok = mgr2.search("pid|", providerName = "SandboxProbeProvider").single().name
        assertTrue(ok.startsWith("PID:"))
        runCatching { mgr2.shutdown() }
    }


    @Test
    fun `plugin init failure reports structured error and scope cleaned after shutdown`() {
        assumeLinux(); assumeTrue(hasBwrap() && hasSystemdRun())
        val unit = "cs-j1-initfail-child-${System.nanoTime()}.scope"
        val mgr = startLimited(unit)
        mgr.start()

        val hostWorkerPid = mgr.hostProcessPid() ?: error("no host worker pid")
        val hostWorkerStart = ProcessHandle.of(hostWorkerPid).orElseThrow().info().startInstant().orElse(null)?.toEpochMilli()
        val stBefore = scopeState(unit)
        val cg = stBefore["ControlGroup"] ?: error("no control group for $unit")
        val procsBefore = cgroupProcs(cg)
        println("M3.3m-initfail BEFORE unit=$unit cg=$cg workerHostPid=$hostWorkerPid workerStart=$hostWorkerStart procsBefore=$procsBefore")

        // Build a fixture whose load() starts a harmless child process then throws.
        val jarFile = Files.createTempFile("initfail-child", ".jar").toFile(); tempDirs += jarFile
        java.util.jar.JarOutputStream(Files.newOutputStream(jarFile.toPath())).use { jos ->
            val manifest = """{"name":"FailingInitChildProcessPlugin","pluginClassName":"com.example.cloudstream.desktop.worker.fixture.FailingInitChildProcessPlugin","version":1,"requiresResources":false}"""
            jos.putNextEntry(java.util.jar.JarEntry("manifest.json")); jos.write(manifest.toByteArray()); jos.closeEntry()
            val entry = "com/example/cloudstream/desktop/worker/fixture/FailingInitChildProcessPlugin.class"
            jos.putNextEntry(java.util.jar.JarEntry(entry))
            jos.write(FailingInitChildProcessPlugin::class.java.classLoader.getResourceAsStream(entry)!!.readBytes())
            jos.closeEntry()
        }
        val staged = WorkerArtifactStager.stageJar(jarFile, stagingRoot)

        val ex = assertThrows(Throwable::class.java) { mgr.loadExtension(staged.stagedPath.toString()) }
        val msg = (ex.message ?: "") + " | " + (ex.cause?.message ?: "")
        println("M3.3m-initfail errClass=${ex::class.java.name} err=$msg")

        // Host receives structured failure (not a successful load).
        val code = (ex as? WorkerCallException)?.code
        println("M3.3m-initfail workerCode=$code")
        assertEquals("PLUGIN_LOAD_FAILURE", code, "expected structured PLUGIN_LOAD_FAILURE, got: $msg")
        assertTrue(msg.contains("boom:init-failure"), "error must carry init failure marker: $msg")

        // Worker remains alive after individual plugin init failure (documented semantics).
        assertTrue(mgr.isAlive(), "worker should remain alive after plugin init failure")
        assertEquals(WorkerProcessState.RUNNING, mgr.state, "worker should remain RUNNING after plugin init failure")

        // Extract sandbox-reported child identity (sandbox PID namespace) for evidence only.
        val sandboxChildPid = Regex("childPid=(\\d+)").find(msg)?.groupValues?.get(1)?.toLongOrNull()
        val sandboxChildStart = Regex("childStartEpochMs=(-?\\d+)").find(msg)?.groupValues?.get(1)?.toLongOrNull()
        println("M3.3m-initfail sandboxChildPid=$sandboxChildPid sandboxChildStartEpochMs=$sandboxChildStart (sandbox PID namespace; not used for host identity)")

        // Host-side identity: find non-worker processes in the same cgroup.
        val procsAfterFailure = cgroupProcs(cg)
        val nonWorker = procsAfterFailure.filter { it != hostWorkerPid.toString() }
        println("M3.3m-initfail AFTER_FAILURE cg=$cg procsAfterFailure=$procsAfterFailure nonWorker=$nonWorker")
        data class ProcInfo(val pid: Long, val cmdline: String, val startTicks: String?)
        fun procInfo(pidStr: String): ProcInfo {
            val pid = pidStr.toLongOrNull() ?: -1L
            val cmd = runCatching { File("/proc/$pidStr/cmdline").readBytes().toString(Charsets.UTF_8).replace('\u0000', ' ').trim() }.getOrDefault("")
            val stat = runCatching { File("/proc/$pidStr/stat").readText() }.getOrDefault("")
            val startTicks = runCatching {
                // field 22 (1-based) after comm; comm may contain spaces so split after last ')'
                val after = stat.substringAfterLast(") ").trim().split(Regex("\\s+"))
                after.getOrNull(19) // 22-1-2 = 19th in after-comm list
            }.getOrNull()
            return ProcInfo(pid, cmd, startTicks)
        }
        val nonWorkerInfo = nonWorker.map { procInfo(it) }
        nonWorkerInfo.forEach { println("M3.3m-initfail nonWorkerPid hostPid=${it.pid} startTicks=${it.startTicks} cmd='${it.cmdline}'") }

        // The fixture started `sleep 60` during init then threw. Identify it by cmdline.
        val sleepChild = nonWorkerInfo.firstOrNull { it.cmdline.contains("sleep") && it.cmdline.contains("60") }
        println("M3.3m-initfail identifiedSleepChild=$sleepChild")

        // Child cleanup at init-failure time (while worker still alive): record actual state.
        // The implementation currently does not kill plugin-started children on load() failure;
        // this assertion captures the real behavior as evidence.
        val childAliveBeforeShutdown = sleepChild != null && ProcessHandle.of(sleepChild.pid).map { it.isAlive }.orElse(false)
        println("M3.3m-initfail childAliveBeforeShutdown=$childAliveBeforeShutdown")

        // Recovery: worker still alive after init failure, so load a known-good fixture in the SAME worker.
        mgr.loadExtension(stagedArtifact.stagedPath.toString())
        val ok = mgr.search("pid|", providerName = "SandboxProbeProvider").single().name
        println("M3.3m-initfail recoverySameWorker=$ok")
        assertTrue(ok.startsWith("PID:"), "known-good plugin should work after init failure in same worker: $ok")
        assertTrue(mgr.isAlive(), "worker still alive after recovery load/search")

        // Normal shutdown (production cleanup guarantee for this policy = whole-worker/scope shutdown).
        mgr.shutdown()
        val childAliveAfterShutdown = sleepChild != null && ProcessHandle.of(sleepChild.pid).map { it.isAlive }.orElse(false)
        val procsAfterShutdown = cgroupProcs(cg)
        println("M3.3m-initfail AFTER_SHUTDOWN childAliveAfterShutdown=$childAliveAfterShutdown procsAfterShutdown=$procsAfterShutdown")
        val evidence = cleanupEvidence(unit, "initfail-child")
        println("M3.3m-initfail evidence=$evidence")

        // Safety: only AFTER recording production cleanup result. Do not count this as production cleanup.
        val safetyKillUsed = if (sleepChild != null && ProcessHandle.of(sleepChild.pid).map { it.isAlive }.orElse(false)) {
            println("M3.3m-initfail safetyKillLeakedChild hostPid=${sleepChild.pid} (post-evidence safety only)")
            ProcessHandle.of(sleepChild.pid).get().destroyForcibly(); true
        } else false
        println("M3.3m-initfail safetyKillUsed=$safetyKillUsed")

        // Final scope cleanup is the hard cleanup guarantee (systemd scope/cgroup kill on shutdown).
        assertTrue(evidence.contains("procs=[]"), "no orphan procs after shutdown: $evidence")
        val stFinal = scopeState(unit)
        val procsFinal = cgroupProcs(stFinal["ControlGroup"] ?: cg)
        assertTrue(procsFinal.isEmpty(), "cgroup must be empty after shutdown: $procsFinal")

        // Evidence for report classification (policy = Option C: no per-plugin child cleanup on init failure; guarantee = scope shutdown).
        println("M3.3m-initfail CLASSIFICATION_EVIDENCE childCleanedBeforeShutdown=${!childAliveBeforeShutdown} childAliveAfterShutdown=$childAliveAfterShutdown safetyKillUsed=$safetyKillUsed finalScopeProcsEmpty=${procsFinal.isEmpty()} workerRecoveredInSameWorker=true")
    }
    @Test
    fun `scope and descendant cleaned after forced worker kill`() {
        assumeLinux(); assumeTrue(hasBwrap() && hasSystemdRun())
        val unit = "cs-j1-desc-${System.nanoTime()}.scope"
        val mgr = startLimited(unit)
        mgr.start(); mgr.loadExtension(stagedArtifact.stagedPath.toString())
        val resp = mgr.search("spawn_child_sleep|30", providerName = "SandboxProbeProvider")
        val sandboxChildPid = resp.single().name.removePrefix("CHILD_PID:").trim().toLong()
        val hostPid = mgr.hostProcessPid() ?: error("no host pid")
        val stBefore = scopeState(unit)
        val procsBefore = cgroupProcs(stBefore["ControlGroup"] ?: "")
        println("M3.3m-desc unit=$unit workerHostPid=$hostPid sandboxChildPid=$sandboxChildPid cg=${stBefore["ControlGroup"]} procsBefore=$procsBefore")
        assertTrue(procsBefore.size >= 2, "expected worker + descendant in cgroup: $procsBefore")
        // force kill worker host pid (simulates abrupt death)
        ProcessHandle.of(hostPid).ifPresent { it.destroyForcibly() }
        runCatching { mgr.shutdown() }
        // wait for cleanup
        var scopeGone = false
        var remaining = listOf<String>()
        for (i in 1..40) {
            Thread.sleep(250)
            val st = scopeState(unit)
            remaining = cgroupProcs(st["ControlGroup"] ?: "")
            if ((st["ActiveState"] == "inactive" || st["ActiveState"] == "failed") && remaining.isEmpty()) { scopeGone = true; break }
        }
        val evidence = cleanupEvidence(unit, "forced-kill-descendant")
        println("M3.3m-desc scopeGone=$scopeGone remaining=$remaining evidence=$evidence")
        assertTrue(remaining.isEmpty(), "descendant(s) must be gone from cgroup: $remaining")
        assertTrue(evidence.contains("procs=[]"), "no orphan procs: $evidence")
        // recovery
        val unit2 = "cs-j1-desc-recover-${System.nanoTime()}.scope"
        val mgr2 = startLimited(unit2)
        mgr2.start(); mgr2.loadExtension(stagedArtifact.stagedPath.toString())
        val ok = mgr2.search("pid|", providerName = "SandboxProbeProvider").single().name
        assertTrue(ok.startsWith("PID:"))
        runCatching { mgr2.shutdown() }
    }
}
