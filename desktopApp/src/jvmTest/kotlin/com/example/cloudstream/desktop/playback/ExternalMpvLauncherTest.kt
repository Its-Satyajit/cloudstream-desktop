package com.example.cloudstream.desktop.playback

import com.example.cloudstream.content.ContentType
import com.example.cloudstream.content.StreamSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ExternalMpvLauncherTest {

    @Test
    fun `missing executable returns clear error`() {
        val launcher = ExternalMpvLauncher(executable = "/no/such/mpv")
        val result = launcher.launch(req("https://archive.org/download/x/y.mp4"))

        assertFalse(result.launched)
        assertTrue(result.message.contains("mpv not found"))
    }

    @Test
    fun `startup failure is reported`() {
        val launcher = ExternalMpvLauncher(
            executable = "/bin/sh",
            processFactory = { throw RuntimeException("boom") },
        )
        val result = launcher.launch(req("https://archive.org/download/x/y.mp4"))

        assertFalse(result.launched)
        assertTrue(result.message.contains("Failed to start mpv"))
        assertTrue(result.message.contains("boom"))
    }

    @Test
    fun `buildArgs passes url as separate arg and includes title`(@TempDir tempDir: Path) {
        val exe = fakeExecutable(tempDir, "mpv")
        val launcher = ExternalMpvLauncher(executable = exe.absolutePath)
        val url = "https://archive.org/download/NightOfTheLivingDead720p1968/Night of the Living Dead (1968).mp4?token=a&b=c"
        val args = launcher.buildArgs(req(url, title = "Night of the Living Dead"))

        assertEquals(exe.absolutePath, args[0])
        assertTrue(args.contains("--force-window=yes"))
        assertTrue(args.contains("--title=Night of the Living Dead"))
        assertTrue(args.contains("--no-terminal"))
        assertEquals(url, args.last()) // URL is its own arg, not shell-concatenated
        assertFalse(args.any { it.contains("&&") || it.contains(";") })
    }

    @Test
    fun `referer header propagated when present`(@TempDir tempDir: Path) {
        val exe = fakeExecutable(tempDir, "mpv")
        val launcher = ExternalMpvLauncher(executable = exe.absolutePath)
        val args = launcher.buildArgs(
            req("https://example.com/video.mp4", referer = "https://example.com/page")
        )

        assertTrue(args.contains("--http-header-fields=Referer: https://example.com/page"))
    }

    @Test
    fun `no header arg when referer absent`(@TempDir tempDir: Path) {
        val exe = fakeExecutable(tempDir, "mpv")
        val launcher = ExternalMpvLauncher(executable = exe.absolutePath)
        val args = launcher.buildArgs(req("https://example.com/video.mp4"))

        assertFalse(args.any { it.startsWith("--http-header-fields=") })
    }

    @Test
    fun `immediate process exit is reported as failure`(@TempDir tempDir: Path) {
        val exe = fakeExecutable(tempDir, "mpv")
        val launcher = ExternalMpvLauncher(
            executable = exe.absolutePath,
            processFactory = { ProcessBuilder(listOf("/bin/sh", "-c", "exit 7")).start() },
        )
        val result = launcher.launch(req("https://example.com/video.mp4"))

        assertFalse(result.launched)
        assertTrue(result.message.contains("exited immediately"))
        assertTrue(result.message.contains("7"))
    }

    @Test
    fun `running process is tracked and can be stopped`(@TempDir tempDir: Path) {
        val exe = fakeExecutable(tempDir, "mpv")
        val launcher = ExternalMpvLauncher(
            executable = exe.absolutePath,
            processFactory = { ProcessBuilder(listOf("/bin/sh", "-c", "sleep 30")).start() },
        )
        val result = launcher.launch(req("https://example.com/video.mp4"))

        assertTrue(result.launched)
        assertTrue(launcher.hasRunningProcess())

        launcher.stopCurrent()
        assertFalse(launcher.hasRunningProcess())
    }

    @Test
    fun `second launch replaces previous process`(@TempDir tempDir: Path) {
        val exe = fakeExecutable(tempDir, "mpv")
        val started = CountDownLatch(2)
        val processes = mutableListOf<Process>()
        val launcher = ExternalMpvLauncher(
            executable = exe.absolutePath,
            processFactory = {
                ProcessBuilder(listOf("/bin/sh", "-c", "sleep 30")).start().also {
                    processes += it
                    started.countDown()
                }
            },
        )

        val r1 = launcher.launch(req("https://example.com/one.mp4"))
        val r2 = launcher.launch(req("https://example.com/two.mp4"))

        assertTrue(r1.launched)
        assertTrue(r2.launched)
        assertTrue(started.await(2, TimeUnit.SECONDS))
        // first process should be terminated/replaced
        processes[0].waitFor(3, TimeUnit.SECONDS)
        assertFalse(processes[0].isAlive)
        assertTrue(launcher.hasRunningProcess())
        assertTrue(processes[1].isAlive)

        launcher.close()
        processes[1].waitFor(3, TimeUnit.SECONDS)
        assertFalse(processes[1].isAlive)
    }

    @Test
    fun `close terminates managed process for app shutdown`(@TempDir tempDir: Path) {
        val exe = fakeExecutable(tempDir, "mpv")
        val proc = ProcessBuilder(listOf("/bin/sh", "-c", "sleep 30")).start()
        val launcher = ExternalMpvLauncher(
            executable = exe.absolutePath,
            processFactory = { proc },
        )

        val result = launcher.launch(req("https://example.com/video.mp4"))
        assertTrue(result.launched)
        assertTrue(proc.isAlive)

        launcher.close()
        proc.waitFor(3, TimeUnit.SECONDS)
        assertFalse(proc.isAlive)
        assertFalse(launcher.hasRunningProcess())
    }

    @Test
    fun `buildArgs forwards generic headers and referer safely`(@TempDir tempDir: Path) {
        val exe = fakeExecutable(tempDir, "mpv")
        val launcher = ExternalMpvLauncher(executable = exe.absolutePath)
        val args = launcher.buildArgs(
            PlaybackLaunchRequest(
                title = "T",
                source = StreamSource(
                    name = "src",
                    url = "https://example.com/v.m3u8?sec=SECRET",
                    referer = "https://example.com/ref",
                    headers = mapOf("User-Agent" to "UA 1.0", "Origin" to "https://example.com"),
                )
            )
        )
        val headerArgs = args.filter { it.startsWith("--http-header-fields=") }
        assertTrue(headerArgs.any { it == "--http-header-fields=Referer: https://example.com/ref" })
        assertTrue(headerArgs.any { it == "--http-header-fields=User-Agent: UA 1.0" })
        assertTrue(headerArgs.any { it == "--http-header-fields=Origin: https://example.com" })
        assertTrue(args.last().contains("sec=SECRET")) // arg passed to mpv, but we must not log it elsewhere
        assertFalse(args.any { it.contains("\n") || it.contains("\r") })
    }

    @Test
    fun `buildArgs skips malformed header names and values`(@TempDir tempDir: Path) {
        val exe = fakeExecutable(tempDir, "mpv")
        val launcher = ExternalMpvLauncher(executable = exe.absolutePath)
        val args = launcher.buildArgs(
            PlaybackLaunchRequest(
                title = "T",
                source = StreamSource(
                    name = "src",
                    url = "https://example.com/v.m3u8",
                    headers = mapOf("Bad:Name" to "x", "Good" to "ok", "BadVal" to "line1\nline2", "" to "x"),
                )
            )
        )
        val headerArgs = args.filter { it.startsWith("--http-header-fields=") }
        assertTrue(headerArgs.contains("--http-header-fields=Good: ok"))
        assertFalse(headerArgs.any { it.contains("Bad:Name") })
        assertFalse(headerArgs.any { it.contains("line1") })
    }

    @Test
    fun `buildArgs preserves commas spaces quotes and dedupes referer`(@TempDir tempDir: Path) {
        val exe = fakeExecutable(tempDir, "mpv")
        val launcher = ExternalMpvLauncher(executable = exe.absolutePath)
        val args = launcher.buildArgs(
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
            )
        )
        val headerArgs = args.filter { it.startsWith("--http-header-fields=") }
        // source headers override duplicate referer key
        assertTrue(headerArgs.contains("--http-header-fields=Referer: https://override.example/ref"))
        assertFalse(headerArgs.contains("--http-header-fields=Referer: https://example.com/ref"))
        assertTrue(headerArgs.contains("--http-header-fields=X-Test: a,b, c"))
        assertTrue(headerArgs.contains("--http-header-fields=X-Quoted: \"v\""))
    }

    @Test
    fun `buildArgs omits headers when none valid and adds ipc server arg`(@TempDir tempDir: Path) {
        val exe = fakeExecutable(tempDir, "mpv")
        val launcher = ExternalMpvLauncher(executable = exe.absolutePath)
        val sock = tempDir.resolve("mpv.sock")
        val args = launcher.buildArgs(
            PlaybackLaunchRequest(title = "T", source = StreamSource(name = "src", url = "https://example.com/v.m3u8", headers = mapOf("" to ""))),
            ipcSocket = sock
        )
        assertFalse(args.any { it.startsWith("--http-header-fields=") })
        assertTrue(args.contains("--input-ipc-server=${sock}"))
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
