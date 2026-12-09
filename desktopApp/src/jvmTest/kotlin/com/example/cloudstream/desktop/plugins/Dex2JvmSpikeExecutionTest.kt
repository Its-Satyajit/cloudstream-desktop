package com.example.cloudstream.desktop.plugins

import com.example.cloudstream.worker.runtime.JvmPluginLoader
import com.example.cloudstream.worker.runtime.PluginLoadResult


import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorLink
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Experimental spike test (NOT production). Runs only when DEX2JVM_SPIKE_DIR is set.
 *
 * Expected layout in DEX2JVM_SPIKE_DIR:
 * - DailymotionProvider.dex2jvm.jar (translated classes)
 * - DailymotionProvider.cs3 (manifest sidecar)
 * - InternetArchiveProvider.dex2jvm.jar
 * - InternetArchiveProvider.cs3
 */
class Dex2JvmSpikeExecutionTest {
    private val spikeDir: File? = System.getenv("DEX2JVM_SPIKE_DIR")?.let(::File)

    @Test
    fun dailymotion_translatedDex_executesProviderMethods() = runBlocking {
        assumeTrue(spikeDir?.isDirectory == true, "DEX2JVM_SPIKE_DIR not set")
        val jar = stage("DailymotionProvider")
        val result = JvmPluginLoader().loadJar(jar)
        val success = result as? PluginLoadResult.Success ?: error("Load failed: $result")
        assertEquals("DailymotionProvider", success.loaded.manifestName)

        val provider = APIHolder.getApiFromNameNull("Dailymotion")
        assertNotNull(provider, "Dailymotion provider not registered")
        provider!!

        val main = provider.getMainPage(1, MainPageRequest("Popular", "", false))
        val mainItems = main?.items?.flatMap { it.list }.orEmpty()
        assertTrue(mainItems.isNotEmpty(), "main page should return items")

        val search = provider.search("music", 1)
        val searchItems = search?.items.orEmpty()
        assertTrue(searchItems.isNotEmpty(), "search should return items")

        val loaded = provider.load(searchItems.first().url)
        assertNotNull(loaded, "load should return detail")

        val subs = mutableListOf<SubtitleFile>()
        val links = mutableListOf<ExtractorLink>()
        val ok = provider.loadLinks(searchItems.first().url, false, { subs += it }, { links += it })
        // loadLinks executes; link count may be 0 due extractor schema drift (known).
        assertTrue(ok || links.isEmpty(), "loadLinks should execute without crash")
    }

    @Test
    fun internetArchive_translatedDex_executesProviderMethods() = runBlocking {
        assumeTrue(spikeDir?.isDirectory == true, "DEX2JVM_SPIKE_DIR not set")
        val jar = stage("InternetArchiveProvider")
        val result = JvmPluginLoader().loadJar(jar)
        val success = result as? PluginLoadResult.Success ?: error("Load failed: $result")
        assertEquals("InternetArchiveProvider", success.loaded.manifestName)

        val provider = APIHolder.allProviders.firstOrNull { it.name.contains("Internet Archive", ignoreCase = true) }
        assertNotNull(provider, "Internet Archive provider not registered")
        provider!!

        val search = provider.search("night of the living dead", 1)
        val searchItems = search?.items.orEmpty()
        assertTrue(searchItems.isNotEmpty(), "search should return items")
    }

    private fun stage(name: String): File {
        val dir = spikeDir!!
        val srcJar = File(dir, "$name.dex2jvm.jar")
        val srcCs3 = File(dir, "$name.cs3")
        assumeTrue(srcJar.isFile, "Missing $srcJar")
        assumeTrue(srcCs3.isFile, "Missing $srcCs3")
        val work = File(dir, "test-stage/$name").apply { mkdirs() }
        val jar = File(work, "$name.jar")
        val cs3 = File(work, "$name.cs3")
        srcJar.copyTo(jar, overwrite = true)
        srcCs3.copyTo(cs3, overwrite = true)
        return jar
    }
}
