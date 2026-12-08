package com.example.cloudstream.desktop.worker

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * Bubblewrap + Landlock pre-exec launcher.
 * Landlock is enforced before JVM exec (inside bwrap mount namespace).
 */
class LinuxLandlockWorkerLauncher(
    private val bwrap: LinuxBubblewrapWorkerLauncher = LinuxBubblewrapWorkerLauncher(),
    private val helperSourcePath: String = defaultHelperSource(),
    private val ccPath: String = "cc",
) : WorkerSandboxLauncher {
    override val mode: WorkerExecutionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_LANDLOCKED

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
        val base = bwrap.prepare(javaCommand, jvmArgs, classpath, mainClass, programArgs, stagingRoot, extraBinds, restrictedProxySocket)
        try {
            val helperHost = compileHelper(base.writableDir.resolve("work").resolve("landlock_exec").toFile())
            val helperInSandbox = "/sandbox-work/landlock_exec"
            // Build landlock command: landlock_exec --ro ... --rw ... -- java ...
            val ll = mutableListOf<String>()
            ll += helperInSandbox
            // Read-only rules
            ll += listOf("--ro", "/usr")
            listOf("/lib", "/lib64", "/bin", "/sbin", "/etc/ld.so.cache", "/etc/ld.so.conf", "/etc/ld.so.conf.d", "/proc", "/dev").forEach {
                ll += listOf("--ro", it)
            }
            // JVM security config may symlink to /etc/java-* (Ubuntu/Debian). Read-only.
            File("/etc").listFiles()?.filter { it.isDirectory && it.name.startsWith("java-") }?.sortedBy { it.name }?.forEach { d ->
                ll += listOf("--ro", d.absolutePath)
            }
            classpath.forEach { entry ->
                val p = runCatching { File(entry).canonicalFile.absolutePath }.getOrNull() ?: return@forEach
                ll += listOf("--ro", p)
            }
            // Java runtime may be outside /usr (e.g. SDKMAN). Allow its real path.
            val javaReal = runCatching { File(javaCommand).canonicalFile.absolutePath }.getOrNull()
            if (javaReal != null) ll += listOf("--ro", javaReal)
            val javaHome = runCatching {
                val p = File(javaCommand).canonicalFile.toPath()
                val parent = p.parent
                if (parent != null && parent.fileName?.toString() == "bin") parent.parent?.toString() else null
            }.getOrNull()
            if (javaHome != null) ll += listOf("--ro", javaHome)
            if (stagingRoot != null) ll += listOf("--ro", stagingRoot.canonicalFile.absolutePath)
            // Narrow opt-in converter runtime binds.
            argValue(programArgs, "--dex-converter-cmd")?.let { cmdStr ->
                val jar = cmdStr.trim().split(Regex("\\s+")).firstOrNull { it.endsWith(".jar") }
                if (jar != null) {
                    val p = runCatching { File(jar).canonicalFile.absolutePath }.getOrNull()
                    if (p != null && !p.startsWith("/usr/")) ll += listOf("--ro", p)
                }
            }
            val dexWork = argValue(programArgs, "--dex-work-dir")?.let { runCatching { File(it).canonicalFile.absolutePath }.getOrNull() }
            // Writable rules
            ll += listOf("--rw", "/sandbox-home")
            ll += listOf("--rw", "/sandbox-tmp")
            ll += listOf("--rw", "/sandbox-work")
            ll += listOf("--rw", "/tmp")
            if (dexWork != null) ll += listOf("--rw", dexWork)
            if (restrictedProxySocket != null) ll += listOf("--rw", "/sandbox-proxy/proxy.sock")
            ll += "--"
            // Original java command tail is at end of base.command after bwrap args; easier rebuild.
            ll += javaCommand
            ll += jvmArgs
            ll += listOf("-cp", classpath.joinToString(File.pathSeparator), mainClass)
            ll += programArgs
            if (restrictedProxySocket != null) ll += "--restricted-proxy-socket=/sandbox-proxy/proxy.sock"

            // Helper is in sandbox work dir (already bind-mounted).
            val cmd = base.command.toMutableList()

            // Replace tail (javaCommand ...) with landlock wrapper. Use lastIndexOf: java path may also appear in --ro-bind.
            val javaIdx = cmd.lastIndexOf(javaCommand)
            if (javaIdx < 0) throw WorkerProcessException("Cannot locate java command in bwrap argv for Landlock wrapping")
            val newCmd = cmd.subList(0, javaIdx).toMutableList()
            newCmd += ll

            // Ensure fail-closed: probe helper exists and is executable
            if (!helperHost.canExecute()) throw WorkerProcessException("Landlock helper not executable")

            return base.copy(
                command = newCmd,
                profile = SandboxProfile("linux-bwrap-landlock", "m3.3e-v1", networkEnabled = false, namespaces = base.profile.namespaces),
                description = "bubblewrap+landlock pre-exec (${base.profile.id})"
            )
        } catch (t: Throwable) {
            bwrap.cleanup(base)
            if (t is WorkerProcessException) throw t
            throw WorkerProcessException("Landlock launcher preparation failed (fail-closed): ${t.message}", t)
        }
    }

    override fun cleanup(prepared: PreparedSandboxCommand) {
        bwrap.cleanup(prepared)
    }

    private fun compileHelper(out: File): File {
        val src = File(helperSourcePath)
        if (!src.isFile) throw WorkerProcessException("Landlock helper source not found: $helperSourcePath")
        Files.createDirectories(out.parentFile.toPath())
        val proc = ProcessBuilder(listOf(ccPath, "-O2", "-Wall", "-Wextra", "-o", out.absolutePath, src.absolutePath))
            .redirectErrorStream(true).start()
        val output = proc.inputStream.bufferedReader().readText()
        val finished = proc.waitFor(30, TimeUnit.SECONDS)
        if (!finished || proc.exitValue() != 0) {
            runCatching { proc.destroyForcibly() }
            throw WorkerProcessException("Failed to compile landlock helper (fail-closed): $output")
        }
        out.setExecutable(true)
        return out
    }

    private fun argValue(args: List<String>, name: String): String? {
        val idx = args.indexOf(name)
        if (idx >= 0 && idx + 1 < args.size) {
            val v = args[idx + 1]
            if (!v.startsWith("--")) return v
        }
        return args.firstOrNull { it.startsWith("$name=") }?.substringAfter("=")
    }

    companion object {
        fun defaultHelperSource(): String {
            val env = System.getenv("CS_LANDLOCK_HELPER_SRC")
            if (!env.isNullOrBlank()) return env
            val base = File(System.getProperty("user.dir") ?: ".")
            val candidates = listOf(
                File("scripts/landlock_exec.c"),
                File(base, "scripts/landlock_exec.c"),
                File(base, "../scripts/landlock_exec.c"),
                File(base, "../../scripts/landlock_exec.c"),
                File("/mnt/BLACK-BOX/Documents/Projects/cloudstream-desktop/scripts/landlock_exec.c"),
            )
            return candidates.firstOrNull { it.isFile }?.canonicalFile?.absolutePath
                ?: error("landlock_exec.c not found; set CS_LANDLOCK_HELPER_SRC (searched: ${candidates.map { it.path }})")
        }
    }
}
