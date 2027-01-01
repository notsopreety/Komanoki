package app.komanoki.data

import android.content.Context
import android.net.Network
import eu.kanade.tachiyomi.network.GET
import app.komanoki.novel.Block
import app.komanoki.novel.blocksOf
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import org.jsoup.nodes.Document
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import uy.kohesive.injekt.api.get

/** [image] is null until the article has been asked for one, and empty when it has none. */
@Serializable
data class NewsItem(val title: String, val url: String, val image: String?, val summary: String, val at: Long, val from: String, val tags: List<String> = emptyList())

class Article(val title: String, val image: String?, val byline: String?, val blocks: List<Block>, val videos: List<String>)

/** Headlines from two public feeds. The feeds carry no pictures, so those come from the articles. */
class News(private val app: Context, private val http: () -> OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }
    private val file get() = app.cacheDir.resolve("news.json")

    fun cached(): List<NewsItem> = runCatching { json.decodeFromString(ListSerializer(NewsItem.serializer()), file.readText()) }.getOrDefault(emptyList())

    suspend fun load(): List<NewsItem> = withContext(Dispatchers.IO) {
        val results = Feeds.map { (name, url) -> async { runCatching { read(name, url) } } }.awaitAll()
        if (results.all { it.isFailure }) throw results.first().exceptionOrNull()!!
        val known = cached().associate { it.url to it.image }
        // A feed that failed keeps what it had.
        val silent = Feeds.zip(results).filter { it.second.isFailure }.map { it.first.first }
        (results.flatMap { it.getOrDefault(emptyList()) } + cached().filter { it.from in silent }).distinctBy { it.url }.map { it.copy(image = it.image ?: known[it.url]) }
            .sortedByDescending { it.at }.also(::keep)
    }

    private fun keep(list: List<NewsItem>) { runCatching { file.writeText(json.encodeToString(ListSerializer(NewsItem.serializer()), list)) } }

    private val gate = Semaphore(4)
    private val lock = Mutex()

    /** The article's own preview picture. Looked up once, then kept. */
    suspend fun picture(item: NewsItem): String? {
        item.image?.let { return it.ifEmpty { null } }
        val found = try {
            gate.withPermit { withContext(Dispatchers.IO) { preview(page(item.url)) } }.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null // Offline: ask again another time.
        }
        withContext(Dispatchers.IO) { lock.withLock { keep(cached().map { if (it.url == item.url) it.copy(image = found) else it }) } }
        return found.ifEmpty { null }
    }

    private suspend fun page(url: String): Document = Jsoup.parse(http().newCall(GET(url)).awaitSuccess().use { it.body.string() }, url)

    internal fun preview(doc: Document) = doc.selectFirst("meta[property=og:image], meta[name=twitter:image]")?.takeIf { it.attr("content").isNotBlank() }?.absUrl("content")?.takeIf { it.startsWith("http") }

    /** The article without the site around it. Null when its text cannot be told apart. */
    suspend fun article(url: String): Article? = withContext(Dispatchers.IO) { read(page(url)) }

    internal fun read(doc: Document): Article? {
        val body = doc.selectFirst(".inner-post-entry, .KonaBody .meat, .entry-content, [itemprop=articleBody], article") ?: return null
        val videos = doc.select("iframe[src*=youtube], iframe[data-src*=youtube], a[href*=youtu]").mapNotNull { e ->
            Video.find(e.attr("src") + " " + e.attr("data-src") + " " + e.attr("href"))?.groupValues?.get(1)
        }.distinct().take(4)
        body.select("iframe, script, style, .box, [class*=share], [class*=related], [class*=newsletter], [class*=author-box], instaread-player, .penci-ilrltpost").remove()
        body.select("img").forEach { img ->
            val src = listOf("data-src", "data-lazy-src", "src").map { img.absUrl(it) }.firstOrNull { it.startsWith("http") }
            if (src == null) img.remove() else img.attr("src", src)
        }
        val blocks = blocksOf(body.html())
        if (blocks.none { it is Block.Words }) return null
        val image = preview(doc)
        // The header already shows it.
        val name = image?.substringAfterLast('/')?.substringBeforeLast('.')?.replace(Regex("-\\d+x\\d+$"), "")
        val rest = blocks.filterNot { it is Block.Picture && name != null && name in it.url }
        val title = doc.selectFirst("h1")?.apply { select(".sub-title").remove() }?.text()?.ifEmpty { null } ?: doc.selectFirst("meta[property=og:title]")?.attr("content").orEmpty()
        return Article(title, image, doc.selectFirst("meta[name=author]")?.attr("content")?.ifEmpty { null } ?: doc.selectFirst("a[rel=author], .author-url")?.text(), rest, videos)
    }

    private suspend fun read(name: String, url: String): List<NewsItem> {
        val xml = http().newCall(GET(url)).awaitSuccess().use { it.body.string() }
        return Jsoup.parse(xml, url, Parser.xmlParser()).select("item").map { item ->
            val body = Jsoup.parse(item.selectFirst("content|encoded")?.text() ?: item.selectFirst("description")?.text().orEmpty())
            NewsItem(
                item.selectFirst("title")?.text().orEmpty(), item.selectFirst("link")?.text().orEmpty().trim(),
                item.selectFirst("media|content, media|thumbnail, enclosure")?.attr("url")?.ifEmpty { null } ?: body.selectFirst("img[src^=http]")?.attr("src"),
                Jsoup.parse(item.selectFirst("description")?.text().orEmpty()).text().take(220),
                runCatching { ZonedDateTime.parse(item.selectFirst("pubDate")!!.text(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrDefault(0), name,
                item.select("category").map { it.text().trim() }.filter { it.isNotEmpty() && it !in setOf("News", "Anime News", "Featured") }.distinct().take(3),
            )
        }.filter { it.url.startsWith("http") }
    }

    private companion object {
        val Video = Regex("""(?:embed/|v=|youtu\.be/|shorts/)([A-Za-z0-9_-]{11})""")
        val Feeds = listOf("Anime Corner" to "https://animecorner.me/feed/", "Anime News Network" to "https://www.animenewsnetwork.com/news/rss.xml?ann-edition=us")
    }
}
