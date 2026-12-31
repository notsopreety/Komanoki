package app.komanoki.data

import android.content.Context
import android.net.Network
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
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

@Serializable
data class NewsItem(val title: String, val url: String, val image: String?, val summary: String, val at: Long, val from: String)

/** Headlines from two public feeds. Articles open on their own site. */
class News(private val app: Context, private val http: () -> OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }
    private val file get() = app.cacheDir.resolve("news.json")

    fun cached(): List<NewsItem> = runCatching { json.decodeFromString(ListSerializer(NewsItem.serializer()), file.readText()) }.getOrDefault(emptyList())

    suspend fun load(): List<NewsItem> = withContext(Dispatchers.IO) {
        val results = Feeds.map { (name, url) -> async { runCatching { read(name, url) } } }.awaitAll()
        if (results.all { it.isFailure }) throw results.first().exceptionOrNull()!!
        results.flatMap { it.getOrDefault(emptyList()) }.sortedByDescending { it.at }.also { list ->
            runCatching { file.writeText(json.encodeToString(ListSerializer(NewsItem.serializer()), list)) }
        }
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
            )
        }.filter { it.url.startsWith("http") }
    }

    private companion object {
        val Feeds = listOf("Anime Corner" to "https://animecorner.me/feed/", "Anime News Network" to "https://www.animenewsnetwork.com/news/rss.xml?ann-edition=us")
    }
}
