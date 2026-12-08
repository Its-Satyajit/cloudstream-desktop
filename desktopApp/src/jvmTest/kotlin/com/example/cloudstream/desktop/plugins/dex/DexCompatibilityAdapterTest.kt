package com.example.cloudstream.desktop.plugins.dex

import com.example.cloudstream.worker.runtime.JvmPluginLoader
import com.example.cloudstream.worker.runtime.PluginLoadResult
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DexCompatibilityAdapterTest {
    @TempDir lateinit var tempDir: File

    @Test
    fun preflight_accepts_supportedBasePluginCs3() {
        val cs3 = fakeCs3(
            manifest = """{"name":"Ok","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":false}""",
            dexBytes = minimalDex("035", strings = listOf("Lrecloudstream/Ok;", "Ljava/lang/Object;"))
        )
        val report = DexCompatibilityPreflight().inspect(cs3)
        assertTrue(report.accepted, report.reasons.toString())
        assertEquals(listOf("035"), report.dexVersions)
        assertEquals(1, report.dexCount)
    }

    @Test
    fun preflight_rejects_invalidManifest() {
        val cs3 = fakeCs3(manifest = "not json", dexBytes = minimalDex("035"))
        val report = DexCompatibilityPreflight().inspect(cs3)
        assertFalse(report.accepted)
        assertTrue(report.reasons.any { it.code == "missing_manifest" })
    }

    @Test
    fun preflight_rejects_unsupportedDexVersion() {
        val cs3 = fakeCs3(
            manifest = """{"name":"Ok","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":false}""",
            dexBytes = minimalDex("039")
        )
        val report = DexCompatibilityPreflight().inspect(cs3)
        assertFalse(report.accepted)
        assertTrue(report.reasons.any { it.code == "unsupported_dex_version" })
    }

    @Test
    fun preflight_rejects_multidex() {
        val cs3 = fakeCs3Multi(
            manifest = """{"name":"Ok","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":false}""",
            dexes = listOf("classes.dex" to minimalDex("035"), "classes2.dex" to minimalDex("035"))
        )
        val report = DexCompatibilityPreflight().inspect(cs3)
        assertFalse(report.accepted)
        assertTrue(report.reasons.any { it.code == "multidex_unsupported" })
    }

    @Test
    fun preflight_allows_minimalContextCompat_but_rejects_otherAndroidRefs() {
        val ok = fakeCs3(
            manifest = """{"name":"Ok","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":false}""",
            dexBytes = minimalDex("035", strings = listOf("Landroid/content/Context;", "Lrecloudstream/Ok;"))
        )
        val report = DexCompatibilityPreflight().inspect(ok)
        assertTrue(report.accepted, report.reasons.toString())

        val bad = fakeCs3(
            manifest = """{"name":"Bad","pluginClassName":"recloudstream.Bad","version":1,"requiresResources":false}""",
            dexBytes = minimalDex("035", strings = listOf("Landroid/content/Context;", "Landroid/util/Base64;"))
        )
        val reportBad = DexCompatibilityPreflight().inspect(bad)
        assertFalse(reportBad.accepted)
        assertTrue(reportBad.reasons.any { it.code == "android_api_refs" })
    }

    @Test
    fun preflight_rejects_requiresResources() {
        val cs3 = fakeCs3(
            manifest = """{"name":"Ok","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":true}""",
            dexBytes = minimalDex("035")
        )
        val report = DexCompatibilityPreflight().inspect(cs3)
        assertFalse(report.accepted)
        assertTrue(report.reasons.any { it.code == "requires_resources" })
    }

    @Test
    fun preflight_rejects_androidApiRefs() {
        val cs3 = fakeCs3(
            manifest = """{"name":"Ok","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":false}""",
            dexBytes = minimalDex("035", strings = listOf("Landroid/webkit/WebView;", "Lrecloudstream/Ok;"))
        )
        val report = DexCompatibilityPreflight().inspect(cs3)
        assertFalse(report.accepted)
        assertTrue(report.reasons.any { it.code == "android_api_refs" })
        assertTrue(report.androidRefs.any { it.contains("android/webkit/WebView") })
    }

    @Test
    fun preflight_allowsDalvikAnnotationMetadata() {
        val cs3 = fakeCs3(
            manifest = """{"name":"Ok","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":false}""",
            dexBytes = minimalDex("035", strings = listOf(
                "Ldalvik/annotation/InnerClass;",
                "Ldalvik/annotation/Signature;",
                "Ldalvik/annotation/SourceDebugExtension;",
                "Ldalvik/annotation/MemberClasses;",
                "Lrecloudstream/Ok;"
            ))
        )
        val report = DexCompatibilityPreflight().inspect(cs3)
        assertTrue(report.accepted)
        assertTrue(report.androidRefs.isEmpty())
    }

    @Test
    fun preflight_rejectsDalvikSystemAndBytecode() {
        val cs3 = fakeCs3(
            manifest = """{"name":"Ok","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":false}""",
            dexBytes = minimalDex("035", strings = listOf(
                "Ldalvik/system/DexClassLoader;",
                "Ldalvik/bytecode/Annotation;",
                "Lrecloudstream/Ok;"
            ))
        )
        val report = DexCompatibilityPreflight().inspect(cs3)
        assertFalse(report.accepted)
        assertTrue(report.reasons.any { it.code == "android_api_refs" })
        assertTrue(report.androidRefs.any { it.contains("dalvik/system/DexClassLoader") })
        assertTrue(report.androidRefs.any { it.contains("dalvik/bytecode/Annotation") })
    }

    @Test
    fun toolRunner_missingConverter_throws() {
        val src = fakeCs3(
            manifest = """{"name":"Ok","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":false}""",
            dexBytes = minimalDex("035")
        )
        val out = File(tempDir, "out.jar")
        val ex = assertThrows(DexConversionException::class.java) {
            Dex2JvmToolRunner().convert(
                DexConversionRequest(src, out, listOf("/definitely/missing/dex2jvm"), timeoutSeconds = 5)
            )
        }
        assertNotNull(ex.message)
    }

    @Test
    fun toolRunner_timeout_throws() {
        val src = fakeCs3(
            manifest = """{"name":"Ok","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":false}""",
            dexBytes = minimalDex("035")
        )
        val out = File(tempDir, "out.jar")
        val ex = assertThrows(DexConversionException::class.java) {
            Dex2JvmToolRunner().convert(
                DexConversionRequest(src, out, listOf("bash", "-c", "sleep 30"), timeoutSeconds = 1)
            )
        }
        assertTrue(ex.message!!.lowercase().contains("timed out"), "message=${ex.message}")
    }

    @Test
    fun toolRunner_corruptedOutput_throws() {
        val src = fakeCs3(
            manifest = """{"name":"Ok","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":false}""",
            dexBytes = minimalDex("035")
        )
        val out = File(tempDir, "out.jar")
        val script = File(tempDir, "fake.sh").apply {
            writeText("#!/bin/sh\necho notajar > \"$2\"\n")
            setExecutable(true)
        }
        val ex = assertThrows(DexConversionException::class.java) {
            Dex2JvmToolRunner().convert(
                DexConversionRequest(src, out, listOf(script.absolutePath), timeoutSeconds = 10)
            )
        }
        assertTrue(ex.message!!.contains("no .class") || ex.message!!.contains("output"))
    }

    @Test
    fun cache_reusesAndInvalidates() {
        val src = fakeCs3(
            manifest = """{"name":"Ok","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":false}""",
            dexBytes = minimalDex("035")
        )
        val cache = DexConversionCache(File(tempDir, "cache"))
        val preflight = DexCompatibilityPreflight().inspect(src)
        val out = File(tempDir, "converted.jar")
        jarWithClass(out, "recloudstream/Ok.class")
        val sha = DexCompatibilityPreflight.sha256(src)
        val result = DexConversionResult(src, out, "dex2jvm", "test-1", sha, DexCompatibilityPreflight.sha256(out), "", "", 1)
        cache.put(src, result, listOf("fake"), preflight)

        val hit = cache.get(src, sha, "dex2jvm", "test-1", listOf("fake"))
        assertNotNull(hit)
        assertEquals(out.absolutePath, hit!!.absolutePath)

        val missVersion = cache.get(src, sha, "dex2jvm", "test-2", listOf("fake"))
        assertNull(missVersion)

        val src2 = fakeCs3(
            manifest = """{"name":"Ok2","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":false}""",
            dexBytes = minimalDex("035", strings = listOf("Lchanged;"))
        )
        val sha2 = DexCompatibilityPreflight.sha256(src2)
        assertNull(cache.get(src2, sha2, "dex2jvm", "test-1", listOf("fake")))
    }

    @Test
    fun adapter_disabledByDefault() {
        val src = fakeCs3(
            manifest = """{"name":"Ok","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":false}""",
            dexBytes = minimalDex("035")
        )
        val adapter = ExperimentalDexPluginAdapter(JvmPluginLoader(), stagingDir = File(tempDir, "stage"))
        val ex = assertThrows(IllegalArgumentException::class.java) {
            adapter.load(src, ExperimentalDexAdapterConfig(enabled = false))
        }
        assertTrue(ex.message!!.contains("disabled by default"))
    }

    @Test
    fun adapter_requiresTrustedRoot() {
        val src = fakeCs3(
            manifest = """{"name":"Ok","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":false}""",
            dexBytes = minimalDex("035")
        )
        val adapter = ExperimentalDexPluginAdapter(
            loader = JvmPluginLoader(),
            converter = FakeConverter(),
            cache = DexConversionCache(File(tempDir, "cache")),
            stagingDir = File(tempDir, "stage"),
        )
        val ex = assertThrows(IllegalArgumentException::class.java) {
            adapter.load(src, ExperimentalDexAdapterConfig(enabled = true, converterCommand = listOf("fake")))
        }
        assertTrue(ex.message!!.contains("trustedSourceRoots"))
    }

    @Test
    fun adapter_rejectsUnsupportedInputWithDiagnostics() {
        val src = fakeCs3(
            manifest = """{"name":"Ok","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":true}""",
            dexBytes = minimalDex("035")
        )
        val adapter = ExperimentalDexPluginAdapter(
            loader = JvmPluginLoader(),
            converter = FakeConverter(),
            cache = DexConversionCache(File(tempDir, "cache")),
            stagingDir = File(tempDir, "stage"),
        )
        val result = adapter.load(
            src,
            ExperimentalDexAdapterConfig(
                enabled = true,
                trustedSourceRoots = listOf(tempDir),
                converterCommand = listOf("fake"),
            )
        )
        assertFalse(result.preflight.accepted)
        assertNull(result.conversion)
        assertNull(result.load)
        assertTrue(result.preflight.reasons.any { it.code == "requires_resources" })
    }

    @Test
    fun adapter_usesCache_andLoadsConvertedJar() {
        val src = fakeCs3(
            manifest = """{"name":"Ok","pluginClassName":"recloudstream.Ok","version":1,"requiresResources":false}""",
            dexBytes = minimalDex("035")
        )
        val cacheDir = File(tempDir, "cache")
        val cache = DexConversionCache(cacheDir)
        val converter = CountingConverter(tempDir)
        val adapter = ExperimentalDexPluginAdapter(
            loader = JvmPluginLoader(),
            converter = converter,
            cache = cache,
            stagingDir = File(tempDir, "stage"),
        )
        val config = ExperimentalDexAdapterConfig(
            enabled = true,
            trustedSourceRoots = listOf(tempDir),
            converterCommand = listOf("fake"),
            converterId = "fake",
            converterVersion = "test-1",
        )

        val r1 = adapter.load(src, config)
        assertTrue(r1.preflight.accepted)
        assertNotNull(r1.conversion)
        assertFalse(r1.conversion!!.cacheHit)
        assertNotNull(r1.load, "load result should be present")
        assertEquals(1, converter.calls)

        val srcSha = DexCompatibilityPreflight.sha256(src)
        val rec = cache.readRecord(src, srcSha)
        assertNotNull(rec, "record parse failed; files=${cacheDir.list()?.toList()} first=${cacheDir.listFiles()?.firstOrNull()?.readText()?.take(500)}")
        val cached = cache.get(src, srcSha, "fake", "test-1", listOf("fake"))
        assertNotNull(cached, "cache get returned null; rec=$rec exists=${File(rec!!.outputJar).exists()} sha=${DexCompatibilityPreflight.sha256(File(rec.outputJar))} expected=${rec.outputSha256}")

        val r2 = adapter.load(src, config)
        assertTrue(r2.conversion!!.cacheHit, "second load should hit cache; calls=${converter.calls}")
        assertEquals(1, converter.calls)
    }

    @Test
    fun existingJvmCompanionJarStillLoads_regression() {
        val dir = File(tempDir, "reg").apply { mkdirs() }
        File(dir, "Example.cs3").writeText("""{"name":"Example","pluginClassName":"java.lang.String","version":1}""")
        val jar = jarFile(File(dir, "Example.jar"), manifest = null)
        val result = JvmPluginLoader().loadJar(jar)
        val failure = result as PluginLoadResult.Failure
        assertTrue(failure.error.contains("does not extend BasePlugin"))
    }

    private fun fakeCs3(name: String = "plugin.cs3", manifest: String, dexBytes: ByteArray): File {
        val f = File(tempDir, name)
        ZipOutputStream(f.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifest.toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(dexBytes)
            zos.closeEntry()
        }
        return f
    }

    private fun fakeCs3Multi(name: String = "plugin.cs3", manifest: String, dexes: List<Pair<String, ByteArray>>): File {
        val f = File(tempDir, name)
        ZipOutputStream(f.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifest.toByteArray())
            zos.closeEntry()
            dexes.forEach { (n, b) ->
                zos.putNextEntry(ZipEntry(n))
                zos.write(b)
                zos.closeEntry()
            }
        }
        return f
    }

    private fun minimalDex(version: String, strings: List<String> = emptyList()): ByteArray {
        require(version.length == 3)
        val headerSize = 0x70
        val stringIdsOff = headerSize
        val stringIdsSize = strings.size
        val stringDataStart = stringIdsOff + stringIdsSize * 4
        val data = ArrayList<ByteArray>()
        val offsets = ArrayList<Int>()
        var cursor = stringDataStart
        for (s in strings) {
            offsets += cursor
            val bytes = encodeMutf8DexString(s)
            data += bytes
            cursor += bytes.size
        }
        val total = cursor
        val buf = java.nio.ByteBuffer.allocate(total).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        buf.put("dex\n$version\u0000".toByteArray(Charsets.US_ASCII))
        buf.position(0x20); buf.putInt(total)
        buf.position(0x24); buf.putInt(headerSize)
        buf.position(0x28); buf.putInt(0x12345678)
        buf.position(0x38); buf.putInt(stringIdsSize)
        buf.position(0x3C); buf.putInt(stringIdsOff)
        buf.position(stringIdsOff)
        for (off in offsets) buf.putInt(off)
        for (b in data) buf.put(b)
        return buf.array()
    }

    private fun encodeMutf8DexString(s: String): ByteArray {
        val chars = s.toByteArray(Charsets.UTF_8)
        val out = ArrayList<Byte>()
        var len = s.length
        while (true) {
            val b = len and 0x7F
            len = len ushr 7
            if (len == 0) { out += b.toByte(); break } else out += (b or 0x80).toByte()
        }
        chars.forEach { out += it }
        out += 0.toByte()
        return out.toByteArray()
    }

    private fun jarWithClass(file: File, entryName: String) {
        JarOutputStream(file.outputStream()).use { jos ->
            jos.putNextEntry(JarEntry(entryName))
            jos.write(byteArrayOf(0xCA.toByte(), 0xFE.toByte(), 0xBA.toByte(), 0xBE.toByte()))
            jos.closeEntry()
        }
    }

    private fun jarFile(file: File, manifest: String?): File {
        JarOutputStream(file.outputStream()).use { jos ->
            if (manifest != null) {
                jos.putNextEntry(JarEntry("manifest.json"))
                jos.write(manifest.toByteArray())
                jos.closeEntry()
            } else {
                jos.putNextEntry(JarEntry("placeholder.txt"))
                jos.write("x".toByteArray())
                jos.closeEntry()
            }
        }
        return file
    }

    private class FakeConverter : Dex2JvmConverter {
        override val id = "fake"
        override val version = "1"
        override fun convert(request: DexConversionRequest): DexConversionResult = throw DexConversionException("should not be called")
    }

    private class CountingConverter(private val tempDir: File) : Dex2JvmConverter {
        override val id = "fake"
        override val version = "test-1"
        var calls = 0
        override fun convert(request: DexConversionRequest): DexConversionResult {
            calls++
            val out = request.outputJar
            out.parentFile.mkdirs()
            JarOutputStream(out.outputStream()).use { jos ->
                jos.putNextEntry(JarEntry("recloudstream/Ok.class"))
                jos.write(byteArrayOf(0xCA.toByte(), 0xFE.toByte(), 0xBA.toByte(), 0xBE.toByte()))
                jos.closeEntry()
            }
            val srcSha = DexCompatibilityPreflight.sha256(request.sourceCs3)
            return DexConversionResult(
                sourceCs3 = request.sourceCs3,
                outputJar = out,
                converterId = id,
                converterVersion = version,
                sourceSha256 = srcSha,
                outputSha256 = DexCompatibilityPreflight.sha256(out),
                stdout = "ok",
                stderr = "",
                durationMs = 1,
            )
        }
    }
}
