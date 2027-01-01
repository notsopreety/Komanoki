package app.komanoki.opds

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import eu.kanade.tachiyomi.network.awaitSuccess
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

// The feed rules follow the OPDS reader of Kotatsu-Redo (GPL-3.0).

/** A book server, such as Calibre, Kavita, Komga or a public library. */
@Serializable
data class BookServer(val id: String, val name: String, val url: String, val user: String = "", val password: String = "") {
    private fun mine(target: String): Boolean {
        val a = url.toHttpUrlOrNull() ?: return false
        val b = target.toHttpUrlOrNull() ?: return false
        return a.host == b.host && a.port == b.port && a.scheme == b.scheme
    }

    /** The password only ever goes to the server it belongs to. */
    fun auth(target: String): String? = if ((user.isEmpty() && password.isEmpty()) || !mine(target)) null else Credentials.basic(user, password, Charsets.UTF_8)
}

class Offering(val url: String, val type: String, val length: Long?) {
    /** The ending of a file we can open, or null. */
    val kind: String? = when (type) {
        "application/epub+zip" -> "epub"
        "application/pdf" -> "pdf"
        "text/plain" -> "txt"
        "application/x-cbz", "application/vnd.comicbook+zip", "application/zip", "application/x-zip-compressed" -> "cbz"
        else -> url.substringBefore('?').substringAfterLast('.', "").lowercase().takeIf { it in setOf("epub", "cbz", "pdf", "txt") }
    }
}

class ShelfEntry(val id: String, val title: String, val authors: String, val about: String?, val cover: String?, val folder: String?, val files: List<Offering>)
class Feed(val title: String, val entries: List<ShelfEntry>, val next: String?, val search: String?)

object FeedReader {
    private const val GET = "http://opds-spec.org/acquisition"
    private val Elsewhere = setOf("self", "start", "up", "next", "previous", "prev", "first", "last", "search", "alternate", "related", "http://opds-spec.org/crawlable")

    fun parse(xml: String, base: String): Feed {
        val root = Jsoup.parse(xml, "", Parser.xmlParser()).children().firstOrNull { it.plain() == "feed" } ?: error("That address is not a book catalogue (OPDS)")
        val links = root.children().filter { it.plain() == "link" }
        fun link(rel: String) = links.firstOrNull { it.attr("rel") == rel }?.let { resolve(base, it.attr("href")) }
        return Feed(root.child("title").orEmpty(), root.children().filter { it.plain() == "entry" }.mapNotNull { entry(it, base) }, link("next"), link("search"))
    }

    private fun entry(e: Element, base: String): ShelfEntry? {
        var cover: String? = null
        var small: String? = null
        var folder: String? = null
        val files = ArrayList<Offering>()
        e.children().filter { it.plain() == "link" }.forEach { l ->
            val rel = l.attr("rel")
            val type = l.attr("type").lowercase()
            val href = resolve(base, l.attr("href")) ?: return@forEach
            when {
                rel == "http://opds-spec.org/image/thumbnail" || rel == "x-stanza-cover-image-thumbnail" -> small = small ?: href
                rel == "http://opds-spec.org/image" || rel == "x-stanza-cover-image" -> cover = cover ?: href
                // What has to be bought or borrowed cannot be fetched from here.
                rel.startsWith(GET) -> if (listOf("/buy", "/borrow", "/subscribe").none(rel::endsWith)) files += Offering(href, type.substringBefore(';').trim(), l.attr("length").toLongOrNull())
                folder == null && rel !in Elsewhere && "type=entry" !in type && (rel == "subsection" || rel.startsWith("http://opds-spec.org/") || type.startsWith("application/atom+xml")) -> folder = href
            }
        }
        if (files.isEmpty() && folder == null) return null
        val title = e.child("title").orEmpty()
        val about = (e.children().firstOrNull { it.plain() == "summary" } ?: e.children().firstOrNull { it.plain() == "content" })?.let { Jsoup.parse(if (it.attr("type") == "xhtml") it.html() else it.text()).text() }
        return ShelfEntry(
            e.child("id") ?: title, title, e.children().filter { it.plain() == "author" }.mapNotNull { it.child("name") }.joinToString(", "), about?.ifBlank { null }, small ?: cover, folder,
            files.filter { it.kind != null }.sortedBy { listOf("epub", "cbz", "pdf", "txt").indexOf(it.kind) },
        ).takeIf { it.folder != null || it.files.isNotEmpty() }
    }

    /** The address pattern out of an OpenSearch description. */
    fun pattern(xml: String, base: String): String? {
        val all = Jsoup.parse(xml, "", Parser.xmlParser()).children().firstOrNull()?.children()?.filter { it.plain() == "Url" && "{searchTerms" in it.attr("template") }.orEmpty()
        return (all.firstOrNull { "atom+xml" in it.attr("type").lowercase() } ?: all.firstOrNull { it.attr("type").isBlank() })?.attr("template")?.let { resolve(base, it) }
    }

    fun fill(pattern: String, words: String) = Regex("""\{([^}]*)\}""").replace(pattern) { if (it.groupValues[1].removeSuffix("?").substringBefore(':') == "searchTerms") Uri.encode(words) else "" }

    fun resolve(base: String, href: String): String? {
        val root = base.toHttpUrlOrNull() ?: return null
        // Placeholders would be escaped on the way, so they wait outside.
        val held = ArrayList<String>()
        val bare = Regex("""\{[^}]*\}""").replace(href.trim()) { held += it.value; "HELD${held.size - 1}X" }
        if (bare.isEmpty()) return null
        return root.resolve(bare)?.toString()?.let { var s = it; held.forEachIndexed { i, h -> s = s.replace("HELD${i}X", h) }; s }
    }

    private fun Element.plain() = tagName().substringAfter(':')
    private fun Element.child(name: String) = children().firstOrNull { it.plain() == name }?.text()?.trim()?.ifEmpty { null }
}

class Opds(private val app: Context, private val prefs: SharedPreferences, private val http: () -> OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _servers = MutableStateFlow(prefs.getString("opds", null)?.let { runCatching { json.decodeFromString(ListSerializer(BookServer.serializer()), it) }.getOrNull() } ?: Free)
    val servers = _servers.asStateFlow()

    fun save(server: BookServer) = keep(_servers.value.filter { it.id != server.id } + server.copy(id = server.id.ifEmpty { UUID.randomUUID().toString() }))
    fun remove(id: String) = keep(_servers.value.filter { it.id != id })
    private fun keep(list: List<BookServer>) {
        _servers.value = list
        prefs.edit { putString("opds", json.encodeToString(ListSerializer(BookServer.serializer()), list)) }
    }

    private fun request(server: BookServer, url: String) = Request.Builder().url(url).header("Accept", "application/atom+xml, application/xml;q=0.9, */*;q=0.5").apply { server.auth(url)?.let { header("Authorization", it) } }.build()

    private suspend fun fetch(server: BookServer, url: String) = withContext(Dispatchers.IO) { http().newCall(request(server, url)).awaitSuccess().use { it.body.string() } }

    suspend fun feed(server: BookServer, url: String): Feed = FeedReader.parse(fetch(server, url), url)

    suspend fun search(server: BookServer, feed: Feed, words: String): Feed {
        val at = feed.search ?: error("This catalogue has no search")
        val pattern = if ("{searchTerms" in at) at else FeedReader.pattern(fetch(server, at), at) ?: error("This catalogue has no search")
        return feed(server, FeedReader.fill(pattern, words))
    }

    suspend fun picture(server: BookServer, url: String): ByteArray = withContext(Dispatchers.IO) { http().newCall(request(server, url)).awaitSuccess().use { it.body.bytes() } }

    /** Fetches one file and returns where it is. */
    suspend fun download(server: BookServer, entry: ShelfEntry, file: Offering, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val name = (entry.title + if (entry.authors.isEmpty()) "" else " - ${entry.authors}").replace(Regex("""[\\/:*?"<>|!]"""), " ").take(90).trim()
        val target = app.cacheDir.resolve("opds").apply { mkdirs() }.resolve("$name.${file.kind}")
        http().newCall(request(server, file.url)).awaitSuccess().use { r ->
            val total = r.body.contentLength().takeIf { it > 0 } ?: file.length ?: 0
            var done = 0L
            target.outputStream().use { out ->
                val input = r.body.byteStream()
                val buffer = ByteArray(32 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    done += n
                    if (total > 0) progress(done / total.toFloat())
                }
            }
        }
        target
    }

    private companion object {
        /** A library of free books, so the page is not empty. */
        val Free = listOf(BookServer("gutenberg", "Project Gutenberg", "https://www.gutenberg.org/ebooks.opds/"))
    }
}
