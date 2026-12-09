package com.example.cloudstream.desktop.worker

import java.io.File
import java.time.Duration
import kotlin.system.exitProcess

/**
 * Disposable host-process fixture for D5a.
 * Uses the production [DesktopWorkerLifecycle] and shutdown-hook registration.
 */
object DesktopWorkerLifecycleFixture {
    @JvmStatic
    fun main(args: Array<String>) {
        val arg = args.toList()
        fun opt(name: String): String? = arg.firstOrNull { it.startsWith("$name=") }?.substringAfter("=")
        val mode = opt("--mode") ?: error("--mode=normal|sigterm required")
        val staging = File(opt("--staging-root") ?: error("--staging-root required")).canonicalFile
        val jarPath = File(opt("--fixture-jar") ?: error("--fixture-jar required")).canonicalFile
        val unit = opt("--unit") ?: error("--unit required")

        val lifecycle = DesktopWorkerLifecycle()
        lifecycle.installShutdownHook()

        val mgr = lifecycle.getOrCreateWorker {
            val launcher = SystemdResourceLimitedLauncher(
                delegate = LinuxBubblewrapWorkerLauncher(),
                limits = ResourceLimits(memoryMax = "256M", tasksMax = 120, cpuQuota = "100%"),
                unitName = unit,
            )
            WorkerProcessManager(
                WorkerLaunchConfig(
                    classpath = System.getProperty("java.class.path").split(File.pathSeparator).filter { it.isNotBlank() },
                    programArgs = listOf("--fixture-root=${staging.absolutePath}"),
                    handshakeTimeout = Duration.ofSeconds(10),
                    shutdownTimeout = Duration.ofSeconds(5),
                    executionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_RESOURCE_LIMITED,
                    sandboxLauncher = launcher,
                    sandboxStagingRoot = staging,
                )
            )
        }

        mgr.start()
        mgr.loadExtension(jarPath.absolutePath)
        val search = mgr.search("pid|", providerName = "SandboxProbeProvider")
        val probePidLine = search.single().name

        val childResp = mgr.search("spawn_child_sleep|30", providerName = "SandboxProbeProvider")
        val sandboxChildPid = childResp.single().name.removePrefix("CHILD_PID:").trim()

        val appPid = ProcessHandle.current().pid()
        val appStart = ProcessHandle.current().info().startInstant().orElse(null)?.toEpochMilli() ?: -1L
        val workerPid = mgr.hostProcessPid() ?: -1L
        val workerStart = ProcessHandle.of(workerPid).orElse(null)?.info()?.startInstant()?.orElse(null)?.toEpochMilli() ?: -1L
        val cg = runCatching {
            val p = ProcessBuilder("systemctl", "--user", "show", unit, "--property=ControlGroup")
                .redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText()
            p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
            out.lineSequence().firstOrNull { it.startsWith("ControlGroup=") }?.substringAfter("=")?.trim().orEmpty()
        }.getOrDefault("")
        val cgProcs = if (cg.isBlank()) emptyList() else runCatching {
            File("/sys/fs/cgroup$cg/cgroup.procs").readLines().filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
        fun cmdline(pid: String): String = runCatching { File("/proc/$pid/cmdline").readBytes().toString(Charsets.UTF_8).replace('\u0000', ' ').trim() }.getOrDefault("")
        fun startTicks(pid: String): String = runCatching {
            val stat = File("/proc/$pid/stat").readText()
            stat.substringAfterLast(") ").trim().split(Regex("\\s+")).getOrNull(19) ?: ""
        }.getOrDefault("")
        val nonWorker = cgProcs.filter { it != workerPid.toString() }
        val sleepChild = nonWorker.firstOrNull { cmdline(it).contains("sleep") && cmdline(it).contains("30") }
        val sleepChildPid = sleepChild ?: ""
        val sleepChildStartTicks = if (sleepChildPid.isBlank()) "" else startTicks(sleepChildPid)
        val sleepChildCmd = if (sleepChildPid.isBlank()) "" else cmdline(sleepChildPid)

        // Emit identity for parent. Single-line, parseable.
        println(
            "IDENTITY appPid=$appPid appStart=$appStart workerPid=$workerPid workerStart=$workerStart " +
                "sandboxChildPid=$sandboxChildPid hostSleepChildPid=$sleepChildPid hostSleepChildStartTicks=$sleepChildStartTicks " +
                "hostSleepChildCmd=${sleepChildCmd.replace(' ', '_')} " +
                "unit=$unit cg=$cg cgProcs=${cgProcs.joinToString(",")} " +
                "probe=$probePidLine mode=$mode lifecycleClosed=${lifecycle.isClosed()} hasWorker=${lifecycle.hasWorker()}"
        )
        System.out.flush()

        when (mode) {
            "normal" -> {
                // Wait for parent to confirm it captured identity, then exit normally.
                val line = readlnOrNull()
                if (line?.trim() == "EXIT") {
                    lifecycle.close()
                    // Normal JVM exit path.
                    exitProcess(0)
                } else {
                    // Unexpected input; still close deterministically.
                    lifecycle.close()
                    exitProcess(2)
                }
            }
            "sigterm" -> {
                // Wait for SIGTERM; shutdown hook (installed above) performs cleanup.
                Thread.sleep(120_000)
                // If we reach here, SIGTERM didn't arrive in time.
                lifecycle.close()
                exitProcess(3)
            }
            else -> error("unknown mode: $mode")
        }
    }
}
