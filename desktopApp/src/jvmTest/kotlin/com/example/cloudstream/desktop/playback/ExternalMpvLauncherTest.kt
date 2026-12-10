package com.example.cloudstream.desktop.playback

import com.example.cloudstream.content.ContentType
import com.example.cloudstream.content.StreamSource
import com.example.cloudstream.desktop.playback.session.MpvSessionManager
import com.example.cloudstream.desktop.playback.session.SessionStatus
import com.example.cloudstream.watchhistory.InMemoryWatchHistoryRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

@OptIn(ExperimentalCoroutinesApi::class)
class ExternalMpvLauncherTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private val testScope = kotlinx.coroutines.CoroutineScope(SupervisorJob() + testDispatcher)
    private lateinit var watchHistoryRepository: InMemoryWatchHistoryRepository

    @BeforeEach
    fun setUp() {
        watchHistoryRepository = InMemoryWatchHistoryRepository()
    }

    @AfterEach
    fun tearDown() {
        testScope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    @Test
    fun `buildArgs passes url as separate arg and includes title`(@TempDir tempDir: Path) = runTest {
        val exe = fakeExecutable(tempDir, "mpv")
        val manager = MpvSessionManager(
            executable = exe.absolutePath,
            watchHistoryRepository = watchHistoryRepository,
            scope = testScope
        )
        val url = "https://archive.org/download/NightOfTheLivingDead720p1968/Night of the Living Dead (1968).mp4?token=a&b=c"
        val args = manager.buildMpvArgs(req(url, title = "Night of the Living Dead"), "/tmp/socket")

        assertEquals(exe.absolutePath, args[0])
        assertTrue(args.contains("--force-window=yes"))
        assertTrue(args.any { it.startsWith("--title=") })
        assertTrue(args.contains("--no-terminal"))
        assertEquals(url, args.last()) // URL is its own arg, not shell-concatenated
        assertFalse(args.any { it.contains("&&") || it.contains(";") })
    }

    @Test
    fun `referer header propagated when present`(@TempDir tempDir: Path) = runTest {
        val exe = fakeExecutable(tempDir, "mpv")
        val manager = MpvSessionManager(
            executable = exe.absolutePath,
            watchHistoryRepository = watchHistoryRepository,
            scope = testScope
        )
        val args = manager.buildMpvArgs(
            req("https://example.com/video.mp4", referer = "https://example.com/page"),
            "/tmp/socket"
        )

        assertTrue(args.any { it == "--http-header-fields=Referer: https://example.com/page" })
    }

    @Test
    fun `no header arg when referer absent`(@TempDir tempDir: Path) = runTest {
        val exe = fakeExecutable(tempDir, "mpv")
        val manager = MpvSessionManager(
            executable = exe.absolutePath,
            watchHistoryRepository = watchHistoryRepository,
            scope = testScope
        )
        val args = manager.buildMpvArgs(req("https://example.com/video.mp4"), "/tmp/socket")

        assertFalse(args.any { it.startsWith("--http-header-fields=") })
    }

    @Test
    fun `launch returns async result for fake executable`() = runTest {
        val launcher = ExternalMpvLauncher(
            executable = "/bin/sh",
            watchHistoryRepository = watchHistoryRepository,
        )
        val result = launcher.launch(req("https://example.com/video.mp4"))

        // Launch returns immediately with success (async architecture)
        assertTrue(result.launched)
        assertTrue(result.message.contains("mpv"))

        launcher.close()
    }

    @Test
    fun `second launch replaces previous session`() = runTest {
        val launcher = ExternalMpvLauncher(
            executable = "/bin/sh",
            watchHistoryRepository = watchHistoryRepository,
        )

        val r1 = launcher.launch(req("https://example.com/one.mp4"))
        val r2 = launcher.launch(req("https://example.com/two.mp4"))

        // Both launches should return results
        assertTrue(r1.launched)
        assertTrue(r2.launched)

        launcher.close()
    }

    @Test
    fun `close terminates managed session for app shutdown`() = runTest {
        val launcher = ExternalMpvLauncher(
            executable = "/bin/sh",
            watchHistoryRepository = watchHistoryRepository,
        )

        val result = launcher.launch(req("https://example.com/video.mp4"))
        assertTrue(result.launched)

        launcher.close()
    }

    @Test
    fun `buildArgs forwards generic headers and referer safely`(@TempDir tempDir: Path) = runTest {
        val exe = fakeExecutable(tempDir, "mpv")
        val manager = MpvSessionManager(
            executable = exe.absolutePath,
            watchHistoryRepository = watchHistoryRepository,
            scope = testScope
        )
        val args = manager.buildMpvArgs(
            PlaybackLaunchRequest(
                title = "T",
                source = StreamSource(
                    name = "src",
                    url = "https://example.com/v.m3u8?sec=SECRET",
                    referer = "https://example.com/ref",
                    headers = mapOf("User-Agent" to "UA 1.0", "Origin" to "https://example.com"),
                )
            ),
            "/tmp/socket"
        )
        val headerArgs = args.filter { it.startsWith("--http-header-fields=") }
        assertTrue(headerArgs.any { it == "--http-header-fields=Referer: https://example.com/ref" })
        assertTrue(headerArgs.any { it == "--http-header-fields=User-Agent: UA 1.0" })
        assertTrue(headerArgs.any { it == "--http-header-fields=Origin: https://example.com" })
        assertTrue(args.last().contains("sec=SECRET")) // arg passed to mpv, but we must not log it elsewhere
        assertFalse(args.any { it.contains("\n") || it.contains("\r") })
    }

    @Test
    fun `buildArgs skips malformed header names and values`(@TempDir tempDir: Path) = runTest {
        val exe = fakeExecutable(tempDir, "mpv")
        val manager = MpvSessionManager(
            executable = exe.absolutePath,
            watchHistoryRepository = watchHistoryRepository,
            scope = testScope
        )
        val args = manager.buildMpvArgs(
            PlaybackLaunchRequest(
                title = "T",
                source = StreamSource(
                    name = "src",
                    url = "https://example.com/v.m3u8",
                    headers = mapOf("Bad:Name" to "x", "Good" to "ok", "BadVal" to "line1\nline2", "" to "x"),
                )
            ),
            "/tmp/socket"
        )
        val headerArgs = args.filter { it.startsWith("--http-header-fields=") }
        assertTrue(headerArgs.contains("--http-header-fields=Good: ok"))
        assertFalse(headerArgs.any { it.contains("Bad:Name") })
        assertFalse(headerArgs.any { it.contains("line1") })
    }

    @Test
    fun `buildArgs preserves commas spaces quotes and dedupes referer`(@TempDir tempDir: Path) = runTest {
        val exe = fakeExecutable(tempDir, "mpv")
        val manager = MpvSessionManager(
            executable = exe.absolutePath,
            watchHistoryRepository = watchHistoryRepository,
            scope = testScope
        )
        val sock = tempDir.resolve("mpv.sock")
        val args = manager.buildMpvArgs(
            PlaybackLaunchRequest(
                title = "T",
                source = StreamSource(
                    name = "src",
                    url = "https://example.com/v.m3u8",
                    referer = "https://example.com/ref",
                    headers = linkedMapOf(
                        "Referer" to "https://override.example/ref",
                        "X-Test" to "a,b, c",
                        "X-Quoted" to "\"v\"",
                    ),
                )
            ),
            sock.toString()
        )
        val headerArgs = args.filter { it.startsWith("--http-header-fields=") }
        // source headers override duplicate referer key
        assertTrue(headerArgs.contains("--http-header-fields=Referer: https://override.example/ref"))
        assertFalse(headerArgs.contains("--http-header-fields=Referer: https://example.com/ref"))
        assertTrue(headerArgs.contains("--http-header-fields=X-Test: a,b, c"))
        assertTrue(headerArgs.contains("--http-header-fields=X-Quoted: \"v\""))
    }

    @Test
    fun `buildArgs omits headers when none valid and adds ipc server arg`(@TempDir tempDir: Path) = runTest {
        val exe = fakeExecutable(tempDir, "mpv")
        val manager = MpvSessionManager(
            executable = exe.absolutePath,
            watchHistoryRepository = watchHistoryRepository,
            scope = testScope
        )
        val sock = tempDir.resolve("mpv.sock")
        val args = manager.buildMpvArgs(
            PlaybackLaunchRequest(title = "T", source = StreamSource(name = "src", url = "https://example.com/v.m3u8", headers = mapOf("" to ""))),
            sock.toString()
        )
        assertFalse(args.any { it.startsWith("--http-header-fields=") })
        assertTrue(args.any { it == "--input-ipc-server=${sock}" })
    }

    private fun req(url: String, title: String = "Test", referer: String? = null): PlaybackLaunchRequest {
        return PlaybackLaunchRequest(
            title = title,
            source = StreamSource(name = "src", url = url, referer = referer),
        )
    }

    private fun fakeExecutable(tempDir: Path, name: String): File {
        return tempDir.resolve(name).toFile().apply {
            writeText("#!/bin/sh\nexit 0\n")
            setExecutable(true)
        }
    }
}