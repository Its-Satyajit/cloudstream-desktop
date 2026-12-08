package com.example.cloudstream.desktop.plugins

import com.example.cloudstream.plugins.PluginListEntry
import com.example.cloudstream.plugins.RepositoryInfo
import com.example.cloudstream.plugins.RepositoryManifestParser
import com.example.cloudstream.plugins.StoredRepository
import java.net.HttpURLConnection
import java.net.URI

data class FetchedRepository(
    val repository: StoredRepository,
    val manifest: RepositoryInfo,
    val plugins: List<PluginListEntry>,
)

class RepositoryFetcher {
    fun fetch(repo: StoredRepository): FetchedRepository {
        val manifestText = httpGet(repo.url)
        val manifest = RepositoryManifestParser.parseRepositoryInfo(manifestText)
        val plugins = manifest.pluginLists.flatMap { listUrl ->
            val resolved = resolveUrl(repo.url, listUrl)
            runCatching { RepositoryManifestParser.parsePluginList(httpGet(resolved)) }.getOrDefault(emptyList())
        }
        val updatedRepo = repo.copy(
            name = manifest.name.ifBlank { repo.name },
            iconUrl = manifest.iconUrl ?: repo.iconUrl,
            description = manifest.description ?: repo.description,
        )
        return FetchedRepository(updatedRepo, manifest, plugins)
    }

    fun httpGet(url: String): String {
        val conn = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "CloudStream-Desktop/1.0")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) error("HTTP $code from $url")
            return body
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        fun resolveUrl(baseUrl: String, ref: String): String {
            if (ref.startsWith("http://", true) || ref.startsWith("https://", true)) return ref
            return runCatching { URI(baseUrl).resolve(ref).toString() }.getOrDefault(ref)
        }
    }
}
