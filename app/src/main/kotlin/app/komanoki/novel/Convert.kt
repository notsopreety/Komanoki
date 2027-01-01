package app.komanoki.novel

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Turns files that are not books yet into ones the readers know: text into EPUB, PDF into a comic archive. */
object Convert {
    private val Heading = Regex(
        """^\s*(?:(?:chapter|part|book|volume|act|episode|prologue|epilogue|interlude|preface|introduction|afterword|capítulo|chapitre|kapitel|глава)\b.{0,80}|第\s*[0-9０-９一二三四五六七八九十百千零〇两]+\s*[章节回話话卷部].{0,60}|[IVXLC]{1,7}\.?|\d{1,4}\.?)\s*$""",
        RegexOption.IGNORE_CASE,
    )
    private const val LONG = 24_000

    /** Plain text as named chapters. Without headings it is cut where paragraphs end, so no page gets endless. */
    fun chapters(text: String): List<Pair<String, List<String>>> {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').removePrefix("\uFEFF").split('\n')
        // Blank lines part paragraphs, unless the file uses none; then every line is one.
        val loose = lines.count { it.isBlank() } > lines.size / 12
        val out = ArrayList<Pair<String, ArrayList<String>>>()
        val open = StringBuilder()
        fun flush() {
            if (open.isNotBlank()) { if (out.isEmpty()) out += "Start" to ArrayList(); out.last().second += open.toString().trim() }
            open.clear()
        }
        lines.forEachIndexed { i, line ->
            val alone = lines.getOrNull(i - 1).isNullOrBlank() || !loose
            when {
                alone && line.isNotBlank() && Heading.matches(line) -> { flush(); out += line.trim() to ArrayList() }
                line.isBlank() -> flush()
                loose -> open.append(if (open.isEmpty()) "" else " ").append(line.trim())
                else -> { open.append(line); flush() }
            }
        }
        flush()
        // A table of contents makes headings with nothing below them.
        val kept = out.filter { it.second.isNotEmpty() }
        return kept.flatMap { (name, body) ->
            if (body.sumOf { it.length } <= LONG * 2) return@flatMap listOf(name to body)
            val parts = ArrayList<ArrayList<String>>()
            var size = LONG
            body.forEach { p -> if (size >= LONG) { parts += ArrayList<String>(); size = 0 }; parts.last() += p; size += p.length }
            parts.mapIndexed { i, p -> (if (i == 0) name else "$name (${i + 1})") to p }
        }
    }

    /** UTF-8 when it is valid, else what its first bytes say, else the old western one. */
    fun decode(bytes: ByteArray): String {
        if (bytes.size > 1) {
            if (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) return String(bytes, Charsets.UTF_16LE)
            if (bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) return String(bytes, Charsets.UTF_16BE)
        }
        for (name in listOf("UTF-8", "GB18030", "windows-1252")) {
            try {
                val text = Charset.forName(name).newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
                // The Chinese one accepts nearly anything; believe it only when Chinese comes out.
                if (name != "GB18030" || text.take(4000).count { it in '\u4e00'..'\u9fff' } > text.take(4000).length / 5) return text
            } catch (_: CharacterCodingException) {}
        }
        return String(bytes, Charsets.ISO_8859_1)
    }

    fun textToEpub(source: File, title: String, target: File) {
        val chapters = chapters(decode(source.readBytes())).ifEmpty { error("$title has no text in it") }
        ZipOutputStream(target.outputStream().buffered()).use { zip ->
            fun put(name: String, text: String) { zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
            val type = "application/epub+zip".toByteArray()
            zip.putNextEntry(ZipEntry("mimetype").apply { method = ZipEntry.STORED; size = type.size.toLong(); crc = CRC32().apply { update(type) }.value })
            zip.write(type)
            zip.closeEntry()
            put("META-INF/container.xml", """<?xml version="1.0"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            chapters.forEachIndexed { i, (name, body) ->
                put("c$i.xhtml", """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml"><head><title>${x(name)}</title></head><body>${body.joinToString("") { "<p>${x(it)}</p>" }}</body></html>""")
            }
            put("nav.xhtml", """<?xml version="1.0" encoding="utf-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>Contents</title></head><body><nav epub:type="toc"><ol>${chapters.withIndex().joinToString("") { (i, c) -> "<li><a href=\"c$i.xhtml\">${x(c.first)}</a></li>" }}</ol></nav></body></html>""")
            put(
                "book.opf",
                """<?xml version="1.0" encoding="utf-8"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">urn:uuid:${UUID.randomUUID()}</dc:identifier><dc:title>${x(title)}</dc:title><dc:language>und</dc:language></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>${chapters.indices.joinToString("") { "<item id=\"c$it\" href=\"c$it.xhtml\" media-type=\"application/xhtml+xml\"/>" }}</manifest><spine>${chapters.indices.joinToString("") { "<itemref idref=\"c$it\"/>" }}</spine></package>""",
            )
        }
    }

    /** Draws every page once, wide enough for a tablet. */
    fun pdfToCbz(source: File, target: File) {
        ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            val pdf = try { PdfRenderer(fd) } catch (_: SecurityException) { error("This PDF is locked with a password") }
            pdf.use {
                ZipOutputStream(target.outputStream().buffered()).use { zip ->
                    zip.setLevel(0)
                    for (i in 0 until pdf.pageCount) pdf.openPage(i).use { page ->
                        val width = 1400
                        val height = (width.toLong() * page.height / page.width.coerceAtLeast(1)).toInt().coerceIn(1, 8000)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        zip.putNextEntry(ZipEntry("%04d.jpg".format(java.util.Locale.ROOT, i)))
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 86, zip)
                        zip.closeEntry()
                        bitmap.recycle()
                    }
                }
            }
        }
    }

    private fun x(text: String) = text.filter { it >= ' ' || it == '\t' }.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
