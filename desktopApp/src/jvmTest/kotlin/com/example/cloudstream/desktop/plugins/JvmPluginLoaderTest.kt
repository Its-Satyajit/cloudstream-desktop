package com.example.cloudstream.desktop.plugins

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

class JvmPluginLoaderTest {
    @TempDir
    lateinit var tempDir: File

    private val loader = JvmPluginLoader()

    @Test
    fun discover_returnsOnlyJarsSorted() {
        File(tempDir, "b.jar").writeText("x")
        File(tempDir, "a.jar").writeText("x")
        File(tempDir, "notes.txt").writeText("x")
        File(tempDir, "nested").mkdirs()

        val found = loader.discover(tempDir)

        assertEquals(listOf("a.jar", "b.jar"), found.map { it.name })
    }

    @Test
    fun discover_missingDir_returnsEmpty() {
        assertTrue(loader.discover(File(tempDir, "missing")).isEmpty())
    }

    @Test
    fun loadJar_missingManifest_returnsFailure() {
        val jar = jar(tempDir, "nometa.jar")

        val result = loader.loadJar(jar)

        val failure = result as PluginLoadResult.Failure
        assertTrue(failure.error.contains("Missing pluginClassName"))
    }

    @Test
    fun loadJar_missingClass_returnsFailure() {
        val jar = jar(
            tempDir,
            "badclass.jar",
            manifestJson = """{"name":"Bad","pluginClassName":"com.example.DoesNotExist","version":1}"""
        )

        val result = loader.loadJar(jar)

        val failure = result as PluginLoadResult.Failure
        assertTrue(failure.error.contains("Failed to load plugin"))
    }

    @Test
    fun loadJar_nonPluginClass_returnsFailure() {
        val jar = jar(
            tempDir,
            "notplugin.jar",
            manifestJson = """{"name":"NotPlugin","pluginClassName":"java.lang.String","version":1}"""
        )

        val result = loader.loadJar(jar)

        val failure = result as PluginLoadResult.Failure
        assertTrue(failure.error.contains("does not extend BasePlugin"))
    }

    @Test
    fun loadAll_isolatesFailures() {
        jar(tempDir, "broken.jar")
        val missing = File(tempDir, "missing.jar")

        val results = listOf(loader.loadJar(missing)) + loader.loadAll(tempDir)

        assertEquals(2, results.size)
        assertTrue(results.all { it is PluginLoadResult.Failure })
    }

    private fun jar(dir: File, name: String, manifestJson: String? = null): File {
        val file = File(dir, name)
        JarOutputStream(file.outputStream()).use { jos ->
            if (manifestJson != null) {
                jos.putNextEntry(JarEntry("manifest.json"))
                jos.write(manifestJson.toByteArray(Charsets.UTF_8))
                jos.closeEntry()
            } else {
                jos.putNextEntry(JarEntry("placeholder.txt"))
                jos.write("x".toByteArray())
                jos.closeEntry()
            }
        }
        return file
    }
}
