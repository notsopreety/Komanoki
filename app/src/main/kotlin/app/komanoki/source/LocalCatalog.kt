package app.komanoki.source

import app.komanoki.novel.Convert
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import app.komanoki.data.Chapter
import app.komanoki.data.Manga
import app.komanoki.ui.reader.Part
import eu.kanade.tachiyomi.util.lang.compareToCaseInsensitiveNaturalOrder
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import uy.kohesive.injekt.api.get

/** Books the user brought along: EPUB novels and comic archives, kept inside the app and read like any other title. */
class LocalCatalog(app: Context, private val novels: Boolean) : Catalog {
    override val info = SourceInfo(if (novels) NOVELS else COMICS, if (novels) "Your books" else "Your comics", "", if (novels) "Novel" else "Manga", novel = novels, origin = Origin.Local, tested = true)
    private val dir = folder(app)

    override suspend fun list(query: Query, page: Int, seen: Int): Found {
        if (page > 1) return Found(emptyList(), false)
        val rows = dir.listFiles { f -> f.extension == if (novels) "epub" else "folder" }.orEmpty().sortedByDescending { it.lastModified() }.mapNotNull { runCatching { describe(it) }.getOrNull() }
        return Found(rows.filter { it.title.contains(query.text, true) }, false)
    }

    private fun describe(file: File): Manga {
        if (novels) return Epub(file).use { e -> Manga(source = info.id, url = file.name, title = e.title.ifEmpty { file.nameWithoutExtension }, author = e.author, description = e.about, genre = e.subjects, cover = e.cover?.let { "book:${file.name}!$it" }, novel = true, status = Status.Completed.ordinal) }
        val name = file.resolve("name.txt").takeIf { it.isFile }?.readText() ?: "Comic"
        val first = file.listFiles { f -> f.extension == "cbz" }.orEmpty().minWithOrNull { a, b -> a.name.compareToCaseInsensitiveNaturalOrder(b.name) }
        val cover = first?.let { archive -> ZipFile(archive).use { images(it).firstOrNull() }?.let { "book:${file.name}/${archive.name}!$it" } }
        return Manga(source = info.id, url = file.name, title = name, cover = cover, status = Status.Completed.ordinal)
    }

    override suspend fun details(row: Manga): Details {
        val file = dir.resolve(row.url)
        if (!file.exists()) error("The file is gone")
        val fresh = describe(file).copy(id = row.id)
        val chapters = if (novels) Epub(file).use { e -> e.chapters.mapIndexed { i, (name, path) -> Chapter(mangaId = row.id, url = "${file.name}!$path", name = name, position = 0, number = i + 1f) } }
        else file.listFiles { f -> f.extension == "cbz" }.orEmpty().sortedWith { a, b -> a.name.compareToCaseInsensitiveNaturalOrder(b.name) }.flatMapIndexed { i, archive ->
            // One archive can hold several chapters, a folder each.
            val folders = ZipFile(archive).use { zip -> images(zip).map { it.substringBeforeLast('/', "") }.distinct() }
            folders.map { f -> Chapter(mangaId = row.id, url = "${file.name}/${archive.name}!$f", name = if (folders.size > 1) f.substringAfterLast('/') else archive.nameWithoutExtension, position = 0, number = chapterNumber(if (folders.size > 1) f else archive.nameWithoutExtension).takeIf { it >= 0 } ?: (i + 1f)) }
        }
        return Details(fresh, chapters.asReversed())
    }

    override suspend fun pages(row: Manga, chapter: Chapter): List<PageRef> {
        val (archive, folder) = chapter.url.split('!', limit = 2)
        return ZipFile(dir.resolve(archive)).use { zip -> images(zip).filter { it.substringBeforeLast('/', "") == folder } }.mapIndexed { i, name -> PageRef("book:$archive!$name", index = i) }
    }

    override suspend fun text(row: Manga, chapter: Chapter): String {
        val (book, path) = chapter.url.split('!', limit = 2)
        val html = ZipFile(dir.resolve(book)).use { it.read(path)!!.decodeToString() }
        val doc = Jsoup.parse(html)
        // Pictures point inside the book; give them an address of their own.
        doc.select("img, image").forEach { img ->
            val src = img.attr("src").ifEmpty { img.attr("xlink:href").ifEmpty { img.attr("href") } }
            if (src.isNotEmpty() && ':' !in src) img.tagName("img").attr("src", "book:$book!${resolve(path, src)}")
        }
        return doc.body().html()
    }

    override suspend fun webUrl(row: Manga): String? = null
    override suspend fun resolve(page: PageRef): String = page.url
    override suspend fun open(page: PageRef, url: String, from: Long): Response = openCover(url)
    override suspend fun openCover(url: String): Response {
        val bytes = bytes(dir, url)
        return Response.Builder().request(Request.Builder().url("http://localhost/").build()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(bytes.toResponseBody()).build()
    }
    override val rewritesImages get() = true

    companion object {
        const val NOVELS = 80090001L
        const val COMICS = 80090002L
        fun folder(app: Context) = File(app.filesDir, "books").apply { mkdirs() }

        /** Reads `book:file!entry`. */
        fun bytes(dir: File, url: String): ByteArray {
            val (file, entry) = url.removePrefix("book:").split('!', limit = 2)
            return ZipFile(dir.resolve(file)).use { it.read(entry) } ?: error("That page is not in the book")
        }

        private fun images(zip: ZipFile) = zip.entries().asSequence().map { it.name }.filter { n -> !n.startsWith("__MACOSX") && n.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif", "avif") }.toList().sortedWith { a, b -> a.compareToCaseInsensitiveNaturalOrder(b) }

        /** Copies picked files in. Comics whose names differ only in their number become one title. */
        suspend fun import(app: Context, uris: List<Uri>): Pair<Int, Int> = withContext(Dispatchers.IO) {
            val dir = folder(app)
            var books = 0
            val comics = HashMap<String, File>()
            uris.forEach { uri ->
                val name = app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Book"
                val temp = File(app.cacheDir, "import")
                app.contentResolver.openInputStream(uri)!!.use { input -> temp.outputStream().use(input::copyTo) }
                val plain = name.substringBeforeLast('.').replace('/', ' ')
                if (temp.inputStream().use { s -> ByteArray(5).also { s.read(it) } }.decodeToString() == "%PDF-") {
                    val drawn = File(app.cacheDir, "import.cbz")
                    try { Convert.pdfToCbz(temp, drawn); drawn.copyTo(temp, true) } finally { drawn.delete() }
                } else if (name.endsWith(".txt", true)) {
                    val made = dir.resolve("${UUID.randomUUID()}.epub")
                    try { Convert.textToEpub(temp, plain, made) } catch (e: Exception) { made.delete(); temp.delete(); throw e }
                    books++
                    temp.delete()
                    return@forEach
                }
                val epub = runCatching { ZipFile(temp).use { it.getEntry("META-INF/container.xml") != null } }.getOrElse { temp.delete(); error("$name is not an EPUB, CBZ, ZIP, PDF or text file") }
                if (epub) { temp.copyTo(dir.resolve("${UUID.randomUUID()}.epub")); books++ }
                else {
                    val base = name.substringBeforeLast('.')
                    val series = base.replace(Regex("""[\s_-]*(?:v|vol|volume|c|ch|chapter|#)?[\s._-]*\d+(?:\.\d+)?\s*(?:\(.*\)|\[.*])*\s*$""", RegexOption.IGNORE_CASE), "").ifEmpty { base }
                    val folder = comics.getOrPut(series) {
                        dir.listFiles { f -> f.extension == "folder" }.orEmpty().firstOrNull { it.resolve("name.txt").let { n -> n.isFile && n.readText() == series } } ?: dir.resolve("${UUID.randomUUID()}.folder").apply { mkdirs(); resolve("name.txt").writeText(series) }
                    }
                    temp.copyTo(folder.resolve("${base.replace('/', ' ').replace('!', ' ')}.cbz"), true)
                }
                temp.delete()
            }
            books to comics.size
        }

        private fun ZipFile.read(name: String) = getEntry(name)?.let { e -> getInputStream(e).use { it.readBytes() } }
        internal fun resolve(base: String, relative: String): String {
            val parts = ArrayDeque(base.substringBeforeLast('/', "").split('/').filter { it.isNotEmpty() })
            Uri.decode(relative.substringBefore('#')).split('/').forEach { when (it) { "", "." -> {}; ".." -> parts.removeLastOrNull(); else -> parts.addLast(it) } }
            return parts.joinToString("/")
        }
    }
}

/** Just enough of the EPUB format to list its chapters. */
class Epub(file: File) : AutoCloseable {
    private val zip = ZipFile(file)
    private fun xml(path: String) = zip.getEntry(path)?.let { e -> Jsoup.parse(zip.getInputStream(e).use { it.readBytes() }.decodeToString(), "", Parser.xmlParser()) }
    private val packagePath = xml("META-INF/container.xml")?.selectFirst("rootfile")?.attr("full-path") ?: error("Not a valid EPUB")
    private val pack = xml(packagePath) ?: error("Not a valid EPUB")
    private val items = pack.select("manifest > item").associateBy { it.attr("id") }
    private fun path(e: Element) = LocalCatalog.resolve(packagePath, e.attr("href"))

    val title = pack.selectFirst("dc|title")?.text().orEmpty()
    val author = pack.select("dc|creator").joinToString(", ") { it.text() }.ifEmpty { null }
    val about = pack.selectFirst("dc|description")?.text()?.let { Jsoup.parse(it).text() }
    val subjects = pack.select("dc|subject").joinToString(", ") { it.text() }.ifEmpty { null }
    val cover = (items.values.firstOrNull { "cover-image" in it.attr("properties") } ?: items[pack.selectFirst("metadata > meta[name=cover]")?.attr("content")] ?: items.values.firstOrNull { it.attr("media-type").startsWith("image/") && "cover" in it.attr("href").lowercase() })?.let(::path)

    /** Name and path of every part, in reading order. */
    val chapters: List<Pair<String, String>> by lazy {
        val names = HashMap<String, String>()
        items.values.firstOrNull { it.attr("media-type") == "application/x-dtbncx+xml" }?.let { ncx ->
            xml(path(ncx))?.select("navPoint")?.forEach { p -> p.selectFirst("content")?.attr("src")?.let { names.putIfAbsent(LocalCatalog.resolve(path(ncx), it), p.selectFirst("navLabel text")?.text().orEmpty()) } }
        }
        items.values.firstOrNull { "nav" in it.attr("properties").split(' ') }?.let { nav -> xml(path(nav))?.select("nav a[href]")?.forEach { names.putIfAbsent(LocalCatalog.resolve(path(nav), it.attr("href")), it.text()) } }
        pack.select("spine > itemref").mapNotNull { items[it.attr("idref")] }.filter { "nav" !in it.attr("properties").split(' ') }.mapIndexed { i, e -> (names[path(e)]?.takeIf { it.isNotBlank() } ?: "Part ${i + 1}") to path(e) }
    }

    override fun close() = zip.close()
}
