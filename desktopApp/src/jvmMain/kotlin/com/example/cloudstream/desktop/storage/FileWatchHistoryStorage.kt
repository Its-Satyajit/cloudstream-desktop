package com.example.cloudstream.desktop.storage

import com.example.cloudstream.platform.filesystem.JavaFileAdapter
import com.example.cloudstream.watchhistory.WatchHistoryStorage
import java.io.File

class FileWatchHistoryStorage(
    private val file: File = DesktopPaths.watchHistoryFile(),
    private val fileSystem: JavaFileAdapter = JavaFileAdapter()
) : WatchHistoryStorage {

    override fun read(): String? {
        if (!fileSystem.exists(file.absolutePath)) return null
        val bytes = fileSystem.readBytes(file.absolutePath) ?: return null
        return bytes.toString(Charsets.UTF_8)
    }

    override fun write(content: String): Boolean {
        file.parentFile?.let { fileSystem.createDirectory(it.absolutePath) }
        return fileSystem.writeBytes(file.absolutePath, content.toByteArray(Charsets.UTF_8))
    }
}
