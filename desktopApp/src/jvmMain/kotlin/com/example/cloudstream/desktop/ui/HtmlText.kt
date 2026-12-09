package com.example.cloudstream.desktop.ui

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor

/**
 * Converts provider-supplied HTML metadata to readable plain text for UI display.
 * Raw metadata stays unchanged in the domain model; call this at presentation boundary only.
 */
fun htmlToPlainText(html: String?): String? {
    if (html.isNullOrEmpty()) return html
    // Fast path: plain text with no tag/entity markers.
    if ('<' !in html && '&' !in html) return html

    val doc = Jsoup.parseBodyFragment(html)
    doc.select("script, style, noscript, template").remove()

    val sb = StringBuilder()
    NodeTraversor.traverse(object : NodeVisitor {
        override fun head(node: Node, depth: Int) {
            when (node) {
                is TextNode -> sb.append(node.text())
                is Element -> {
                    val tag = node.normalName()
                    if (tag == "li") {
                        ensureLineStart(sb)
                        sb.append("- ")
                    } else if (tag == "br") {
                        sb.append('\n')
                    } else if (tag in BLOCK_TAGS && sb.isNotEmpty()) {
                        ensureBlockBreak(sb)
                    }
                    if (tag == "a") {
                        // text is emitted by child TextNodes; URL appended on tail if useful
                    }
                }
            }
        }

        override fun tail(node: Node, depth: Int) {
            if (node is Element) {
                val tag = node.normalName()
                if (tag in BLOCK_TAGS) {
                    ensureBlockBreak(sb)
                } else if (tag == "a") {
                    val href = node.attr("href").trim()
                    val text = node.text().trim()
                    if (href.isNotEmpty() && href != text && !text.contains(href)) {
                        sb.append(" (").append(href).append(')')
                    }
                }
            }
        }
    }, doc.body())

    return sb.toString()
        .replace(Regex("[ \\t]+"), " ")
        .replace(Regex(" *\\n *"), "\n")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()
        .ifEmpty { "" }
}

private val BLOCK_TAGS = setOf(
    "p", "div", "section", "article", "header", "footer", "main",
    "h1", "h2", "h3", "h4", "h5", "h6",
    "ul", "ol", "li", "pre", "blockquote", "table", "tr"
)

private fun ensureBlockBreak(sb: StringBuilder) {
    if (sb.isEmpty()) return
    if (sb.endsWith("\n\n")) return
    if (sb.endsWith('\n')) {
        sb.append('\n')
    } else {
        sb.append("\n\n")
    }
}

private fun ensureLineStart(sb: StringBuilder) {
    if (sb.isEmpty() || sb.endsWith('\n')) return
    sb.append('\n')
}
