package com.example.cloudstream.worker

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/** M3.3 worker IPC protocol (versioned). Not a security boundary by itself. */
object WorkerProtocol {
    const val VERSION: Int = 1
    const val MAX_FRAME_BYTES: Int = 4 * 1024 * 1024 // 4 MiB hard cap
    const val DEFAULT_TIMEOUT_MS: Long = 30_000
}

@Serializable
enum class WorkerMessageType {
    HELLO,
    HELLO_OK,
    LOAD_EXTENSION,
    EXTENSION_LOADED,
    LIST_PROVIDERS,
    PROVIDERS,
    SEARCH,
    SEARCH_RESULTS,
    GET_MAIN_PAGE,
    MAIN_PAGE_RESULT,
    LOAD_DETAILS,
    DETAILS_RESULT,
    LOAD_LINKS,
    LINKS_RESULT,
    CANCEL,
    SHUTDOWN,
    SHUTDOWN_OK,
    ERROR
}

@Serializable
data class WorkerFrame(
    val protocolVersion: Int = WorkerProtocol.VERSION,
    val requestId: String? = null,
    val type: WorkerMessageType,
    val payload: JsonElement? = null
)

@Serializable
data class HelloPayload(
    val workerVersion: String = "m3.3-dev",
    val pid: Long? = null
)

@Serializable
data class LoadExtensionPayload(
    val pluginPath: String,
    val className: String? = null,
    val manifestSidecarPath: String? = null
)

@Serializable
data class ExtensionLoadedPayload(
    val pluginClassName: String,
    val manifestName: String? = null,
    val manifestVersion: Int? = null,
    val providers: List<ProviderInfo> = emptyList()
)

@Serializable
data class ProviderInfo(
    val name: String,
    val mainUrl: String? = null,
    val lang: String? = null
)

@Serializable
data class ProvidersPayload(
    val providers: List<ProviderInfo> = emptyList()
)

@Serializable
data class SearchPayload(val query: String, val providerName: String? = null, val page: Int = 1)

@Serializable
data class SearchResultItem(val name: String, val url: String, val apiName: String? = null, val type: String? = null)

@Serializable
data class SearchResultsPayload(val items: List<SearchResultItem> = emptyList())

@Serializable
data class GetMainPagePayload(val providerName: String, val page: Int = 1)

@Serializable
data class MainPageResultPayload(val items: List<SearchResultItem> = emptyList())

@Serializable
data class LoadDetailsPayload(val providerName: String, val url: String)

@Serializable
data class EpisodeResultItem(
    val name: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val data: String? = null,
)

@Serializable
data class DetailsResultPayload(
    val name: String? = null,
    val url: String? = null,
    val plot: String? = null,
    val year: Int? = null,
    val type: String? = null,
    val dataUrl: String? = null,
    val episodes: List<EpisodeResultItem> = emptyList(),
)

@Serializable
data class LoadLinksPayload(val providerName: String, val data: String)

@Serializable
data class LinkItem(
    val name: String? = null,
    val url: String,
    val quality: Int? = null,
    val referer: String? = null,
    val isM3u8: Boolean = false,
    val isDash: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
)

@Serializable
data class LinksResultPayload(val links: List<LinkItem> = emptyList(), val executed: Boolean = false)

@Serializable
data class WorkerErrorCause(
    val type: String,
    val message: String,
)

@Serializable
data class ErrorPayload(
    val code: String,
    val message: String,
    val fatal: Boolean = false,
    val operation: String? = null,
    val exceptionClass: String? = null,
    val causes: List<WorkerErrorCause> = emptyList(),
)
