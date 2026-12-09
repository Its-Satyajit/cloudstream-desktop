package com.example.cloudstream.worker

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorkerErrorDiagnosticsTest {
    @Test
    fun `redact strips urls and secrets`() {
        val msg = "GET https://x.test/path?token=abc&sig=zzz failed Authorization: Bearer SECRET cookie=abc"
        val r = WorkerErrorDiagnostics.redact(msg)
        assertFalse(r.contains("abc"))
        assertFalse(r.contains("SECRET"))
        assertFalse(r.contains("/path"))
        assertTrue(r.contains("<redacted>"))
    }

    @Test
    fun `cause chain is bounded and includes type`() {
        var t: Throwable = IllegalStateException("root https://a.b/c?token=1")
        repeat(10) { t = RuntimeException("wrap $it", t) }
        val chain = WorkerErrorDiagnostics.causeChain(t, maxDepth = 4)
        assertEquals(5, chain.size) // 4 + truncation marker
        assertEquals("cycle_or_depth_limited", chain.last().type)
        assertTrue(chain.first().type.contains("RuntimeException"))
        assertFalse(chain.any { it.message.contains("token=1") })
    }
}

class WorkerNewPipeInitTest {
    @Test
    fun `downloader without proxy fails closed`() {
        val d = RestrictedProxyNewPipeDownloader(null)
        val err = runCatching {
            // minimal valid request
            org.schabi.newpipe.extractor.downloader.Request("GET", "https://example.com", emptyMap(), null, null, false)
            d.execute(org.schabi.newpipe.extractor.downloader.Request("GET", "https://example.com", emptyMap(), null, null, false))
        }.exceptionOrNull()
        assertTrue(err is java.io.IOException)
        val msg = err!!.message ?: ""
        assertTrue(msg.contains("direct egress denied") || msg.contains("Network disabled"))
    }
}
