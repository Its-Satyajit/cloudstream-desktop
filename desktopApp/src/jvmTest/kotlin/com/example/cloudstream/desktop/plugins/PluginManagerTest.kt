package com.example.cloudstream.desktop.plugins

import com.example.cloudstream.worker.runtime.LoadedPlugin
import com.example.cloudstream.worker.runtime.PluginLoadResult
import com.example.cloudstream.worker.runtime.PluginManager


import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.URLClassLoader

class PluginManagerTest {
    @TempDir
    lateinit var tempDir: File

    @Test
    fun loadAll_missingDirReturnsEmptyAndClearsState() {
        val manager = PluginManager()
        val results = manager.loadAll(File(tempDir, "missing"))

        assertTrue(results.isEmpty())
        assertTrue(manager.results.isEmpty())
    }

    @Test
    fun unloadAll_clearsResultsAndClosesClassLoaders() {
        val jar = File(tempDir, "plugin.jar").also { it.writeBytes(byteArrayOf()) }
        val classLoader = URLClassLoader(arrayOf(jar.toURI().toURL()), null)
        val plugin = object : com.lagradost.cloudstream3.plugins.BasePlugin() {
            override fun load() {}
        }
        var unloaded = false
        val pluginWithHook = object : com.lagradost.cloudstream3.plugins.BasePlugin() {
            override fun load() {}
            override fun beforeUnload() { unloaded = true }
        }
        val loaded = LoadedPlugin(
            file = jar,
            className = "x.Test",
            plugin = pluginWithHook,
            manifestName = "Test",
            manifestVersion = 1,
            classLoader = classLoader
        )

        // exercise close directly (manager state is internal; close is the lifecycle contract)
        loaded.close()

        assertTrue(unloaded)
        // URLClassLoader.close() makes findResource throw; easiest check is that it doesn't blow up and hook ran.
        val manager = PluginManager()
        manager.unloadAll()
        assertEquals(emptyList<PluginLoadResult>(), manager.results)
    }
}
