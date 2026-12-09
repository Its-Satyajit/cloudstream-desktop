package com.example.cloudstream.archiveorg

import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Real JVM-compatible provider using Internet Archive public APIs.
 * No Android/WebView dependencies. Search+load+links are plain HTTP/JSON.
 */
class ArchiveOrgProvider : MainAPI() {
    override var mainUrl = "https://archive.org"
    override var name = "Archive.org"
    override var lang = "en"
    override val hasMainPage = false
    override val supportedTypes = setOf(TvType.Movie, TvType.Others)

    override suspend fun search(query: String): List<SearchResponse>? {
        try {
            val q = query.trim().ifEmpty { "movie" }
            val url = "$mainUrl/advancedsearch.php?q=" +
                URLEncoder.encode("mediatype:(movies) AND ($q)", "UTF-8") +
                "&output=json&rows=10&page=1&fl[]=identifier&fl[]=title&fl[]=description&fl[]=year&fl[]=mediatype"
            val body = httpGet(url) ?: throw RuntimeException("archive.org search returned no body")
            val docs = parseDocs(body)
            if (docs.isEmpty()) throw RuntimeException("archive.org parsed 0 docs bodyLen=${body.length}")
            return docs.mapNotNull { doc ->
                val id = doc["identifier"] ?: return@mapNotNull null
                val title = doc["title"] ?: id
                newMovieSearchResponse(title, "$mainUrl/details/$id", TvType.Movie) {
                    this.posterUrl = "$mainUrl/services/img/$id"
                    this.year = doc["year"]?.toIntOrNull()
                }
            }
        } catch (t: Throwable) {
            throw RuntimeException("search failed: ${t::class.java.name}: ${t.message} at ${t.stackTrace.firstOrNull()}", t)
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        val id = url.substringAfterLast("/details/").substringBefore("/").substringBefore("?")
        if (id.isBlank()) return null
        val body = httpGet("$mainUrl/metadata/$id") ?: return null
        val title = firstJsonValue(body, "title") ?: id
        val plot = firstJsonValue(body, "description")
        val year = firstJsonValue(body, "year")?.toIntOrNull() ?: firstJsonValue(body, "date")?.take(4)?.toIntOrNull()
        return newMovieLoadResponse(title, url, TvType.Movie, id) {
            this.posterUrl = "$mainUrl/services/img/$id"
            this.plot = plot
            this.year = year
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val id = data.trim()
        if (id.isBlank()) return false
        val body = httpGet("$mainUrl/metadata/$id") ?: return false
        val files = parseFileNames(body)
        val playable = files.filter { it.endsWith(".mp4", true) || it.endsWith(".m3u8", true) }
        var emitted = false
        for (fileName in playable.take(5)) {
            val link = "$mainUrl/download/$id/${fileName.replace(" ", "%20")}"
            val isM3u8 = fileName.endsWith(".m3u8", true)
            callback(
                newExtractorLink(
                    source = this.name,
                    name = "${this.name} ${fileName.substringAfterLast('.').uppercase()}",
                    url = link,
                ) {
                    this.quality = Qualities.Unknown.value
                }
            )
            emitted = true
        }
        return emitted
    }

    private fun httpGet(url: String): String? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("User-Agent", "CloudStream-Desktop-M4/1.0")
        }
        conn.inputStream.bufferedReader().use { it.readText() }
    }.getOrNull()

    // Tiny JSON helpers (no regex; avoids StackOverflow on large archive.org responses).
    private fun parseDocs(body: String): List<Map<String, String>> {
        val arrStart = indexOfToken(body, "\"docs\"", '[') ?: return emptyList()
        val arrEnd = findMatching(body, arrStart, '[', ']') ?: return emptyList()
        val arr = body.substring(arrStart + 1, arrEnd)
        val out = mutableListOf<Map<String, String>>()
        var i = 0
        while (i < arr.length) {
            val oStart = arr.indexOf('{', i)
            if (oStart < 0) break
            val oEnd = findMatching(arr, oStart, '{', '}') ?: break
            out += parseFlatObject(arr.substring(oStart, oEnd + 1))
            i = oEnd + 1
        }
        return out
    }

    private fun parseFileNames(body: String): List<String> {
        val arrStart = indexOfToken(body, "\"files\"", '[') ?: return emptyList()
        val arrEnd = findMatching(body, arrStart, '[', ']') ?: return emptyList()
        val arr = body.substring(arrStart + 1, arrEnd)
        val names = mutableListOf<String>()
        var i = 0
        while (i < arr.length) {
            val oStart = arr.indexOf('{', i)
            if (oStart < 0) break
            val oEnd = findMatching(arr, oStart, '{', '}') ?: break
            val obj = parseFlatObject(arr.substring(oStart, oEnd + 1))
            obj["name"]?.let { names += it }
            i = oEnd + 1
        }
        return names
    }

    private fun parseFlatObject(obj: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        var i = 0
        while (i < obj.length) {
            if (obj[i] != '"') { i++; continue }
            val keyEnd = readStringEnd(obj, i) ?: break
            val key = unquote(obj.substring(i, keyEnd + 1))
            var j = keyEnd + 1
            while (j < obj.length && obj[j].isWhitespace()) j++
            if (j >= obj.length || obj[j] != ':') { i = keyEnd + 1; continue }
            j++
            while (j < obj.length && obj[j].isWhitespace()) j++
            if (j >= obj.length) break
            val (value, next) = when (obj[j]) {
                '"' -> {
                    val end = readStringEnd(obj, j) ?: (obj.length - 1)
                    unquote(obj.substring(j, end + 1)) to (end + 1)
                }
                '{', '[' -> {
                    val end = findMatching(obj, j, obj[j], if (obj[j] == '{') '}' else ']') ?: (obj.length - 1)
                    "" to end + 1
                }
                else -> {
                    val end = obj.indexOfAny(charArrayOf(',', '}','\n','\r','\t',' '), j).let { if (it < 0) obj.length else it }
                    obj.substring(j, end).trim().trim('"') to end
                }
            }
            if (value != "null" && value.isNotEmpty()) out[key] = value
            i = next
        }
        return out
    }

    private fun indexOfToken(body: String, key: String, delim: Char): Int? {
        var from = 0
        while (true) {
            val k = body.indexOf(key, from)
            if (k < 0) return null
            val d = body.indexOf(delim, k + key.length)
            if (d >= 0) return d
            from = k + key.length
        }
    }

    private fun firstJsonValue(body: String, key: String): String? {
        var from = 0
        val needle = "\"$key\""
        while (true) {
            val k = body.indexOf(needle, from)
            if (k < 0) return null
            var j = k + needle.length
            while (j < body.length && body[j].isWhitespace()) j++
            if (j >= body.length || body[j] != ':') { from = k + needle.length; continue }
            j++
            while (j < body.length && body[j].isWhitespace()) j++
            if (j >= body.length) return null
            val value = when (body[j]) {
                '"' -> {
                    val end = readStringEnd(body, j) ?: return null
                    unquote(body.substring(j, end + 1))
                }
                else -> {
                    val end = body.indexOfAny(charArrayOf(',', '}', '\n', '\r', ' ', '\t'), j).let { if (it < 0) body.length else it }
                    body.substring(j, end).trim().trim('"')
                }
            }
            return value.takeIf { it != "null" && it.isNotBlank() }
        }
    }

    private fun readStringEnd(s: String, startQuote: Int): Int? {
        var i = startQuote + 1
        var esc = false
        while (i < s.length) {
            val c = s[i]
            if (esc) { esc = false } else if (c == '\\') esc = true else if (c == '"') return i
            i++
        }
        return null
    }

    private fun unquote(s: String): String {
        val inner = if (s.length >= 2 && s.startsWith('"') && s.endsWith('"')) s.substring(1, s.length - 1) else s
        return inner.replace("\\\"", "\"").replace("\\/", "/").replace("\\n", "\n").replace("\\r", "\r").replace("\\t", "\t")
    }

    private fun findMatching(s: String, start: Int, open: Char, close: Char): Int? {
        var depth = 0
        var i = start
        var inStr = false
        var esc = false
        while (i < s.length) {
            val c = s[i]
            if (inStr) {
                if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false
            } else {
                when (c) {
                    '"' -> inStr = true
                    open -> depth++
                    close -> { depth--; if (depth == 0) return i }
                }
            }
            i++
        }
        return null
    }
}
