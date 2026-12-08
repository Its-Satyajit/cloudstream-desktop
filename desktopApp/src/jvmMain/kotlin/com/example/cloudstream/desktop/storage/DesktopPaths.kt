package com.example.cloudstream.desktop.storage

import java.io.File

object DesktopPaths {
    fun appDataDir(): File {
        val os = System.getProperty("os.name").lowercase()
        val base = when {
            os.contains("win") -> System.getenv("APPDATA")?.let(::File)
                ?: File(System.getProperty("user.home"), "AppData/Roaming")

            os.contains("mac") -> File(System.getProperty("user.home"), "Library/Application Support")

            else -> System.getenv("XDG_DATA_HOME")?.let(::File)
                ?: File(System.getProperty("user.home"), ".local/share")
        }
        return File(base, "cloudstream-desktop").also { it.mkdirs() }
    }

    fun watchHistoryFile(): File = File(appDataDir(), "watch-history.json")

    fun settingsFile(): File = File(appDataDir(), "settings.json")

    fun pluginsDir(): File = File(appDataDir(), "plugins").also { it.mkdirs() }

    fun pluginDownloadsDir(): File = File(appDataDir(), "plugin-downloads").also { it.mkdirs() }

    fun bookmarksFile(): File = File(appDataDir(), "bookmarks.json")

    fun repositoriesFile(): File = File(appDataDir(), "repositories.json")

    fun pluginDownloadsFile(): File = File(appDataDir(), "plugin-downloads.json")

    fun logsDir(): File = File(appDataDir(), "logs").also { it.mkdirs() }

    fun logsFile(): File = File(logsDir(), "app.log")
}
