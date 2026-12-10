package com.lagradost.cloudstream3.network

import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.Response
import java.net.URI

/**
 * Desktop JVM stub for upstream Android CloudflareKiller.
 *
 * Upstream implementation relies on Android WebView/CookieManager to solve CF challenges.
 * Desktop has no WebView backend (ADR-0012 / WebViewResolver.jvm throws UnsupportedOperationException).
 * This stub preserves API shape for plugin classloading but does NOT bypass challenges (fail-closed/no-op).
 */
class CloudflareKiller : Interceptor {
    companion object {
        const val TAG = "CloudflareKiller"
        val ERROR_CODES = listOf(403, 503)
        val CLOUDFLARE_SERVERS = listOf("cloudflare-nginx", "cloudflare")

        fun parseCookieMap(cookie: String): Map<String, String> {
            return cookie.split(";").mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) return@mapNotNull null
                val k = part.substring(0, idx).trim()
                val v = part.substring(idx + 1).trim()
                if (k.isBlank() || v.isBlank()) null else k to v
            }.toMap()
        }
    }

    val savedCookies: MutableMap<String, Map<String, String>> = mutableMapOf()

    fun getCookieHeaders(url: String): Headers {
        val cookies = runCatching { savedCookies[URI(url).host].orEmpty() }.getOrDefault(emptyMap())
        if (cookies.isEmpty()) return Headers.headersOf()
        val cookieHeader = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        return Headers.headersOf("Cookie", cookieHeader)
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        // No desktop WebView/CF bypass. Proceed untouched; real 403/challenge responses surface to caller.
        return chain.proceed(chain.request())
    }
}
