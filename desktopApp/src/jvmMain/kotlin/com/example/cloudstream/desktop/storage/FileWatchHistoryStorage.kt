package com.example.cloudstream.desktop.storage

import com.example.cloudstream.platform.filesystem.JavaFileAdapter
import com.example.cloudstream.watchhistory.WatchHistoryStorage
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class FileWatchHistoryStorage(
    private val file: File = DesktopPaths.watchHistoryFile(),
    private val fileSystem: JavaFileAdapter = JavaFileAdapter()
) : WatchHistoryStorage {

    override fun read(): String? {
        if (!fileSystem.exists(file.absolutePath)) return null
        val bytes = fileSystem.readBytes(file.absolutePath) ?: return null
        return runCatching { bytes.toString(Charsets.UTF_8) }.getOrNull()
    }

    override fun backupLegacyIfNeeded(legacyContent: String): Boolean {
        return runCatching {
            file.parentFile?.let { fileSystem.createDirectory(it.absolutePath) }
            val backup = File(file.parentFile ?: File("."), "${file.name}.v0.bak")
            if (backup.exists()) return@runCatching true
            val tmp = File(file.parentFile ?: File("."), "${backup.name}.tmp")
            Files.write(tmp.toPath(), legacyContent.toByteArray(Charsets.UTF_8))
            try {
                Files.move(tmp.toPath(), backup.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Exception) {
                Files.move(tmp.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            true
        }.getOrElse { false }
    }

    override fun write(content: String): Boolean {
        return runCatching {
            file.parentFile?.let { fileSystem.createDirectory(it.absolutePath) }
            val tmp = File(file.parentFile ?: File("."), "${file.name}.tmp")
            Files.write(tmp.toPath(), content.toByteArray(Charsets.UTF_8))
            try {
                Files.move(
                    tmp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: Exception) {
                // ATOMIC_MOVE may be unsupported on some filesystems; keep REPLACE_EXISTING.
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            true
        }.getOrElse {
            runCatching { File((file.parentFile ?: File(".")).path, "${file.name}.tmp").delete() }
            false
        }
    }
}
