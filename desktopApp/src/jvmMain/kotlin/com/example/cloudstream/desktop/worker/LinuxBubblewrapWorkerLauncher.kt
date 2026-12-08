package com.example.cloudstream.desktop.worker

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * Linux Bubblewrap launcher for plugin worker.
 *
 * Security note: this is an OS-isolation mechanism for a controlled local worker.
 * It is NOT blanket authorization for untrusted community extensions.
 */
class LinuxBubblewrapWorkerLauncher(
    private val bwrapPath: String = resolveBwrapPath(),
) : WorkerSandboxLauncher {

    override val mode: WorkerExecutionMode = WorkerExecutionMode.LINUX_BUBBLEWRAP_SANDBOXED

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
        val bwrap = File(bwrapPath)
        if (!bwrap.exists() || !bwrap.canExecute()) {
            throw WorkerProcessException("Bubblewrap not available or not executable at: $bwrapPath")
        }
        validateBwrapVersion(bwrap)

        val writable = Files.createTempDirectory("cs-worker-sandbox-")
        val home = Files.createDirectories(writable.resolve("home"))
        val tmp = Files.createDirectories(writable.resolve("tmp"))
        val work = Files.createDirectories(writable.resolve("work"))

        val restricted = restrictedProxySocket != null
        val profile = SandboxProfile(
            id = "linux-bubblewrap",
            version = "m3.3c-v1",
            networkEnabled = false, // netns still unshared; restricted egress only via explicit proxy socket
            namespaces = listOf("user", "mount", "pid", "ipc", "uts", "net"),
        )

        val cmd = mutableListOf<String>()
        cmd += bwrap.absolutePath
        // Namespaces / isolation
        cmd += listOf("--unshare-user", "--unshare-pid", "--unshare-ipc", "--unshare-uts", "--unshare-net")
        cmd += listOf("--new-session", "--die-with-parent")
        // Hardening: disable nested userns inside sandbox if supported (checked below by probe/args availability).
        if (supportsArg(bwrap, "--disable-userns")) {
            cmd += "--disable-userns"
        }
        // Minimal filesystem
        cmd += listOf("--proc", "/proc")
        cmd += listOf("--dev", "/dev")
        // Base OS/runtime libs (required for JVM on this Linux distro). Read-only.
        cmd += roBindIfExists("/usr")
        // Common symlink/top-level dirs on Arch/CachyOS; bind only if present.
        bindUsrSymlinkIfNeeded(cmd, "/lib")
        bindUsrSymlinkIfNeeded(cmd, "/lib64")
        bindUsrSymlinkIfNeeded(cmd, "/bin")
        bindUsrSymlinkIfNeeded(cmd, "/sbin")
        roBindIfExists("/etc/ld.so.cache").let { if (it.isNotEmpty()) cmd += it }
        roBindIfExists("/etc/ld.so.conf").let { if (it.isNotEmpty()) cmd += it }
        roBindIfExists("/etc/ld.so.conf.d").let { if (it.isNotEmpty()) cmd += it }
        // JVM security/config may resolve to /etc/java-* (Ubuntu/Debian). Read-only.
        File("/etc").listFiles()?.filter { it.isDirectory && it.name.startsWith("java-") }?.sortedBy { it.name }?.forEach { d ->
            roBindIfExists(d.absolutePath).let { if (it.isNotEmpty()) cmd += it }
        }
        // Java command location may be under /usr; ensure resolved target is visible.
        bindJavaRuntime(cmd, javaCommand)
        // Writable sandbox dirs only.
        cmd += listOf("--tmpfs", "/tmp")
        cmd += listOf("--bind", home.toAbsolutePath().toString(), "/sandbox-home")
        cmd += listOf("--bind", tmp.toAbsolutePath().toString(), "/sandbox-tmp")
        cmd += listOf("--bind", work.toAbsolutePath().toString(), "/sandbox-work")
        // Read-only classpath entries (specific paths only).
        for (entry in classpath) {
            val f = File(entry)
            if (!f.exists()) continue
            val real = f.canonicalFile.toPath().toAbsolutePath().normalize()
            cmd += listOf("--ro-bind", real.toString(), real.toString())
        }
        // Read-only staged fixture root (specific path only).
        if (stagingRoot != null) {
            val root = stagingRoot.canonicalFile.toPath().toAbsolutePath().normalize()
            cmd += listOf("--ro-bind", root.toString(), root.toString())
        }
        // Narrow opt-in converter runtime binds (host-controlled). Only explicit jar path from --dex-converter-cmd.
        converterJarPath(programArgs)?.let { jar ->
            if (Files.exists(jar) && !jar.startsWith(Path.of("/usr"))) {
                cmd += listOf("--ro-bind", jar.toString(), jar.toString())
            }
        }
        // Writable dex work dir if explicitly configured outside already-writable sandbox dirs.
        dexWorkDirPath(programArgs)?.let { p ->
            if (Files.exists(p)) cmd += listOf("--bind", p.toString(), p.toString())
        }
        // Extra test binds (used by security validation to distinguish bwrap vs landlock).
        for ((host, writable) in extraBinds) {
            val p = host.canonicalFile.toPath().toAbsolutePath().normalize()
            cmd += listOf(if (writable) "--bind" else "--ro-bind", p.toString(), p.toString())
        }
        // Restricted proxy socket (explicit opt-in). Worker netns stays unshared.
        val proxySocketInSandbox = if (restrictedProxySocket != null) {
            val sock = restrictedProxySocket.canonicalFile
            require(sock.exists()) { "restrictedProxySocket does not exist: $sock" }
            Files.createDirectories(writable.resolve("proxy"))
            cmd += listOf("--bind", sock.absolutePath, "/sandbox-proxy/proxy.sock")
            "/sandbox-proxy/proxy.sock"
        } else null
        // Also bind the worker's own working dir not needed; cwd is sandbox-work.
        // Clear env and set allowlist.
        cmd += "--clearenv"
        cmd += listOf("--setenv", "HOME", "/sandbox-home")
        cmd += listOf("--setenv", "TMPDIR", "/sandbox-tmp")
        cmd += listOf("--setenv", "LANG", "C.UTF-8")
        cmd += listOf("--setenv", "PATH", "/usr/bin:/bin")
        val javaHome = inferJavaHome(javaCommand)
        if (javaHome != null) cmd += listOf("--setenv", "JAVA_HOME", javaHome)
        cmd += listOf("--chdir", "/sandbox-work")
        // Command
        cmd += javaCommand
        cmd += jvmArgs
        cmd += listOf("-cp", classpath.joinToString(File.pathSeparator), mainClass)
        cmd += programArgs
        if (proxySocketInSandbox != null) {
            cmd += "--restricted-proxy-socket=$proxySocketInSandbox"
        }

        // Fail closed if we cannot run a basic namespace probe.
        probeOrThrow(bwrap)

        return PreparedSandboxCommand(
            command = cmd,
            profile = profile,
            writableDir = writable,
            description = "bubblewrap sandbox (${profile.id}/${profile.version}, net=${profile.networkEnabled})"
        )
    }

    override fun cleanup(prepared: PreparedSandboxCommand) {
        runCatching {
            if (Files.exists(prepared.writableDir)) {
                prepared.writableDir.toFile().deleteRecursively()
            }
        }
    }

    private fun validateBwrapVersion(bwrap: File) {
        val proc = ProcessBuilder(listOf(bwrap.absolutePath, "--version"))
            .redirectErrorStream(true)
            .start()
        val out = proc.inputStream.bufferedReader().readText()
        val ok = proc.waitFor(5, TimeUnit.SECONDS) && proc.exitValue() == 0
        if (!ok || !out.contains("bubblewrap")) {
            throw WorkerProcessException("Bubblewrap version probe failed: $out")
        }
    }

    private fun probeOrThrow(bwrap: File) {
        val cmd = mutableListOf(
            bwrap.absolutePath,
            "--ro-bind", "/usr", "/usr",
            "--proc", "/proc",
            "--dev", "/dev",
            "--tmpfs", "/tmp",
            "--unshare-user", "--unshare-pid", "--unshare-ipc", "--unshare-uts", "--unshare-net",
            "--new-session", "--die-with-parent",
            "--clearenv",
            "--chdir", "/",
            "/usr/bin/true"
        )
        // Add symlinks needed on Arch-like systems.
        val lib = Path.of("/lib")
        if (Files.isSymbolicLink(lib)) {
            val idx = cmd.indexOf("--proc")
            cmd.add(idx, "--symlink")
            cmd.add(idx + 1, "usr/lib")
            cmd.add(idx + 2, "/lib")
        }
        val lib64 = Path.of("/lib64")
        if (Files.isSymbolicLink(lib64)) {
            val idx = cmd.indexOf("--proc")
            cmd.add(idx, "--symlink")
            cmd.add(idx + 1, "usr/lib64")
            cmd.add(idx + 2, "/lib64")
        }
        try {
            val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            val finished = proc.waitFor(10, TimeUnit.SECONDS)
            if (!finished || proc.exitValue() != 0) {
                runCatching { proc.destroyForcibly() }
                throw WorkerProcessException("Bubblewrap namespace probe failed (fail-closed): exit=${if (finished) proc.exitValue() else "timeout"} out=$out")
            }
        } catch (t: WorkerProcessException) {
            throw t
        } catch (t: Throwable) {
            throw WorkerProcessException("Bubblewrap namespace probe failed (fail-closed): ${t.message}", t)
        }
    }

    private fun supportsArg(bwrap: File, arg: String): Boolean {
        return runCatching {
            val proc = ProcessBuilder(listOf(bwrap.absolutePath, "--help")).redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText()
            proc.waitFor(5, TimeUnit.SECONDS)
            out.contains(arg)
        }.getOrDefault(false)
    }

    private fun roBindIfExists(path: String): List<String> {
        val p = Path.of(path)
        return if (Files.exists(p)) listOf("--ro-bind", path, path) else emptyList()
    }

    private fun bindUsrSymlinkIfNeeded(cmd: MutableList<String>, path: String) {
        val p = Path.of(path)
        if (!Files.exists(p) && !Files.isSymbolicLink(p)) return
        if (Files.isSymbolicLink(p)) {
            val target = Files.readSymbolicLink(p).toString()
            // Preserve symlink inside sandbox (common /lib -> usr/lib)
            val normalized = when {
                target.startsWith("usr/") -> target
                target.startsWith("/usr/") -> target.removePrefix("/")
                else -> null
            }
            if (normalized != null) {
                cmd += listOf("--symlink", normalized, path)
                return
            }
        }
        cmd += listOf("--ro-bind", path, path)
    }

    private fun bindJavaRuntime(cmd: MutableList<String>, javaCommand: String) {
        val javaPath = runCatching { File(javaCommand).canonicalFile.toPath() }.getOrNull() ?: return
        // If under /usr it's already covered. If elsewhere, bind its real root path.
        if (javaPath.startsWith(Path.of("/usr"))) return
        // Bind the java binary's parent directories minimally by binding the resolved file.
        cmd += listOf("--ro-bind", javaPath.toString(), javaPath.toString())
        val binDir = javaPath.parent
        if (binDir != null && Files.exists(binDir) && !binDir.startsWith(Path.of("/usr"))) {
            cmd += listOf("--ro-bind", binDir.toString(), binDir.toString())
        }
        // Also bind JAVA_HOME if resolvable.
        val home = inferJavaHome(javaCommand)
        if (home != null) {
            val hp = Path.of(home)
            if (Files.exists(hp) && !hp.startsWith(Path.of("/usr"))) {
                cmd += listOf("--ro-bind", hp.toString(), hp.toString())
            }
        }
    }

    private fun inferJavaHome(javaCommand: String): String? {
        val javaPath = runCatching { File(javaCommand).canonicalFile.toPath() }.getOrNull() ?: return null
        // .../bin/java -> ...
        val parent = javaPath.parent ?: return null
        if (parent.fileName?.toString() == "bin") return parent.parent?.toString()
        return null
    }

    private fun converterJarPath(programArgs: List<String>): Path? {
        val cmd = argValue(programArgs, "--dex-converter-cmd") ?: return null
        val parts = cmd.trim().split(Regex("\\s+"))
        val jar = parts.firstOrNull { it.endsWith(".jar") } ?: return null
        return runCatching { File(jar).canonicalFile.toPath().toAbsolutePath().normalize() }.getOrNull()
    }

    private fun dexWorkDirPath(programArgs: List<String>): Path? {
        val raw = argValue(programArgs, "--dex-work-dir") ?: return null
        return runCatching { File(raw).canonicalFile.toPath().toAbsolutePath().normalize() }.getOrNull()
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
        fun resolveBwrapPath(): String {
            val candidates = listOf("/usr/bin/bwrap", "/bin/bwrap")
            for (c in candidates) {
                val f = File(c)
                if (f.exists() && f.canExecute()) return f.absolutePath
            }
            val path = System.getenv("PATH").orEmpty().split(File.pathSeparator)
            for (dir in path) {
                val f = File(dir, "bwrap")
                if (f.exists() && f.canExecute()) return f.absolutePath
            }
            return "bwrap"
        }
    }
}
