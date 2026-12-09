package com.example.cloudstream.desktop.worker

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.io.File
import java.time.Duration

/**
 * Live-provider integration (network required). Not run in normal builds.
 * Run: CS_LIVE_PROVIDER_TEST=1 ./gradlew :desktopApp:test --tests ArchiveOrgLiveProviderTest -P...
 */
@EnabledIfEnvironmentVariable(named = "CS_LIVE_PROVIDER_TEST", matches = "1")
class ArchiveOrgLiveProviderTest {

    @Test
    fun `archiveorg provider loads searches loads details and resolves links`() {
        val jar = resolveJar()
        assumeTrue(jar.isFile, "archiveorg provider jar missing: ${jar.absolutePath}")

        val classpath = System.getProperty("java.class.path").split(File.pathSeparator).filter { it.isNotBlank() }
        val stagingRoot = File(System.getProperty("java.io.tmpdir"), "cs-m4-live-${System.nanoTime()}").apply { mkdirs() }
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
            val loaded = mgr.loadExtension(staged.stagedPath.toString(), requestTimeout = Duration.ofSeconds(30))
            assertTrue(loaded.providers.any { it.name == "Archive.org" }, "Archive.org provider not registered: ${loaded.providers}")

            val results = try {
                mgr.search("night of the living dead", providerName = "Archive.org", requestTimeout = Duration.ofSeconds(45))
            } catch (t: Throwable) {
                System.err.println("STDERR=" + mgr.stderrSnapshot().takeLast(40))
                throw t
            }
            assertTrue(results.isNotEmpty(), "search returned no results")
            val first = results.first()
            assertTrue(first.name.isNotBlank(), "result name blank")
            assertTrue(first.url.contains("archive.org/details/"), "unexpected result url: ${first.url}")

            val details = mgr.loadDetails(first.url, providerName = "Archive.org", requestTimeout = Duration.ofSeconds(45))
            assertTrue(!details.name.isNullOrBlank(), "details name missing")
            val data = details.dataUrl ?: details.episodes.firstOrNull()?.data
            assertTrue(!data.isNullOrBlank(), "no playable data from details")

            val links = mgr.loadLinks(data!!, providerName = "Archive.org", requestTimeout = Duration.ofSeconds(45))
            assertTrue(links.isNotEmpty(), "no links resolved")
            assertTrue(links.any { it.url.startsWith("https://archive.org/download/") }, "unexpected link urls: ${links.map { it.url }}")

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
