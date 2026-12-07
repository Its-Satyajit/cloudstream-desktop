package com.example.cloudstream.desktop.plugins

import com.lagradost.cloudstream3.plugins.BasePlugin
import kotlinx.serialization.json.Json
import java.io.Closeable
import java.io.File
import java.net.URLClassLoader
import java.util.jar.JarFile

/**
 * Minimal JVM plugin loader for CloudStream-style plugins.
 *
 * Discovery: scans a directory for *.jar files.
 * Loading: reads manifest.json (if present) for pluginClassName, loads class
 * with an isolated URLClassLoader (parent = BasePlugin classloader), instantiates
 * BasePlugin, sets filename, and calls load().
 *
 * Failures are isolated per plugin and returned as [PluginLoadResult.Failure].
 */
class JvmPluginLoader(
    private val json: Json = Json { ignoreUnknownKeys = true }
) {

    fun discover(pluginDir: File): List<File> {
        if (!pluginDir.exists() || !pluginDir.isDirectory) return emptyList()
        return pluginDir.listFiles { file ->
            file.isFile && file.extension.lowercase() in SUPPORTED_EXTENSIONS
        }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()
    }

    fun loadAll(pluginDir: File): List<PluginLoadResult> {
        return discover(pluginDir).map { loadJar(it) }
    }

    fun loadJar(file: File): PluginLoadResult {
        if (!file.exists() || !file.isFile) {
            return PluginLoadResult.Failure(file = file, error = "Plugin file does not exist: ${file.absolutePath}")
        }

        val ext = file.extension.lowercase()
        if (ext == "cs3" || ext == "zip") {
            val manifest = readManifest(file)
            val name = manifest?.name ?: file.nameWithoutExtension
            return PluginLoadResult.Failure(
                file = file,
                className = manifest?.pluginClassName,
                error = "Android/DEX plugin package '$name' ($ext) is not supported by the desktop JVM loader. " +
                    "Real upstream .cs3 plugins require an Android-compat runtime (ADR-0012). " +
                    "Use a JVM-bytecode .jar fixture for local desktop loading."
            )
        }

        var classLoader: URLClassLoader? = null
        return runCatching {
            val manifest = readManifest(file)
            val className = manifest?.pluginClassName?.takeIf { it.isNotBlank() }
                ?: return PluginLoadResult.Failure(file = file, error = "Missing pluginClassName in manifest.json")

            classLoader = URLClassLoader(arrayOf(file.toURI().toURL()), BasePlugin::class.java.classLoader)
            val clazz = classLoader.loadClass(className)
            val instance = clazz.getDeclaredConstructor().newInstance()

            val plugin = instance as? BasePlugin ?: run {
                classLoader?.close()
                return PluginLoadResult.Failure(
                    file = file,
                    className = className,
                    error = "Class $className does not extend BasePlugin"
                )
            }

            plugin.filename = file.absolutePath
            plugin.load()

            PluginLoadResult.Success(
                LoadedPlugin(
                    file = file,
                    className = className,
                    plugin = plugin,
                    manifestName = manifest.name,
                    manifestVersion = manifest.version,
                    classLoader = classLoader
                )
            )
        }.getOrElse { t ->
            (classLoader as? Closeable)?.runCatching { close() }
            PluginLoadResult.Failure(
                file = file,
                error = "Failed to load plugin: ${t.message ?: t::class.java.simpleName}",
                cause = t
            )
        }
    }

    internal fun readManifest(file: File): BasePlugin.Manifest? {
        return runCatching {
            JarFile(file).use { jar ->
                val entry = jar.getJarEntry("manifest.json") ?: return@use null
                val text = jar.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText() }
                json.decodeFromString(BasePlugin.Manifest.serializer(), text)
            }
        }.getOrNull()
    }

    companion object {
        internal val SUPPORTED_EXTENSIONS = setOf("jar", "cs3", "zip")
    }
}
