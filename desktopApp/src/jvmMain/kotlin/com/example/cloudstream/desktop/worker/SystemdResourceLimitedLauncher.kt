package com.example.cloudstream.desktop.worker

import java.io.File
import java.util.concurrent.TimeUnit

data class ResourceLimits(
    val memoryMax: String = "512M",
    val tasksMax: Int = 256,
    val cpuQuota: String = "100%",
)

class SystemdResourceLimitedLauncher(
    private val delegate: WorkerSandboxLauncher = LinuxBubblewrapWorkerLauncher(),
    private val limits: ResourceLimits = ResourceLimits(),
    private val systemdRunPath: String = resolveSystemdRun(),
    private val unitName: String? = null,
) : WorkerSandboxLauncher {

    override val mode: WorkerExecutionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_RESOURCE_LIMITED

    override fun prepare(
        javaCommand: String,
        jvmArgs: List<String>,
        classpath: List<String>,
        mainClass: String,
        programArgs: List<String>,
        stagingRoot: File?,
        extraBinds: List<Pair<File, Boolean>>,
        restrictedProxySocket: File?,
    ): PreparedSandboxCommand {
        val base = delegate.prepare(javaCommand, jvmArgs, classpath, mainClass, programArgs, stagingRoot, extraBinds, restrictedProxySocket)
        val sd = File(systemdRunPath)
        if (!sd.exists() || !sd.canExecute()) {
            delegate.cleanup(base)
            throw WorkerProcessException("systemd-run not available at $systemdRunPath (fail-closed for resource-limited mode)")
        }
        // Probe that user scopes with resource props work.
        probeOrThrow(sd)

        val unit = unitName ?: "cloudstream-worker-${System.currentTimeMillis()}-${java.util.UUID.randomUUID().toString().take(8)}.scope"
        val wrapped = mutableListOf<String>()
        wrapped += sd.absolutePath
        wrapped += listOf("--user", "--scope", "--quiet", "--collect")
        wrapped += listOf("--unit", unit)
        wrapped += listOf("-p", "MemoryMax=${limits.memoryMax}")
        wrapped += listOf("-p", "TasksMax=${limits.tasksMax}")
        wrapped += listOf("-p", "CPUQuota=${limits.cpuQuota}")
        wrapped += "--"
        wrapped += base.command
        return base.copy(
            command = wrapped,
            profile = base.profile.copy(id = "linux-bwrap-systemd-resource-limited", version = "m3.3d-v1"),
            description = "bubblewrap+sandbox+systemd resource limits (${limits.memoryMax}, tasks=${limits.tasksMax}, cpu=${limits.cpuQuota}) unit=$unit",
            scopeUnitName = unit,
        )
    }

    override fun cleanup(prepared: PreparedSandboxCommand) {
        delegate.cleanup(prepared)
    }

    private fun probeOrThrow(sd: File) {
        try {
            val proc = ProcessBuilder(listOf(sd.absolutePath, "--user", "--quiet", "--collect", "--scope", "-p", "MemoryMax=64M", "-p", "TasksMax=20", "/usr/bin/true"))
                .redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            val finished = proc.waitFor(10, TimeUnit.SECONDS)
            if (!finished || proc.exitValue() != 0) {
                runCatching { proc.destroyForcibly() }
                throw WorkerProcessException("systemd-run user scope probe failed (fail-closed): exit=${if (finished) proc.exitValue() else "timeout"} out=$out")
            }
        } catch (t: WorkerProcessException) {
            throw t
        } catch (t: Throwable) {
            throw WorkerProcessException("systemd-run user scope probe failed (fail-closed): ${t.message}", t)
        }
    }

    companion object {
        fun resolveSystemdRun(): String {
            val f = File("/usr/bin/systemd-run")
            if (f.exists() && f.canExecute()) return f.absolutePath
            return "systemd-run"
        }
    }
}
