package app.komanoki.data

import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

@Serializable
data class Suggestion(val title: String, val cover: String?, val score: Int? = null, val alt: List<String> = emptyList())

@Serializable
data class Person(val name: String, val role: String, val image: String? = null)

/** Facts about a title that reading sites rarely have. */
@Serializable
data class Insight(
    val url: String,
    val score: Int? = null,
    val readers: Int? = null,
    val favourites: Int? = null,
    val rank: String? = null,
    val format: String? = null,
    val started: Int? = null,
    val ended: Int? = null,
    val chapters: Int? = null,
    val volumes: Int? = null,
    val origin: String? = null,
    val titles: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val staff: List<Person> = emptyList(),
    val characters: List<Person> = emptyList(),
    val relations: List<Person> = emptyList(),
    val similar: List<Suggestion> = emptyList(),
)

/** Looks titles up on AniList's public API. Only the title is sent. */
class Insights(private val db: Db, private val client: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }

    fun observe(id: Long): Flow<Insight?> = db.manga().observeInsight(id).map { it?.decode() }

    suspend fun load(manga: Manga) {
        val old = db.manga().insight(manga.id)
        val maxAge = if (old?.json.isNullOrEmpty()) TimeUnit.DAYS.toMillis(3) else TimeUnit.DAYS.toMillis(14)
        if (old != null && System.currentTimeMillis() - old.fetchedAt < maxAge) return
        val found = try {
            lookUp(manga)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return // Offline or rate limited: this is an extra, so try again another time.
        }
        val text = found?.let { json.encodeToString(Insight.serializer(), it) }.orEmpty()
        db.manga().putInsight(InsightRow(manga.id, text, System.currentTimeMillis()))
    }

    /** What several of the user's titles point to, minus what they already have. */
    fun forYou(): Flow<List<Suggestion>> = combine(db.manga().insights(), db.manga().library()) { rows, library ->
        val own = library.flatMapTo(HashSet()) { listOf(it.manga.title.plain()) + it.manga.altTitles?.lines().orEmpty().map { t -> t.plain() } }
        val insights = rows.mapNotNull { it.decode() }
        insights.forEach { own += it.titles.map { t -> t.plain() } }
        insights.flatMap { it.similar }
            .groupBy { it.title.plain() }
            .filter { (key, same) -> key !in own && same.first().alt.none { it.plain() in own } }
            .values.sortedByDescending { same -> same.size * 100 + (same.first().score ?: 0) }
            .map { it.first() }.take(20)
    }.flowOn(Dispatchers.Default)

    private fun InsightRow.decode() = json.takeIf { it.isNotEmpty() }?.let {
        runCatching { this@Insights.json.decodeFromString(Insight.serializer(), it) }.getOrNull()
    }

    private suspend fun lookUp(manga: Manga): Insight? = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("query", QUERY)
            put("variables", buildJsonObject { put("search", manga.title) })
        }.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url("https://graphql.anilist.co").header("Accept", "application/json").post(body).build()
        val answer = client.newCall(request).awaitSuccess().use { json.parseToJsonElement(it.body.string()) }
        val candidates = answer.at("data", "Page", "media").list()
        // A wrong match is worse than none, so one of the known names has to agree.
        val names = (listOf(manga.title) + manga.altTitles?.lines().orEmpty()).map { it.plain() }.filter { it.isNotEmpty() }.toSet()
        candidates.firstOrNull { c -> c.names().any { it.plain() in names } }?.toInsight()
    }

    private fun JsonElement.names() = listOfNotNull(
        at("title", "english").text(), at("title", "romaji").text(), at("title", "native").text(),
    ) + at("synonyms").list().mapNotNull { it.text() }

    private fun JsonElement.toInsight() = Insight(
        url = at("siteUrl").text().orEmpty(),
        score = at("averageScore").int(), readers = at("popularity").int(), favourites = at("favourites").int(),
        rank = at("rankings").list().firstOrNull { it.at("allTime").text() == "true" }
            ?.let { "#${it.at("rank").int()} ${it.at("context").text()}" },
        format = at("format").text()?.pretty(), started = at("startDate", "year").int(), ended = at("endDate", "year").int(),
        chapters = at("chapters").int(), volumes = at("volumes").int(),
        origin = when (at("countryOfOrigin").text()) {
            "JP" -> "Japan"; "KR" -> "South Korea"; "CN" -> "China"; "TW" -> "Taiwan"; else -> null
        },
        titles = names().distinct(),
        tags = at("tags").list().filter { it.at("isMediaSpoiler").text() != "true" && (it.at("rank").int() ?: 0) >= 60 }
            .mapNotNull { it.at("name").text() }.take(12),
        staff = at("staff", "edges").list().mapNotNull { it.person("name", "full", role = it.at("role").text()) },
        characters = at("characters", "edges").list().mapNotNull { it.person("name", "full", role = it.at("role").text()?.pretty()) },
        relations = at("relations", "edges").list().mapNotNull { edge ->
            val type = edge.at("node", "type").text()?.pretty() ?: return@mapNotNull null
            val title = edge.at("node", "title", "userPreferred").text() ?: return@mapNotNull null
            Person(title, "${edge.at("relationType").text()?.pretty()} · $type", edge.at("node", "coverImage", "large").text())
        },
        similar = at("recommendations", "nodes").list().mapNotNull { node ->
            val m = node.at("mediaRecommendation")
            val title = m.at("title", "english").text() ?: m.at("title", "romaji").text() ?: return@mapNotNull null
            if (m.at("isAdult").text() == "true") return@mapNotNull null
            Suggestion(title, m.at("coverImage", "large").text(), m.at("averageScore").int(), listOfNotNull(m.at("title", "romaji").text()))
        },
    )

    private fun JsonElement.person(vararg name: String, role: String?): Person? {
        val node = at("node")
        return Person(node.at(*name).text() ?: return null, role.orEmpty(), node.at("image", "medium").text())
    }

    private fun JsonElement?.at(vararg path: String): JsonElement? =
        path.fold(this) { e, key -> (e as? JsonObject)?.get(key) }

    private fun JsonElement?.list(): List<JsonElement> = (this as? JsonArray).orEmpty()
    private fun JsonElement?.text() = (this as? JsonPrimitive)?.contentOrNull
    private fun JsonElement?.int() = (this as? JsonPrimitive)?.intOrNull
    private fun String.pretty() = lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)
    private fun String.plain() = lowercase().filter { it.isLetterOrDigit() }

    private companion object {
        val QUERY = """
            query(${'$'}search: String) { Page(perPage: 6) { media(search: ${'$'}search, type: MANGA) {
              siteUrl averageScore popularity favourites format chapters volumes countryOfOrigin synonyms
              title { romaji english native } startDate { year } endDate { year }
              rankings { rank allTime context } tags { name rank isMediaSpoiler }
              staff(perPage: 6) { edges { role node { name { full } image { medium } } } }
              characters(sort: [ROLE, RELEVANCE], perPage: 12) { edges { role node { name { full } image { medium } } } }
              relations { edges { relationType node { type title { userPreferred } coverImage { large } } } }
              recommendations(sort: RATING_DESC, perPage: 12) { nodes { mediaRecommendation {
                isAdult averageScore title { romaji english } coverImage { large } } } }
            } } }
        """.trimIndent().replace(Regex("\\s+"), " ")
    }
}
