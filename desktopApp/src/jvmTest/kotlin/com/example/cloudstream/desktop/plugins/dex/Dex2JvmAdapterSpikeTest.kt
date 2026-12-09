package com.example.cloudstream.desktop.plugins.dex

import com.example.cloudstream.desktop.plugins.JvmPluginLoader
import com.example.cloudstream.desktop.plugins.PluginLoadResult
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainPageRequest
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * Gated real-extension test for the experimental DEX adapter.
 *
 * Requires:
 * - DEX2JVM_SPIKE_DIR: directory containing DailymotionProvider.cs3 and InternetArchiveProvider.cs3
 * - DEX2JVM_CMD: converter command (e.g. "java -jar /tmp/dex2jvm/build/dex2jvm.jar")
 */
class Dex2JvmAdapterSpikeTest {
    @TempDir lateinit var tempDir: File

    @Test
    fun dailymotion_convertsAndExecutesThroughAdapter() = runBlocking {
        val (adapter, config, cs3) = gated("DailymotionProvider.cs3") ?: return@runBlocking
        val result = adapter.load(cs3, config)
        val load = result.load as? PluginLoadResult.Success
            ?: error("Load failed: ${result.load} preflight=${result.preflight.reasons}")
        assertNotNull(load.loaded.plugin)
        val provider = APIHolder.getApiFromNameNull("Dailymotion")
        assertNotNull(provider)
        val main = provider!!.getMainPage(1, MainPageRequest("Popular", "", false))
        assertTrue((main?.items?.flatMap { it.list } ?: emptyList()).isNotEmpty())
        val search = provider.search("music", 1)!!
        assertTrue(search.items.isNotEmpty())
    }

    @Test
    fun internetArchive_convertsAndExecutesThroughAdapter() = runBlocking {
        val (adapter, config, cs3) = gated("InternetArchiveProvider.cs3") ?: return@runBlocking
        val result = adapter.load(cs3, config)
        val load = result.load as? PluginLoadResult.Success
            ?: error("Load failed: ${result.load} preflight=${result.preflight.reasons}")
        assertNotNull(load.loaded.plugin)
        val provider = APIHolder.getApiFromNameNull("Internet Archive")
        assertNotNull(provider)
        val search = provider!!.search("night of the living dead", 1)!!
        assertTrue(search.items.isNotEmpty())
    }

    private fun gated(name: String): Triple<ExperimentalDexPluginAdapter, ExperimentalDexAdapterConfig, File>? {
        val dir = System.getenv("DEX2JVM_SPIKE_DIR")?.let(::File)
        val cmd = System.getenv("DEX2JVM_CMD")
        assumeTrue(dir != null && dir.isDirectory, "DEX2JVM_SPIKE_DIR not set")
        assumeTrue(!cmd.isNullOrBlank(), "DEX2JVM_CMD not set")
        val source = File(dir!!, name)
        assumeTrue(source.isFile, "Missing $name in $dir")
        val staging = File(tempDir, "staging")
        val config = ExperimentalDexAdapterConfig(
            enabled = true,
            trustedSourceRoots = listOf(dir),
            converterCommand = cmd!!.trim().split(Regex("\\s+")),
            converterId = "dex2jvm",
            converterVersion = "gated"
        )
        val adapter = ExperimentalDexPluginAdapter(
            loader = JvmPluginLoader(),
            converter = Dex2JvmToolRunner(),
            cache = DexConversionCache(File(tempDir, "cache.json")),
            stagingDir = staging,
        )
        return Triple(adapter, config, source)
    }
}
