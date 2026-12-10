package com.example.cloudstream.desktop.worker

import com.example.cloudstream.desktop.plugins.PluginArtifactManager
import com.example.cloudstream.plugins.PluginDownloadStore
import com.example.cloudstream.plugins.PluginListEntry
import com.example.cloudstream.plugins.RepositoryManifestParser
import com.example.cloudstream.plugins.RepositoryStore
import com.example.cloudstream.watchhistory.WatchHistoryStorage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import java.time.Duration

private class MapStorage(private var value: String? = null) : WatchHistoryStorage {
    override fun read(): String? = value
    override fun write(content: String): Boolean { value = content; return true }
}

/**
 * S4 fixture-based lifecycle: catalog -> select -> download (file://) -> SHA verify -> stage -> explicit worker activation -> provider registered.
 * No network. Uses real production components + real worker process boundary.
 */
class PluginLifecycleIntegrationTest {

    @Test
    fun `catalog download verify stage and activate plugin in worker`(@TempDir tempDir: Path) {
        val jar = resolveArchiveJar()
        assertTrue(jar.isFile, "archiveorg provider jar missing: ${jar.absolutePath}")

        // 1) Catalog metadata (local fixture)
        val catalogJson = tempDir.resolve("plugins.json").toFile()
        catalogJson.writeText("""
            {
              "name": "Test Repo",
              "description": "fixture",
              "pluginLists": ["${catalogJson.toURI()}"]
            }
        """.trimIndent())
        // Use a direct plugin list fixture (RepositoryManifestParser accepts list JSON)
        val listJson = tempDir.resolve("list.json").toFile()
        val sha = PluginArtifactManager.sha256(jar)
        listJson.writeText("""
            [
              {
                "name": "Archive.org",
                "internalName": "ArchiveOrgProvider",
                "description": "fixture",
                "url": "${jar.toURI()}",
                "version": 1,
                "fileSize": ${jar.length()},
                "fileHash": "$sha"
              }
            ]
        """.trimIndent())

        val repoStore = RepositoryStore(MapStorage())
        val repoUrl = listJson.toURI().toString()
        repoStore.add(repoUrl, "Fixture Repo")
        val repos = repoStore.list()
        assertEquals(1, repos.size)

        // 2) Parse catalog/list and select plugin
        val plugins = RepositoryManifestParser.parsePluginList(listJson.readText())
        assertEquals(1, plugins.size)
        val selected = plugins.first()
        assertEquals("ArchiveOrgProvider", selected.internalName)

        // 3) Download + 4) SHA-256 verification (PluginArtifactManager enforces when hash present)
        val downloadsDir = tempDir.resolve("downloads").toFile()
        val artifactManager = PluginArtifactManager(downloadsDir)
        val download = artifactManager.download(selected, repos.first().url)
        assertTrue(download.file.isFile)
        assertEquals(sha, download.record.sha256)
        assertTrue(downloadsDir.listFiles()?.none { it.name.endsWith(".tmp") } == true)

        val downloadStore = PluginDownloadStore(MapStorage())
        val saved = downloadStore.upsert(download.record)
        assertEquals(1, saved.size)
        assertEquals("ArchiveOrgProvider", saved.first().internalName)

        // 5) Manifest/preflight: jar contains manifest.json and class name (minimal check)
        java.util.zip.ZipFile(download.file).use { z ->
            val manifest = z.getEntry("manifest.json")
            assertTrue(manifest != null, "manifest.json missing from artifact")
        }

        // 6) Explicit activation action (test acts as explicit user action) -> 7) load through isolated worker
        val classpath = System.getProperty("java.class.path").split(File.pathSeparator).filter { it.isNotBlank() }
        val stagingRoot = tempDir.resolve("staging").toFile().apply { mkdirs() }
        val staged = WorkerArtifactStager.stageJar(download.file, stagingRoot)
        WorkerProcessManager(
            WorkerLaunchConfig(
                classpath = classpath,
                programArgs = listOf("--fixture-root", staged.stagingRoot.toString()),
                sandboxStagingRoot = staged.stagingRoot.toFile(),
                handshakeTimeout = Duration.ofSeconds(15),
            )
        ).use { mgr ->
            mgr.start()
            val loaded = mgr.loadExtension(staged.stagedPath.toString(), requestTimeout = Duration.ofSeconds(30))
            assertTrue(loaded.providers.any { it.name == "Archive.org" }, "provider not registered: ${loaded.providers}")

            // 8) Search/use path via real WorkerBackedContentProvider adapter (fixture boundary proven up to activation+provider registration;
            // live network search remains covered by ArchiveOrgLiveProviderTest / ArchiveOrgPlaybackSmokeTest).
            val providerNames = mgr.listProviders().map { it.name }
            assertTrue(providerNames.contains("Archive.org"))
            mgr.shutdown()
        }
    }

    private fun resolveArchiveJar(): File {
        val candidates = listOf(
            File("plugins/archiveorg-provider/build/libs/archiveorg-provider.jar"),
            File("../plugins/archiveorg-provider/build/libs/archiveorg-provider.jar"),
            File("../../plugins/archiveorg-provider/build/libs/archiveorg-provider.jar"),
        )
        return candidates.firstOrNull { it.isFile } ?: candidates.first()
    }
}
