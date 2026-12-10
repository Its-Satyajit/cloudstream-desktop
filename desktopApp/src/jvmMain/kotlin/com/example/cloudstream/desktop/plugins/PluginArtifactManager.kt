package com.example.cloudstream.desktop.plugins

import com.example.cloudstream.plugins.DownloadedPlugin
import com.example.cloudstream.plugins.DownloadedPluginState
import com.example.cloudstream.plugins.PluginListEntry
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLConnection
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

class PluginArtifactManager(
    private val downloadsDir: File,
) {
    data class DownloadResult(val record: DownloadedPlugin, val file: File)

    fun download(entry: PluginListEntry, repositoryUrl: String): DownloadResult {
        require(entry.url.isNotBlank()) { "Plugin download URL is missing" }
        require(entry.internalName.isNotBlank()) { "Plugin internalName is missing" }
        val ext = when {
            entry.url.endsWith(".cs3", ignoreCase = true) -> ".cs3"
            entry.url.endsWith(".jar", ignoreCase = true) -> ".jar"
            else -> ".cs3" // CloudStream plugins are normally .cs3
        }
        downloadsDir.mkdirs()
        val safeName = sanitizeFileName("${entry.internalName}-${entry.version ?: 0}$ext")
        val target = File(downloadsDir, safeName)
        val tmp = File(downloadsDir, "$safeName.tmp")
        if (tmp.exists()) tmp.delete()

        val conn = URI(entry.url).toURL().openConnection().apply {
            connectTimeout = 15000
            readTimeout = 30000
            if (this is HttpURLConnection) {
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "CloudStream-Desktop/1.0")
            }
        }
        try {
            if (conn is HttpURLConnection) {
                val code = conn.responseCode
                if (code !in 200..299) error("Download failed: HTTP $code")
            }
            conn.inputStream.use { input -> tmp.outputStream().use { out -> input.copyTo(out) } }
        } finally {
            if (conn is HttpURLConnection) conn.disconnect()
        }

        val size = tmp.length()
        if (size <= 0L) {
            tmp.delete()
            error("Downloaded file is empty")
        }
        val expectedSize = entry.fileSize
        if (expectedSize != null && expectedSize > 0 && expectedSize != size) {
            // don't hard-fail on size mismatch; hash is authoritative if present
        }
        val sha = sha256(tmp)
        val expectedHash = entry.fileHash?.trim()?.removePrefix("\"")?.removeSuffix("\"")
        if (!expectedHash.isNullOrBlank() && !expectedHash.equals(sha, ignoreCase = true)) {
            tmp.delete()
            error("SHA-256 mismatch for ${entry.name}. Expected $expectedHash, got $sha")
        }

        try {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        val record = DownloadedPlugin(
            internalName = entry.internalName,
            name = entry.name.ifBlank { entry.internalName },
            version = entry.version,
            repositoryUrl = repositoryUrl,
            sourceUrl = entry.url,
            filePath = target.absolutePath,
            sha256 = sha,
            fileSize = size,
            state = DownloadedPluginState.DOWNLOADED,
            statusLabel = "Downloaded (not activated)",
        )
        return DownloadResult(record, target)
    }

    fun remove(record: DownloadedPlugin): Boolean {
        val f = File(record.filePath)
        return !f.exists() || f.delete()
    }

    companion object {
        fun sanitizeFileName(name: String): String = name.replace(Regex("[^A-Za-z0-9._-]"), "_")

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
