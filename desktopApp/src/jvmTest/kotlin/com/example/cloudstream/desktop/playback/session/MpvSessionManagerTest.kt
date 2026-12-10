package com.example.cloudstream.desktop.playback.session

import com.example.cloudstream.content.StreamSource
import com.example.cloudstream.desktop.playback.PlaybackLaunchRequest
import com.example.cloudstream.desktop.playback.PlaybackLaunchResult
import com.example.cloudstream.watchhistory.InMemoryWatchHistoryRepository
import com.example.cloudstream.watchhistory.MediaType
import com.example.cloudstream.watchhistory.PlaybackPosition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class MpvSessionManagerTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = CoroutineScope(SupervisorJob() + testDispatcher)

    @TempDir
    lateinit var tempDir: Path

    private lateinit var watchHistoryRepository: InMemoryWatchHistoryRepository
    private lateinit var manager: MpvSessionManager

    @BeforeEach
    fun setUp() {
        watchHistoryRepository = InMemoryWatchHistoryRepository()
        manager = MpvSessionManager(
            executable = createFakeExecutable(tempDir).absolutePath,
            watchHistoryRepository = watchHistoryRepository,
            scope = testScope
        )
    }

    @AfterEach
    fun tearDown() {
        manager.close()
        testScope.coroutineContext[Job]?.cancel()
    }

    @Test
    fun `missing executable returns clear error`() = runTest {
        val badManager = MpvSessionManager(
            executable = "/no/such/mpv",
            watchHistoryRepository = watchHistoryRepository,
            scope = testScope
        )
        val result = badManager.launch(req("https://archive.org/download/x/y.mp4"))

        assertFalse(result.launched)
        assertTrue(result.message.contains("Failed to start mpv"))
        badManager.close()
    }

    @Test
    fun `buildArgs passes url as separate arg and includes title`() = runTest {
        val args = manager.buildMpvArgs(req("https://archive.org/download/NightOfTheLivingDead720p1968/Night of the Living Dead (1968).mp4?token=a&b=c"), "/tmp/socket")

        assertEquals(manager.executable, args[0])
        assertTrue(args.contains("--force-window=yes"))
        assertTrue(args.any { it.startsWith("--title=") })
        assertTrue(args.last().contains("token=a&b=c"))
    }

    @Test
    fun `referer header propagated when present`() = runTest {
        val args = manager.buildMpvArgs(req("https://example.com/video.mp4", referer = "https://example.com/page"), "/tmp/socket")

        assertTrue(args.any { it == "--http-header-fields=Referer: https://example.com/page" })
    }

    @Test
    fun `no header arg when referer absent`() = runTest {
        val args = manager.buildMpvArgs(req("https://example.com/video.mp4"), "/tmp/socket")

        assertFalse(args.any { it.startsWith("--http-header-fields=") })
    }

    @Test
    fun `buildArgs forwards generic headers and referer safely`() = runTest {
        val args = manager.buildMpvArgs(
            req(
                url = "https://example.com/v.m3u8?sec=SECRET",
                referer = "https://example.com/ref",
                headers = mapOf("User-Agent" to "UA 1.0", "Origin" to "https://example.com"),
            ),
            "/tmp/socket"
        )

        val headerArgs = args.filter { it.startsWith("--http-header-fields=") }
        assertTrue(headerArgs.any { it == "--http-header-fields=Referer: https://example.com/ref" })
        assertTrue(headerArgs.any { it == "--http-header-fields=User-Agent: UA 1.0" })
        assertTrue(headerArgs.any { it == "--http-header-fields=Origin: https://example.com" })
        assertTrue(args.last().contains("sec=SECRET")) // arg passed to mpv, but we must not log it elsewhere
    }

    @Test
    fun `buildArgs skips malformed header names and values`() = runTest {
        val args = manager.buildMpvArgs(
            req(
                url = "https://example.com/v.m3u8",
                headers = mapOf("" to "", "Good" to "ok", "Bad" to ""),
            ),
            "/tmp/socket"
        )

        val headerArgs = args.filter { it.startsWith("--http-header-fields=") }
        assertTrue(headerArgs.contains("--http-header-fields=Good: ok"))
    }

    @Test
    fun `buildArgs preserves commas spaces quotes and dedupes referer`() = runTest {
        val args = manager.buildMpvArgs(
            req(
                url = "https://example.com/v.m3u8",
                referer = "https://example.com/ref",
                headers = mapOf(
                    "X-Test" to "a,b, c",
                    "X-Quoted" to "\"v\"",
                    "Referer" to "https://override.example/ref",
                ),
            ),
            "/tmp/socket"
        )

        val headerArgs = args.filter { it.startsWith("--http-header-fields=") }
        assertTrue(headerArgs.contains("--http-header-fields=Referer: https://override.example/ref"))
        assertFalse(headerArgs.contains("--http-header-fields=Referer: https://example.com/ref"))
        assertTrue(headerArgs.contains("--http-header-fields=X-Test: a,b, c"))
        assertTrue(headerArgs.contains("--http-header-fields=X-Quoted: \"v\""))
    }

    @Test
    fun `buildArgs omits headers when none valid and adds ipc server arg`() = runTest {
        val args = manager.buildMpvArgs(
            PlaybackLaunchRequest(
                title = "T",
                source = StreamSource(name = "src", url = "https://example.com/v.m3u8", headers = mapOf("" to "")),
            ),
            "/tmp/socket"
        )
        assertFalse(args.any { it.startsWith("--http-header-fields=") })
        assertTrue(args.any { it.startsWith("--input-ipc-server=") })
    }

    private fun req(
        url: String,
        title: String = "Test",
        referer: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): PlaybackLaunchRequest {
        return PlaybackLaunchRequest(
            title = title,
            source = StreamSource(name = "src", url = url, referer = referer, headers = headers),
        )
    }

    private fun createFakeExecutable(dir: Path): File {
        return dir.resolve("fake-mpv.sh").toFile().apply {
            writeText("#!/bin/sh\n# Fake mpv that exits immediately\nexit 0\n")
            setExecutable(true)
        }
    }
}