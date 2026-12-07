package com.example.cloudstream.desktop.plugins

import com.example.cloudstream.worker.runtime.JvmPluginLoader
import com.example.cloudstream.worker.runtime.PluginLoadResult
import com.example.cloudstream.worker.runtime.LoadedPlugin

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
    fun discover_returnsPluginPackagesSorted() {
        File(tempDir, "b.jar").writeText("x")
        File(tempDir, "a.cs3").writeText("x")
        File(tempDir, "c.zip").writeText("x")
        File(tempDir, "notes.txt").writeText("x")
        File(tempDir, "nested").mkdirs()

        val found = loader.discover(tempDir)

        assertEquals(listOf("a.cs3", "b.jar", "c.zip"), found.map { it.name })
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
    fun loadJar_missingManifest_readsSiblingCs3Manifest() {
        // Simulates official extensions repo layout: Provider.jar (no manifest) + Provider.cs3 (manifest + dex).
        val jar = jar(tempDir, "Provider.jar")
        jar(
            tempDir,
            "Provider.cs3",
            manifestJson = """{"name":"Provider","pluginClassName":"com.example.DoesNotExist","version":4}"""
        )

        val result = loader.loadJar(jar)

        val failure = result as PluginLoadResult.Failure
        // Manifest was resolved from sibling .cs3; failure is class loading, not missing manifest.
        assertTrue(failure.error.contains("Failed to load plugin"))
        assertTrue(!failure.error.contains("Missing pluginClassName"))
    }

    @Test
    fun loadJar_missingManifest_readsSiblingManifestJson() {
        val jar = jar(tempDir, "Sidecar.jar")
        File(tempDir, "Sidecar.manifest.json").writeText(
            """{"name":"Sidecar","pluginClassName":"com.example.DoesNotExist","version":1}"""
        )

        val result = loader.loadJar(jar)

        val failure = result as PluginLoadResult.Failure
        assertTrue(failure.error.contains("Failed to load plugin"))
        assertTrue(!failure.error.contains("Missing pluginClassName"))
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

    @Test
    fun loadJar_cs3Package_returnsActionableFailure() {
        val cs3 = jar(
            tempDir,
            "ExampleProvider.cs3",
            manifestJson = """{"name":"ExampleProvider","pluginClassName":"com.example.ExampleProvider","version":1}"""
        )

        val result = loader.loadJar(cs3)

        val failure = result as PluginLoadResult.Failure
        assertTrue(failure.error.contains("Android/DEX plugin package"))
        assertTrue(failure.error.contains("ADR-0012"))
        assertEquals("com.example.ExampleProvider", failure.className)
    }

    @Test
    fun loadJar_zipPackage_returnsActionableFailure() {
        val zip = jar(
            tempDir,
            "ExampleProvider.zip",
            manifestJson = """{"name":"ZipProvider","pluginClassName":"com.example.ZipProvider","version":2}"""
        )

        val result = loader.loadJar(zip)

        val failure = result as PluginLoadResult.Failure
        assertTrue(failure.error.contains("Android/DEX plugin package"))
        assertTrue(failure.error.contains("ADR-0012"))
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
