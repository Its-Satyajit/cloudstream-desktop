package com.example.cloudstream.desktop.plugins

import com.lagradost.cloudstream3.plugins.BasePlugin
import java.io.Closeable
import java.io.File
import java.net.URLClassLoader

data class LoadedPlugin(
    val file: File,
    val className: String,
    val plugin: BasePlugin,
    val manifestName: String? = null,
    val manifestVersion: Int? = null,
    val classLoader: URLClassLoader? = null
) : Closeable {
    override fun close() {
        runCatching { plugin.beforeUnload() }
        (classLoader as? Closeable)?.runCatching { close() }
    }
}

sealed class PluginLoadResult {
    data class Success(val loaded: LoadedPlugin) : PluginLoadResult()
    data class Failure(
        val file: File,
        val className: String? = null,
        val error: String,
        val cause: Throwable? = null
    ) : PluginLoadResult()
}
