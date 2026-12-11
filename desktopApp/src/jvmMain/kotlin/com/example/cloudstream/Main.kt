package com.example.cloudstream

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import com.example.cloudstream.bookmarks.BookmarkRepository
import com.example.cloudstream.bookmarks.PersistedBookmarkRepository
import com.example.cloudstream.desktop.storage.AppLogStore
import com.example.cloudstream.desktop.storage.DesktopPaths
import com.example.cloudstream.desktop.storage.FileWatchHistoryStorage
import com.example.cloudstream.desktop.storage.JsonSettingsStore
import com.example.cloudstream.desktop.ui.BookmarksScreen
import com.example.cloudstream.desktop.ui.ContinueWatchingScreen
import com.example.cloudstream.desktop.ui.ExtensionsScreen
import com.example.cloudstream.desktop.ui.HomeScreen
import com.example.cloudstream.desktop.ui.LogsScreen
import com.example.cloudstream.desktop.ui.SettingsScreen
import com.example.cloudstream.watchhistory.PersistedWatchHistoryRepository
import com.example.cloudstream.watchhistory.WatchHistoryRepository
import com.example.cloudstream.desktop.worker.DesktopWorkerLifecycle
import com.example.cloudstream.desktop.worker.WorkerBackedContentProvider
import com.example.cloudstream.desktop.worker.WorkerLaunchConfig
import com.example.cloudstream.desktop.playback.session.MpvSessionManager
import com.example.cloudstream.content.ContentProvider
import com.example.cloudstream.content.DemoContentProvider
import java.io.File
import java.time.Duration

private enum class DesktopSection(val label: String) {
    HOME("Home"),
    CONTINUE_WATCHING("Continue Watching"),
    BOOKMARKS("Bookmarks"),
    EXTENSIONS("Extensions"),
    LOGS("Logs"),
    SETTINGS("Settings")
}

@Composable
fun MainScreen(
    repository: WatchHistoryRepository,
    bookmarks: BookmarkRepository,
    settings: JsonSettingsStore,
    logStore: AppLogStore,
    provider: ContentProvider,
    playbackLauncher: com.example.cloudstream.desktop.playback.PlaybackLauncher = com.example.cloudstream.desktop.playback.DefaultPlaybackLauncher(),
    onActivateDownloaded: (com.example.cloudstream.plugins.DownloadedPlugin) -> Result<String> = { Result.failure(UnsupportedOperationException("Activation unavailable")) },
) {
    var section by remember { mutableStateOf(DesktopSection.HOME) }

    MaterialTheme {
        Row(modifier = Modifier.fillMaxSize()) {
            NavigationRail(modifier = Modifier.fillMaxHeight()) {
                DesktopSection.entries.forEach { item ->
                    NavigationRailItem(
                        selected = section == item,
                        onClick = { section = item },
                        icon = { Text(item.label.take(1)) },
                        label = { Text(item.label) }
                    )
                }
            }
            Column(modifier = Modifier.fillMaxSize()) {
                when (section) {
                    DesktopSection.HOME -> HomeScreen(provider = provider, playbackLauncher = playbackLauncher, bookmarks = bookmarks, settings = settings, watchHistory = repository)
                    DesktopSection.CONTINUE_WATCHING -> ContinueWatchingScreen(
                        repository = repository,
                        provider = provider,
                        playbackLauncher = playbackLauncher
                    )
                    DesktopSection.BOOKMARKS -> BookmarksScreen(repository = bookmarks)
                    DesktopSection.EXTENSIONS -> ExtensionsScreen(onActivateDownloaded = onActivateDownloaded)
                    DesktopSection.LOGS -> LogsScreen(logStore = logStore)
                    DesktopSection.SETTINGS -> SettingsScreen(settings = settings)
                }
            }
        }
    }
}

private fun resolveProviderJar(): File? {
    val prop = System.getProperty("cloudstream.provider.jar")?.takeIf { it.isNotBlank() }
    val env = System.getenv("CLOUDSTREAM_PROVIDER_JAR")?.takeIf { it.isNotBlank() }
    val candidates = listOfNotNull(
        prop?.let(::File),
        env?.let(::File),
        File("plugins/archiveorg-provider/build/libs/archiveorg-provider.jar"),
        File("../plugins/archiveorg-provider/build/libs/archiveorg-provider.jar"),
    )
    return candidates.firstOrNull { it.isFile }
}

private fun loadRealProvider(logStore: AppLogStore, lifecycle: DesktopWorkerLifecycle): ContentProvider {
    val jar = resolveProviderJar()
        ?: run {
            logStore.append("No real provider jar found; falling back to DemoContentProvider")
            return DemoContentProvider()
        }
    return runCatching {
        val classpath = System.getProperty("java.class.path")
            .split(File.pathSeparator)
            .filter { it.isNotBlank() }
        val stagingRoot = DesktopPaths.appDataDir().resolve("staged-plugins")
        val staged = com.example.cloudstream.desktop.worker.WorkerArtifactStager.stageJar(jar, stagingRoot)
        val mgr = lifecycle.getOrCreateWorker {
            com.example.cloudstream.desktop.worker.WorkerProcessManager(
                WorkerLaunchConfig(
                    classpath = classpath,
                    programArgs = listOf("--fixture-root", staged.stagingRoot.toString()),
                    sandboxStagingRoot = staged.stagingRoot.toFile(),
                    handshakeTimeout = Duration.ofSeconds(15),
                )
            )
        }
        mgr.start()
        val loaded = mgr.loadExtension(staged.stagedPath.toString(), requestTimeout = Duration.ofSeconds(30))
        val providerName = loaded.providers.firstOrNull()?.name
        logStore.append("Loaded provider jar ${jar.name} class=${loaded.pluginClassName} provider=${providerName ?: "<none>"}")
        WorkerBackedContentProvider(worker = mgr, providerName = providerName, name = providerName ?: loaded.manifestName ?: "Real Provider")
    }.getOrElse { t ->
        logStore.append("Real provider load failed: ${t.message}")
        DemoContentProvider()
    }
}

fun main() = application {
    val workerLifecycle = DesktopWorkerLifecycle()
    workerLifecycle.installShutdownHook()
    val logStore = AppLogStore().also { it.append("CloudStream Desktop starting") }
    var provider by remember { mutableStateOf<ContentProvider>(loadRealProvider(logStore, workerLifecycle)) }
    logStore.append("Active content provider: ${provider.name}")
    val repository = PersistedWatchHistoryRepository(FileWatchHistoryStorage())
    val bookmarks = PersistedBookmarkRepository(FileWatchHistoryStorage(DesktopPaths.bookmarksFile()))
    val settings = JsonSettingsStore(FileWatchHistoryStorage(DesktopPaths.settingsFile()))
    val playbackLauncher = MpvSessionManager(watchHistoryRepository = repository)
    Runtime.getRuntime().addShutdownHook(Thread({ runCatching { playbackLauncher.close() } }, "cs-mpv-shutdown"))
    logStore.append("Playback backend: external mpv (${MpvSessionManager.resolveMpvExecutable()})")
    val activateDownloaded: (com.example.cloudstream.plugins.DownloadedPlugin) -> Result<String> = { record ->
        runCatching {
            val file = File(record.filePath)
            require(file.isFile) { "Downloaded artifact missing: ${record.filePath}" }
            require(file.name.endsWith(".jar", ignoreCase = true)) { "Only .jar activation is supported in-app right now (cs3 requires dex2jvm config). Use worker smoke/tooling for .cs3." }
            val classpath = System.getProperty("java.class.path").split(File.pathSeparator).filter { it.isNotBlank() }
            val stagingRoot = DesktopPaths.appDataDir().resolve("staged-plugins")
            val staged = com.example.cloudstream.desktop.worker.WorkerArtifactStager.stageJar(file, stagingRoot)
            val mgr = workerLifecycle.getOrCreateWorker {
                com.example.cloudstream.desktop.worker.WorkerProcessManager(
                    WorkerLaunchConfig(
                        classpath = classpath,
                        programArgs = listOf("--fixture-root", staged.stagingRoot.toString()),
                        sandboxStagingRoot = staged.stagingRoot.toFile(),
                        handshakeTimeout = Duration.ofSeconds(15),
                    )
                )
            }
            mgr.start()
            val loaded = mgr.loadExtension(staged.stagedPath.toString(), requestTimeout = Duration.ofSeconds(30))
            val providerName = loaded.providers.firstOrNull()?.name
            provider = WorkerBackedContentProvider(worker = mgr, providerName = providerName, name = providerName ?: loaded.manifestName ?: record.name)
            val msg = "Activated ${record.name} (${loaded.pluginClassName}) provider=${providerName ?: "<none>"}"
            logStore.append(msg)
            msg
        }.onFailure { t -> logStore.append("Activation failed for ${record.name}: ${t.message}") }
    }
    Window(onCloseRequest = {
        playbackLauncher.close()
        workerLifecycle.close()
        exitApplication()
    }, title = "CloudStream Desktop") {
        MainScreen(repository = repository, bookmarks = bookmarks, settings = settings, logStore = logStore, provider = provider, playbackLauncher = playbackLauncher, onActivateDownloaded = activateDownloaded)
    }
}
