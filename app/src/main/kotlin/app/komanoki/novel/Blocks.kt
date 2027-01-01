package app.komanoki.novel

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import app.komanoki.data.Swap
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/** A chapter's text, cut into what the reader draws one by one. */
sealed interface Block {
    data class Words(val text: AnnotatedString, val heading: Boolean = false, val centre: Boolean = false) : Block
    data class Picture(val url: String) : Block
    data object Rule : Block
}

private val Breaks = setOf("p", "div", "section", "article", "blockquote", "li", "ul", "ol", "table", "tr", "h1", "h2", "h3", "h4", "h5", "h6", "body", "center", "figure", "aside")

/** Turns a chapter's HTML into blocks: paragraphs keep bold, italics and strikes, everything else is dropped. [fix] may reword each run of text. */
fun blocksOf(html: String, fix: (String) -> String = { it }): List<Block> {
    val doc = Jsoup.parseBodyFragment(if ('<' in html) html else html.split('\n').joinToString("") { "<p>$it</p>" })
    doc.select("script, style, iframe, form, button, input, noscript, ins, .ads, [class*=advert]").remove()
    val out = ArrayList<Block>()
    var text = AnnotatedString.Builder()
    fun flush(heading: Boolean = false, centre: Boolean = false) {
        val built = text.toAnnotatedString()
        val start = built.text.indexOfFirst { !it.isWhitespace() && it != '\u00a0' }
        if (start >= 0) out += Block.Words(built.subSequence(start, built.text.indexOfLast { !it.isWhitespace() && it != '\u00a0' } + 1), heading, centre)
        text = AnnotatedString.Builder()
    }
    fun walk(node: Node) {
        when (node) {
            is TextNode -> {
                val t = node.wholeText.replace(Regex("[ \\t\\r\\n]+"), " ").let(fix)
                if (t.isNotEmpty() && !(t == " " && text.length == 0)) text.append(t)
            }
            is Element -> when (val tag = node.normalName()) {
                "br" -> flush()
                "hr" -> { flush(); out += Block.Rule }
                "img" -> { flush(); node.attr("src").ifEmpty { node.attr("data-src") }.takeIf { it.isNotEmpty() }?.let { out += Block.Picture(it) } }
                in Breaks -> {
                    flush()
                    if (tag == "li") text.append("• ")
                    node.childNodes().forEach(::walk)
                    flush(tag.length == 2 && tag[0] == 'h', tag == "center" || "center" in node.attr("style") || node.attr("align") == "center")
                }
                else -> {
                    val style = when (tag) {
                        "b", "strong" -> SpanStyle(fontWeight = FontWeight.Bold)
                        "i", "em", "cite" -> SpanStyle(fontStyle = FontStyle.Italic)
                        "u" -> SpanStyle(textDecoration = TextDecoration.Underline)
                        "s", "del", "strike" -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                        else -> null
                    }
                    // A paragraph inside a styled element starts a new builder, so only pop what was pushed there.
                    val builder = text
                    if (style != null) builder.pushStyle(style)
                    node.childNodes().forEach(::walk)
                    if (style != null && builder === text) builder.pop()
                }
            }
        }
    }
    walk(doc.body())
    flush()
    return out
}

/** Applies the reader's own word swaps. A pattern that does not compile is left out rather than breaking the chapter. */
fun swapper(swaps: List<Swap>): (String) -> String {
    val rules = swaps.filter { it.find.isNotEmpty() }.mapNotNull { s ->
        val regex = runCatching { if (s.pattern) Regex(s.find) else Regex(Regex.escape(s.find), RegexOption.IGNORE_CASE) }.getOrNull() ?: return@mapNotNull null
        regex to if (s.pattern) s.with else Regex.escapeReplacement(s.with)
    }
    if (rules.isEmpty()) return { it }
    return { text -> rules.fold(text) { t, (find, with) -> runCatching { t.replace(find, with) }.getOrDefault(t) } }
}
