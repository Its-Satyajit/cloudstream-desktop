package com.example.cloudstream.desktop.worker

import java.io.File
import java.nio.file.Files
import java.nio.file.Path

enum class WorkerExecutionMode {
    UNSANDBOXED_DEVELOPMENT_TEST,
    LINUX_BUBBLEWRAP_SANDBOXED,
    LINUX_BUBBLEWRAP_RESOURCE_LIMITED,
    LINUX_BUBBLEWRAP_LANDLOCKED,
}

data class SandboxProfile(
    val id: String,
    val version: String,
    val networkEnabled: Boolean,
    val namespaces: List<String>,
)

data class PreparedSandboxCommand(
    val command: List<String>,
    val profile: SandboxProfile,
    val writableDir: Path,
    val description: String,
    val scopeUnitName: String? = null,
)

interface WorkerSandboxLauncher {
    val mode: WorkerExecutionMode
    fun prepare(
        javaCommand: String,
        jvmArgs: List<String>,
        classpath: List<String>,
        mainClass: String,
        programArgs: List<String>,
        stagingRoot: File?,
        extraBinds: List<Pair<File, Boolean>> = emptyList(), // (hostPath, writable) - for tests
        restrictedProxySocket: File? = null,
    ): PreparedSandboxCommand

    fun cleanup(prepared: PreparedSandboxCommand)
}

object UnsandboxedWorkerLauncher : WorkerSandboxLauncher {
    override val mode: WorkerExecutionMode = WorkerExecutionMode.UNSANDBOXED_DEVELOPMENT_TEST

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
        val cp = classpath.joinToString(File.pathSeparator)
        val cmd = mutableListOf<String>()
        cmd += javaCommand
        cmd += jvmArgs
        cmd += listOf("-cp", cp, mainClass)
        cmd += programArgs
        return PreparedSandboxCommand(
            command = cmd,
            profile = SandboxProfile("unsandboxed-dev", "1", networkEnabled = true, namespaces = emptyList()),
            writableDir = Path.of(System.getProperty("java.io.tmpdir")),
            description = "unsandboxed development/test process",
        )
    }

    override fun cleanup(prepared: PreparedSandboxCommand) {
        // nothing
    }
}
