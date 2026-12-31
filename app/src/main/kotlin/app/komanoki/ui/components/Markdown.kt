package app.komanoki.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first

/** Headings, lists, bold, italics, code and links: what release notes and personal notes need. */
@Composable
fun Markdown(text: String, modifier: Modifier = Modifier) {
    val link = MaterialTheme.colorScheme.primary
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        text.replace("\r", "").split('\n').forEach { raw ->
            val line = raw.trim()
            when {
                line.isEmpty() -> {}
                line.startsWith("#") -> Text(inline(line.trimStart('#').trim(), link), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMediumEmphasized)
                line.startsWith("- ") || line.startsWith("* ") -> Row(Modifier.padding(start = 4.dp), Arrangement.spacedBy(10.dp)) {
                    Text("•", color = link)
                    Text(inline(line.drop(2), link))
                }
                line.startsWith("> ") -> Text(inline(line.drop(2), link), Modifier.padding(start = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> Text(inline(line, link))
            }
        }
    }
}

private val Marks = Regex("""\*\*(.+?)\*\*|\*(.+?)\*|`(.+?)`|\[(.+?)]\((https?://.+?)\)""")

private fun inline(text: String, link: Color): AnnotatedString = buildAnnotatedString {
    var at = 0
    Marks.findAll(text).forEach { m ->
        append(text, at, m.range.first)
        val (bold, italic, code, label, url) = m.destructured
        when {
            bold.isNotEmpty() -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(bold) }
            italic.isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(italic) }
            code.isNotEmpty() -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(code) }
            else -> withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = link)))) { append(label) }
        }
        at = m.range.last + 1
    }
    append(text, at, text.length)
}
