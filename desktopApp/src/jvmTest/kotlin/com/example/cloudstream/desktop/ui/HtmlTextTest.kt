package com.example.cloudstream.desktop.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HtmlTextTest {

    @Test
    fun `null and empty pass through`() {
        assertNull(htmlToPlainText(null))
        assertEquals("", htmlToPlainText(""))
    }

    @Test
    fun `plain text remains readable`() {
        val plain = "In this classic horror film, strangers hold up in a rural farmhouse."
        assertEquals(plain, htmlToPlainText(plain))
    }

    @Test
    fun `basic paragraph and bold markup`() {
        val html = "<p>A classic horror film.</p><br><b>Director:</b> George Romero"
        val out = htmlToPlainText(html)!!
        assertTrue(out.contains("A classic horror film."))
        assertTrue(out.contains("Director: George Romero"))
        assertTrue(!out.contains("<"))
    }

    @Test
    fun `multiple paragraphs and line breaks preserved`() {
        val html = "<p>First paragraph.</p><p>Second paragraph.</p>"
        val out = htmlToPlainText(html)!!
        assertTrue(out.contains("First paragraph."))
        assertTrue(out.contains("Second paragraph."))
        // separated, not jammed together
        assertTrue(out.indexOf("First paragraph.") < out.indexOf("Second paragraph."))
        assertTrue(out.contains("\n"))
    }

    @Test
    fun `html entities decoded`() {
        val html = "Tom &amp; Jerry &nbsp; &lt;cartoon&gt; &#39;63"
        val out = htmlToPlainText(html)!!
        assertTrue(out.contains("Tom & Jerry"))
        assertTrue(out.contains("<cartoon>"))
        assertTrue(out.contains("'63"))
        assertTrue(!out.contains("&amp;"))
    }

    @Test
    fun `nested lists keep readable structure`() {
        val html = "<p>Features:</p><ul><li>One</li><li>Two<ul><li>Inner</li></ul></li></ul>"
        val out = htmlToPlainText(html)!!
        assertTrue(out.contains("- One"))
        assertTrue(out.contains("- Two"))
        assertTrue(out.contains("- Inner"))
    }

    @Test
    fun `anchor keeps text and useful url`() {
        val html = """<p>See <a href="https://archive.org/details/foo">source</a>.</p>"""
        val out = htmlToPlainText(html)!!
        assertTrue(out.contains("source"))
        assertTrue(out.contains("https://archive.org/details/foo"))
        assertTrue(!out.contains("<a"))
    }

    @Test
    fun `script and style content excluded`() {
        val html = "<p>Visible</p><script>alert('x')</script><style>body{color:red}</style><p>Also visible</p>"
        val out = htmlToPlainText(html)!!
        assertTrue(out.contains("Visible"))
        assertTrue(out.contains("Also visible"))
        assertTrue(!out.contains("alert"))
        assertTrue(!out.contains("color:red"))
    }

    @Test
    fun `malformed html handled gracefully`() {
        val html = "<p>Broken <b>markup <i>still readable"
        val out = htmlToPlainText(html)!!
        assertTrue(out.contains("Broken"))
        assertTrue(out.contains("markup"))
        assertTrue(out.contains("still readable"))
        assertTrue(!out.contains("<"))
    }

    @Test
    fun `archive org style metadata fixture`() {
        // Representative of Archive.org description containing markup/links/entities.
        val html = """
            <p>Night of the Living Dead is a 1968 independent horror film.</p>
            <p><b>Director:</b> George A. Romero<br>
            <b>Starring:</b> Duane Jones &amp; Judith O&#39;Dea</p>
            <ul>
              <li>Public domain classic</li>
              <li>Source: <a href="https://archive.org/details/NightOfTheLivingDead720p1968">Internet Archive</a></li>
            </ul>
        """.trimIndent()
        val out = htmlToPlainText(html)!!
        assertTrue(out.contains("Night of the Living Dead is a 1968 independent horror film."))
        assertTrue(out.contains("Director: George A. Romero"))
        assertTrue(out.contains("Duane Jones & Judith O'Dea"))
        assertTrue(out.contains("- Public domain classic"))
        assertTrue(out.contains("https://archive.org/details/NightOfTheLivingDead720p1968"))
        assertTrue(!out.contains("<p>"))
        assertTrue(!out.contains("<br>"))
    }
}
