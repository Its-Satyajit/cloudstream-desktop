package com.example.cloudstream.plugins

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RepositoryManifestsTest {
    @Test
    fun parseRepositoryInfo_readsManifestFields() {
        val json = """
            {
              "name": "Extensions",
              "description": "CloudStream extensions",
              "manifestVersion": 1,
              "pluginLists": [
                "https://example.com/plugins.json"
              ],
              "unknownField": "ignored"
            }
        """.trimIndent()

        val info = RepositoryManifestParser.parseRepositoryInfo(json)

        assertEquals("Extensions", info.name)
        assertEquals(1, info.manifestVersion)
        assertEquals(listOf("https://example.com/plugins.json"), info.pluginLists)
    }

    @Test
    fun parsePluginList_readsEntriesAndIgnoresUnknownFields() {
        val json = """
            [
              {
                "name": "ExampleProvider",
                "internalName": "ExampleProvider",
                "description": "Demo provider",
                "url": "https://example.com/ExampleProvider.cs3",
                "iconUrl": "https://example.com/icon.png",
                "apiVersion": 1,
                "repositoryUrl": "https://github.com/recloudstream/extensions",
                "fileSize": 12345,
                "status": 1,
                "version": 2,
                "language": "en",
                "tvTypes": ["Movie", "TvSeries"],
                "authors": ["Cloudstream"],
                "extra": true
              }
            ]
        """.trimIndent()

        val entries = RepositoryManifestParser.parsePluginList(json)

        assertEquals(1, entries.size)
        val entry = entries.single()
        assertEquals("ExampleProvider", entry.internalName)
        assertEquals("https://example.com/ExampleProvider.cs3", entry.url)
        assertEquals(2, entry.version)
        assertEquals(listOf("Movie", "TvSeries"), entry.tvTypes)
        assertTrue(entry.authors.contains("Cloudstream"))
    }

    @Test
    fun parseRepositoryInfo_handlesVendoredCsReposTestManifest() {
        // Shape matches upstreams/cs-repos-v4.9.1/test.json
        val raw = """
            {
              "name": "Testing repository",
              "description": "Lorem ipsum",
              "manifestVersion": 1,
              "pluginLists": [
                "https://raw.githubusercontent.com/recloudstream/TestPlugins/builds/plugins.json"
              ]
            }
        """.trimIndent()

        val info = RepositoryManifestParser.parseRepositoryInfo(raw)

        assertEquals("Testing repository", info.name)
        assertEquals(1, info.manifestVersion)
        assertEquals(1, info.pluginLists.size)
    }

    @Test
    fun parseRepositoryIndex_readsVendoredReposDbShape() {
        // Shape matches upstreams/cs-repos-v4.9.1/repos-db.json entries
        val raw = """
            [
              {"url": "https://raw.githubusercontent.com/recloudstream/extensions/master/repo.json", "verified": true},
              {"url": "https://example.com/repo.json", "verified": false}
            ]
        """.trimIndent()

        val entries = RepositoryManifestParser.parseRepositoryIndex(raw)

        assertEquals(2, entries.size)
        assertEquals(true, entries[0].verified)
        assertEquals("https://example.com/repo.json", entries[1].url)
    }

    @Test
    fun parsePluginList_handlesMissingOptionalMetadata() {
        val json = """
            [
              {"name":"Min","internalName":"Min","url":"https://example.com/Min.cs3"}
            ]
        """.trimIndent()
        val entry = RepositoryManifestParser.parsePluginList(json).single()
        assertEquals("Min", entry.internalName)
        assertEquals(null, entry.fileHash)
        assertEquals(null, entry.version)
        assertTrue(entry.authors.isEmpty())
    }
}
