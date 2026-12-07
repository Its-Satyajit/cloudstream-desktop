package com.example.cloudstream.desktop.plugins

import java.io.File

/**
 * Small stateful wrapper around [JvmPluginLoader] for the desktop app.
 * Keeps loaded plugin handles so they can be unloaded/closed.
 */
class PluginManager(
    private val loader: JvmPluginLoader = JvmPluginLoader()
) {
    @Volatile
    private var _results: List<PluginLoadResult> = emptyList()

    val results: List<PluginLoadResult> get() = _results

    fun discover(pluginDir: File): List<File> = loader.discover(pluginDir)

    fun loadAll(pluginDir: File): List<PluginLoadResult> {
        unloadAll()
        _results = loader.loadAll(pluginDir)
        return _results
    }

    fun loadFile(file: File): PluginLoadResult {
        val result = loader.loadJar(file)
        _results = _results + result
        return result
    }

    fun unloadAll() {
        _results.filterIsInstance<PluginLoadResult.Success>().forEach { it.loaded.close() }
        _results = emptyList()
    }
}
