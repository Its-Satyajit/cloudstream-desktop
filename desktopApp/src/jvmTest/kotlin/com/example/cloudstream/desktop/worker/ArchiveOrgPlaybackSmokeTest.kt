package com.example.cloudstream.desktop.worker

import com.example.cloudstream.content.StreamSource
import com.example.cloudstream.desktop.playback.ExternalMpvLauncher
import com.example.cloudstream.desktop.playback.PlaybackLaunchRequest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.io.File
import java.time.Duration
import java.util.concurrent.TimeUnit

@EnabledIfEnvironmentVariable(named = "CS_LIVE_PROVIDER_TEST", matches = "1")
class ArchiveOrgPlaybackSmokeTest {
    @Test
    fun `resolved archive link is playable by mpv and launcher builds safe args`() {
        val jar = resolveJar()
        assumeTrue(jar.isFile, "archiveorg provider jar missing: ${jar.absolutePath}")
        val mpv = ProcessBuilder("sh", "-c", "command -v mpv").start().also { it.waitFor(5, TimeUnit.SECONDS) }
        assumeTrue(mpv.exitValue() == 0, "mpv not installed")

        val classpath = System.getProperty("java.class.path").split(File.pathSeparator).filter { it.isNotBlank() }
        val stagingRoot = File(System.getProperty("java.io.tmpdir"), "cs-s2-smoke-${System.nanoTime()}").apply { mkdirs() }
        val staged = WorkerArtifactStager.stageJar(jar, stagingRoot)

        WorkerProcessManager(
            WorkerLaunchConfig(
                classpath = classpath,
                programArgs = listOf("--fixture-root", staged.stagingRoot.toString()),
                sandboxStagingRoot = staged.stagingRoot.toFile(),
                handshakeTimeout = Duration.ofSeconds(15),
            )
        ).use { mgr ->
            mgr.start()
            mgr.loadExtension(staged.stagedPath.toString(), requestTimeout = Duration.ofSeconds(30))
            val results = mgr.search("night of the living dead", providerName = "Archive.org", requestTimeout = Duration.ofSeconds(45))
            assertTrue(results.isNotEmpty(), "no search results")
            val details = mgr.loadDetails(results.first().url, providerName = "Archive.org", requestTimeout = Duration.ofSeconds(45))
            val data = details.dataUrl ?: details.episodes.firstOrNull()?.data
            assertTrue(!data.isNullOrBlank(), "no data url")
            val links = mgr.loadLinks(data!!, providerName = "Archive.org", requestTimeout = Duration.ofSeconds(45))
            val link = links.firstOrNull { it.url.startsWith("https://archive.org/download/") }
            assertTrue(link != null, "no archive download link")

            // E2E launcher arg construction (same path UI uses)
            val launcher = ExternalMpvLauncher(executable = "mpv")
            val req = PlaybackLaunchRequest(
                title = details.name ?: "Archive item",
                source = StreamSource(name = link!!.name ?: "source", url = link.url, referer = link.referer, headers = link.headers)
            )
            val args = launcher.buildArgs(req)
            assertTrue(args.last() == link.url, "URL must be passed as final arg")
            assertTrue(args.any { it.startsWith("--title=") })
            assertFalse(args.any { it.contains(";") || it.contains("&&") })

            // Real playback smoke: mpv can open the resolved URL (no GUI/audio).
            val proc = ProcessBuilder(listOf("mpv", "--no-video", "--ao=null", "--vo=null", "--frames=1", "--really-quiet", link.url))
                .redirectErrorStream(true)
                .start()
            val finished = proc.waitFor(60, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
            }
            val out = proc.inputStream.readBytes().toString(Charsets.UTF_8).take(300)
            assertTrue(finished, "mpv did not finish: $out")
            assertTrue(proc.exitValue() == 0, "mpv exit ${proc.exitValue()}: $out")

            mgr.shutdown()
        }
    }

    private fun resolveJar(): File {
        val prop = System.getProperty("cloudstream.provider.jar")
        val candidates = listOfNotNull(
            prop?.let(::File),
            File("plugins/archiveorg-provider/build/libs/archiveorg-provider.jar"),
            File("../plugins/archiveorg-provider/build/libs/archiveorg-provider.jar"),
            File("../../plugins/archiveorg-provider/build/libs/archiveorg-provider.jar"),
        )
        return candidates.firstOrNull { it.isFile } ?: candidates.first()
    }
}
