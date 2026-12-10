package com.example.cloudstream.desktop.storage

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class AppLogStore(
    private val file: File = DesktopPaths.logsFile(),
    private val maxLines: Int = 500
) {
    private val lock = Any()
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneId.systemDefault())

    fun append(message: String, level: String = "INFO", throwable: Throwable? = null) {
        val ts = formatter.format(Instant.now())
        val lines = buildList {
            add("[$ts] [$level] $message")
            if (throwable != null) {
                add(throwable.stackTraceToString().trimEnd())
            }
        }
        synchronized(lock) {
            file.parentFile?.mkdirs()
            file.appendText(lines.joinToString(separator = "\n", postfix = "\n"))
            trimIfNeededLocked()
        }
    }

    fun readRecent(limit: Int = maxLines): List<String> {
        synchronized(lock) {
            if (!file.exists()) return emptyList()
            return file.readLines().takeLast(limit)
        }
    }

    fun clear() {
        synchronized(lock) {
            file.parentFile?.mkdirs()
            atomicWrite("")
        }
    }

    fun logFile(): File = file

    private fun trimIfNeededLocked() {
        if (!file.exists()) return
        val lines = runCatching { file.readLines() }.getOrElse { return }
        if (lines.size <= maxLines) return
        atomicWrite(lines.takeLast(maxLines).joinToString(separator = "\n", postfix = "\n"))
    }

    private fun atomicWrite(content: String) {
        val parent = file.parentFile ?: File(".")
        parent.mkdirs()
        val tmp = File(parent, "${file.name}.tmp")
        Files.write(tmp.toPath(), content.toByteArray(Charsets.UTF_8))
        try {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
