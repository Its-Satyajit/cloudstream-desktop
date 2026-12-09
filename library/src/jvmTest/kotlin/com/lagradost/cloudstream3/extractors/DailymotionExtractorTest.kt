package com.lagradost.cloudstream3.extractors

import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DailymotionExtractorTest {
    private fun meta(json: String): Dailymotion.Metadata = parseJson(json)

    @Test
    fun `subtitles map shape parses labels and urls`() {
        val m = meta(
            """
            {
              "qualities":{"auto":[{"type":"application/x-mpegURL","url":"https://example.test/master.m3u8"}]},
              "subtitles":{"enable":true,"data":{"en":{"label":"English","urls":["https://example.test/en.vtt"]}}}
            }
            """.trimIndent()
        )
        val subs = m.subtitles?.entries().orEmpty()
        assertEquals(1, subs.size)
        assertEquals("English", subs[0].label)
        assertEquals(listOf("https://example.test/en.vtt"), subs[0].urls)
        assertEquals("https://example.test/master.m3u8", m.qualities?.get("auto")?.first()?.url)
    }

    @Test
    fun `subtitles array shape parses without breaking video extraction`() {
        val m = meta(
            """
            {
              "qualities":{"auto":[{"type":"application/x-mpegURL","url":"https://example.test/master.m3u8"}]},
              "subtitles":{"enable":true,"data":[{"label":"English","urls":["https://example.test/en.vtt"]},{"label":"French","urls":["https://example.test/fr.vtt"]}]}
            }
            """.trimIndent()
        )
        val subs = m.subtitles?.entries().orEmpty()
        assertEquals(listOf("English", "French"), subs.map { it.label })
        assertTrue(m.qualities?.get("auto")?.first()?.url?.contains(".m3u8") == true)
    }

    @Test
    fun `missing subtitles still allows video extraction`() {
        val m = meta("""{"qualities":{"auto":[{"type":"application/x-mpegURL","url":"https://example.test/master.m3u8"}]}}""")
        assertTrue(m.subtitles?.entries().orEmpty().isEmpty())
        assertEquals("https://example.test/master.m3u8", m.qualities?.get("auto")?.first()?.url)
    }

    @Test
    fun `null or empty subtitle data is ignored`() {
        val nullData = meta("""{"qualities":{"auto":[{"url":"https://example.test/a.m3u8"}]},"subtitles":{"enable":false,"data":null}}""")
        val emptyArr = meta("""{"qualities":{"auto":[{"url":"https://example.test/a.m3u8"}]},"subtitles":{"enable":false,"data":[]}}""")
        val emptyMap = meta("""{"qualities":{"auto":[{"url":"https://example.test/a.m3u8"}]},"subtitles":{"enable":false,"data":{}}}""")
        assertTrue(nullData.subtitles?.entries().orEmpty().isEmpty())
        assertTrue(emptyArr.subtitles?.entries().orEmpty().isEmpty())
        assertTrue(emptyMap.subtitles?.entries().orEmpty().isEmpty())
    }

    @Test
    fun `malformed subtitle entries are skipped but valid entries and video remain`() {
        val m = meta(
            """
            {
              "qualities":{"auto":[{"type":"application/x-mpegURL","url":"https://example.test/master.m3u8"}]},
              "subtitles":{"enable":true,"data":[{"label":"English","urls":["https://example.test/en.vtt"]},{"label":123,"urls":"bad"},{ "oops": true },"bad"]}
            }
            """.trimIndent()
        )
        val subs = m.subtitles?.entries().orEmpty()
        assertTrue(subs.any { it.label == "English" && it.urls?.contains("https://example.test/en.vtt") == true })
        assertEquals("https://example.test/master.m3u8", m.qualities?.get("auto")?.first()?.url)
    }

    @Test
    fun `malformed subtitle container does not break metadata parse`() {
        val m = meta(
            """
            {
              "qualities":{"auto":[{"type":"application/x-mpegURL","url":"https://example.test/master.m3u8"}]},
              "subtitles":{"enable":true,"data":"bad"}
            }
            """.trimIndent()
        )
        assertTrue(m.subtitles?.entries().orEmpty().isEmpty())
        assertEquals("https://example.test/master.m3u8", m.qualities?.get("auto")?.first()?.url)
    }
}
