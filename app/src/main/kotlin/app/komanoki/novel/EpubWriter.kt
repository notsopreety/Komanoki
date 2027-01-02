package app.komanoki.novel

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.komanoki.Container
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Chapter
import app.komanoki.data.Manga
import app.komanoki.data.friendly
import app.komanoki.image.Cover
import app.komanoki.ui.components.Line
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Entities

/** Writes chapters of a novel as an EPUB 3 any e-reader opens. */
suspend fun writeEpub(c: Container, manga: Manga, chapters: List<Chapter>, target: Uri, app: Context, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
    val out = app.contentResolver.openOutputStream(target, "wt") ?: error("Could not write to that file")
    ZipOutputStream(out.buffered()).use { zip ->
        fun put(name: String, bytes: ByteArray) { zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() }
        // The first entry must be stored as it is, so readers can recognise the file.
        val type = "application/epub+zip".toByteArray()
        zip.putNextEntry(ZipEntry("mimetype").apply { method = ZipEntry.STORED; size = type.size.toLong(); crc = CRC32().apply { update(type) }.value })
        zip.write(type)
        zip.closeEntry()
        put("META-INF/container.xml", """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""".toByteArray())
        val cover = manga.cover?.let { url -> runCatching { c.images.cover(Cover(manga.source, url)).use { it.data.toFile().readBytes() } }.getOrNull() }
        if (cover != null) put("cover.jpg", cover)
        chapters.forEachIndexed { i, ch ->
            val doc = Jsoup.parseBodyFragment(c.library.text(manga, ch))
            doc.select("script, style, iframe, img").remove()
            doc.outputSettings().syntax(Document.OutputSettings.Syntax.xml).escapeMode(Entities.EscapeMode.xhtml)
            put("c$i.xhtml", """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>${x(ch.name)}</title></head><body><h2>${x(ch.name)}</h2>${doc.body().html()}</body></html>""".toByteArray())
            onProgress((i + 1f) / chapters.size)
        }
        put("nav.xhtml", """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>Contents</title></head><body><nav epub:type="toc"><ol>${chapters.withIndex().joinToString("") { (i, ch) -> "<li><a href=\"c$i.xhtml\">${x(ch.name)}</a></li>" }}</ol></nav></body></html>""".toByteArray())
        put(
            "book.opf",
            """<?xml version="1.0" encoding="utf-8"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">urn:uuid:${UUID.randomUUID()}</dc:identifier><dc:title>${x(manga.title)}</dc:title><dc:language>en</dc:language>${manga.author?.let { "<dc:creator>${x(it)}</dc:creator>" }.orEmpty()}${manga.description?.let { "<dc:description>${x(it)}</dc:description>" }.orEmpty()}${if (cover != null) "<meta name=\"cover\" content=\"cover\"/>" else ""}<meta property="dcterms:modified">${Instant.now().truncatedTo(ChronoUnit.SECONDS)}</meta></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>${if (cover != null) "<item id=\"cover\" href=\"cover.jpg\" media-type=\"image/jpeg\" properties=\"cover-image\"/>" else ""}${chapters.indices.joinToString("") { "<item id=\"c$it\" href=\"c$it.xhtml\" media-type=\"application/xhtml+xml\"/>" }}</manifest><spine>${chapters.indices.joinToString("") { "<itemref idref=\"c$it\"/>" }}</spine></package>""".toByteArray(),
        )
    }
}

/** Every chapter one after the other, without any formatting. */
suspend fun writeText(c: Container, manga: Manga, chapters: List<Chapter>, target: Uri, app: Context, onProgress: (Float) -> Unit) = withContext(Dispatchers.IO) {
    (app.contentResolver.openOutputStream(target, "wt") ?: error("Could not write to that file")).bufferedWriter().use { out ->
        out.write(manga.title + "\n")
        manga.author?.let { out.write(it + "\n") }
        chapters.forEachIndexed { i, chapter ->
            out.write("\n\n" + chapter.name + "\n\n")
            blocksOf(c.library.text(manga, chapter)) { it }.forEach { b -> if (b is Block.Words) out.write(b.text.text + "\n\n") }
            onProgress((i + 1f) / chapters.size)
        }
    }
}

private fun x(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

@Composable
fun EpubSheet(manga: Manga, all: List<Chapter>, plain: Boolean = false, close: () -> Unit) {
    val c = LocalContainer.current
    val context = LocalContext.current.applicationContext
    var picked by remember { mutableStateOf<List<Chapter>?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    val target = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(if (plain) "text/plain" else "application/epub+zip")) { uri ->
        val list = picked
        if (uri != null && list != null) {
            progress = 0f
            c.scope.launch {
                result = try { if (plain) writeText(c, manga, list, uri, context) { progress = it } else writeEpub(c, manga, list, uri, context) { progress = it }; "Done" } catch (e: Exception) { e.friendly() }
                progress = null
            }
        }
    }
    val ordered = remember(all) { all.asReversed() }
    val options = listOf("Saved chapters" to ordered.filter { it.downloaded }, "Unread chapters" to ordered.filterNot { it.read }, "Every chapter" to ordered)
    ModalBottomSheet(close) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            Text(if (plain) "Save as plain text" else "Export as EPUB", Modifier.padding(8.dp), style = MaterialTheme.typography.headlineSmallEmphasized)
            progress?.let { p -> LinearWavyProgressIndicator({ p }, Modifier.fillMaxWidth().padding(8.dp)) }
            result?.let { Text(it, Modifier.padding(8.dp)) }
            options.forEachIndexed { i, (name, list) ->
                Line(name, i, options.size, R.drawable.ic_upload_file, if (list.size == 1) "1 chapter" else "${list.size} chapters", enabled = list.isNotEmpty() && progress == null) {
                    picked = list
                    target.launch(manga.title.replace(Regex("[\\\\/:*?\"<>|]"), " ").take(80) + if (plain) ".txt" else ".epub")
                }
            }
        }
    }
}
