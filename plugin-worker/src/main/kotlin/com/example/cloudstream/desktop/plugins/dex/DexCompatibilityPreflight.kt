package com.example.cloudstream.desktop.plugins.dex

import com.lagradost.cloudstream3.plugins.BasePlugin
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.jar.JarFile

class DexCompatibilityPreflight(
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val allowedDexVersions: Set<String> = setOf("035"),
) {
    private val forbiddenPrefixes = listOf(
        "Landroid/",
        "Landroidx/",
        "Ldalvik/system/",
        "Ldalvik/bytecode/",
        "Lcom/google/android/",
    )

    /** Worker-provided Android compat types (minimal, fail-clear). Only these are allowed. */
    private val allowedCompatTypes = setOf(
        "Landroid/content/Context;",
    )
    private val forbiddenExact = listOf(
        "Landroid/webkit/WebView;",
        "Landroid/content/Context;",
        "Landroid/content/SharedPreferences;",
        "Landroid/content/res/Resources;",
        "Landroid/content/res/AssetManager;",
        "Landroid/content/ContentResolver;",
    )
    private val nativeIndicators = listOf("Ljava/lang/System;->loadLibrary", "Ljava/lang/System;->load", "Ljava/lang/Runtime;->loadLibrary", "Ljava/lang/Runtime;->load")
    private val dynamicLoadIndicators = listOf("Ldalvik/system/DexClassLoader;", "Ldalvik/system/PathClassLoader;", "Ldalvik/system/InMemoryDexClassLoader;", "Ljava/lang/ClassLoader;->defineClass")

    fun inspect(source: File): DexPreflightReport {
        val reasons = mutableListOf<DexPreflightReason>()
        if (!source.exists() || !source.isFile) {
            return DexPreflightReport(DexPreflightStatus.REJECTED, source, reasons = listOf(DexPreflightReason("missing_source", "Source file does not exist: ${source.absolutePath}")))
        }
        val sha = sha256(source)
        val ext = source.extension.lowercase()
        if (ext != "cs3" && ext != "zip") {
            reasons += DexPreflightReason("unsupported_container", "Only .cs3/.zip DEX containers are supported by experimental adapter (got .$ext)")
        }

        val manifest = readManifest(source)
        val requiresResources = manifest?.requiresResources
        if (manifest == null) {
            reasons += DexPreflightReason("missing_manifest", "manifest.json missing or unreadable")
        } else {
            if (manifest.pluginClassName.isNullOrBlank()) reasons += DexPreflightReason("missing_plugin_class", "manifest.pluginClassName is missing")
        }
        if (requiresResources == true) {
            reasons += DexPreflightReason("requires_resources", "Extension declares requiresResources=true; Android resources are unsupported")
        }

        val dexEntries = readDexEntries(source)
        if (dexEntries.isEmpty()) {
            reasons += DexPreflightReason("missing_dex", "No classes*.dex entry found")
        }
        if (dexEntries.size > 1) {
            reasons += DexPreflightReason("multidex_unsupported", "Multidex (${dexEntries.size} dex files) is not supported in experimental adapter")
        }
        val versions = dexEntries.map { it.version }
        versions.filterNot { it in allowedDexVersions }.forEach {
            reasons += DexPreflightReason("unsupported_dex_version", "DEX version $it is not in supported set $allowedDexVersions")
        }

        val androidRefs = linkedSetOf<String>()
        val nativeRefs = linkedSetOf<String>()
        val dynamicRefs = linkedSetOf<String>()
        for (dex in dexEntries) {
            val strings = extractDexStrings(dex.bytes)
            for (s in strings) {
                if ((forbiddenExact.contains(s) || forbiddenPrefixes.any { s.startsWith(it) }) && s !in allowedCompatTypes) androidRefs += s
                if (nativeIndicators.any { s.contains(it) } || s == "Ljava/lang/System;->loadLibrary" || s == "Ljava/lang/System;->load") nativeRefs += s
                if (dynamicLoadIndicators.any { s.contains(it) || s == it }) dynamicRefs += s
            }
            // also raw byte scan for method-name patterns not stored as single type string
            val raw = dex.bytes.toString(Charsets.ISO_8859_1)
            for (ind in nativeIndicators) if (ind in raw) nativeRefs += ind
        }

        if (androidRefs.isNotEmpty()) {
            reasons += DexPreflightReason("android_api_refs", "Android/framework refs detected (sample): ${androidRefs.take(10).joinToString()}")
        }
        if (nativeRefs.isNotEmpty()) {
            reasons += DexPreflightReason("native_refs", "Native/JNI loading refs detected: ${nativeRefs.take(10).joinToString()}")
        }
        if (dynamicRefs.isNotEmpty()) {
            reasons += DexPreflightReason("dynamic_loading_refs", "Dynamic loading refs detected: ${dynamicRefs.take(10).joinToString()}")
        }

        val status = if (reasons.isEmpty()) DexPreflightStatus.ACCEPTED else DexPreflightStatus.REJECTED
        return DexPreflightReport(
            status = status,
            source = source,
            manifestName = manifest?.name,
            pluginClassName = manifest?.pluginClassName,
            requiresResources = requiresResources,
            dexCount = dexEntries.size,
            dexVersions = versions,
            androidRefs = androidRefs.toList(),
            nativeMethodRefs = nativeRefs.toList(),
            dynamicLoadingRefs = dynamicRefs.toList(),
            reasons = reasons,
            sourceSha256 = sha,
        )
    }

    internal data class DexEntry(val name: String, val version: String, val bytes: ByteArray)

    internal fun readDexEntries(source: File): List<DexEntry> {
        return JarFile(source).use { jar ->
            jar.entries().asSequence()
                .filter { !it.isDirectory && it.name.matches(Regex("""classes(\d+)?\.dex""")) }
                .sortedBy { it.name }
                .map { entry ->
                    val bytes = jar.getInputStream(entry).readBytes()
                    DexEntry(entry.name, dexVersion(bytes), bytes)
                }.toList()
        }
    }

    internal fun readManifest(source: File): BasePlugin.Manifest? {
        return runCatching {
            JarFile(source).use { jar ->
                val entry = jar.getJarEntry("manifest.json") ?: return@use null
                val text = jar.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                json.decodeFromString(BasePlugin.Manifest.serializer(), text)
            }
        }.getOrNull()
    }

    internal fun dexVersion(bytes: ByteArray): String {
        if (bytes.size < 8) return "unknown"
        // dex\n035\0
        val magic = bytes.copyOfRange(0, 8).toString(Charsets.US_ASCII)
        return Regex("""dex\n(\d{3})\u0000""").find(magic)?.groupValues?.get(1) ?: "unknown"
    }

    internal fun extractDexStrings(bytes: ByteArray): List<String> {
        if (bytes.size < 0x70) return emptyList()
        return runCatching {
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val stringIdsSize = buf.getInt(0x38)
            val stringIdsOff = buf.getInt(0x3C)
            val out = ArrayList<String>(minOf(stringIdsSize, 4096))
            val limit = minOf(stringIdsSize, 8192)
            for (i in 0 until limit) {
                val off = stringIdsOff + i * 4
                if (off + 4 > bytes.size) break
                val stringDataOff = buf.getInt(off)
                if (stringDataOff <= 0 || stringDataOff >= bytes.size) continue
                out += readMutf8String(bytes, stringDataOff)
            }
            out
        }.getOrElse { emptyList() }
    }

    private fun readMutf8String(bytes: ByteArray, offset: Int): String {
        var pos = offset
        // uleb128 length (char count), skip
        var shift = 0
        var count = 0
        while (pos < bytes.size) {
            val b = bytes[pos++].toInt() and 0xFF
            count = count or ((b and 0x7F) shl shift)
            if (b and 0x80 == 0) break
            shift += 7
            if (shift > 28) break
        }
        val end = minOf(bytes.size, pos + count * 3 + 8)
        val sb = StringBuilder(minOf(count, 256))
        while (pos < end && sb.length < count + 8) {
            val a = bytes[pos++].toInt() and 0xFF
            if (a == 0) break
            val ch = when {
                a and 0x80 == 0 -> a.toChar()
                a and 0xE0 == 0xC0 && pos < bytes.size -> {
                    val b = bytes[pos++].toInt() and 0x3F
                    ((a and 0x1F) shl 6 or b).toChar()
                }
                a and 0xF0 == 0xE0 && pos + 1 < bytes.size -> {
                    val b = bytes[pos++].toInt() and 0x3F
                    val c = bytes[pos++].toInt() and 0x3F
                    ((a and 0x0F) shl 12 or (b shl 6) or c).toChar()
                }
                else -> '?'
            }
            sb.append(ch)
        }
        return sb.toString()
    }

    companion object {
        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
