package app.komanoki.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import java.util.concurrent.ConcurrentHashMap
import java.time.LocalDate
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
data class Suggestion(val title: String, val cover: String?, val score: Int? = null, val alt: List<String> = emptyList(), val genres: List<String> = emptyList())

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
class Insights(private val db: Db, private val settings: Settings, private val client: OkHttpClient) {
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

    /** A row of suggestions and the reason for it. */
    data class Row(val title: String, val items: List<Suggestion>)

    private data class Taste(val own: Set<String>, val read: List<Pair<Manga, Insight>>, val no: Set<String>, val genres: Set<String>) {
        fun fits(s: Suggestion) = (s.alt + s.title).none { it.plain() in own || it.plain() in no } && s.genres.none { it.lowercase() in genres }
    }

    private val taste: Flow<Taste> = combine(
        db.manga().insights(), db.manga().library(), db.taste().dismissed(), settings.state.map { it.excludedGenres to it.adultQuiet }.distinctUntilChanged(),
    ) { rows, library, dismissed, (excluded, quiet) ->
        val own = library.flatMapTo(HashSet()) { listOf(it.manga.title.plain()) + it.manga.altTitles?.lines().orEmpty().map { t -> t.plain() } }
        val read = rows.mapNotNull { row ->
            val insight = row.decode() ?: return@mapNotNull null
            own += insight.titles.map { it.plain() }
            db.manga().get(row.mangaId)?.takeIf { !(quiet && it.adult) }?.let { it to insight }
        }
        Taste(own, read, dismissed.mapTo(HashSet()) { it.name }, excluded.mapTo(HashSet()) { it.lowercase() })
    }

    /** What several of the user's titles point to, minus what they already have. */
    fun forYou(): Flow<List<Suggestion>> = taste.map { t ->
        t.read.flatMap { (m, i) -> i.similar.map { it to weight(m) } }
            .filter { t.fits(it.first) }.groupBy { it.first.title.plain() }
            .values.sortedByDescending { same -> same.sumOf { it.second } * 100 + (same.first().first.score ?: 0) }
            .map { it.first().first }.take(20)
    }.flowOn(Dispatchers.Default)

    /** One row for each of the titles read last, best first. Nothing shows up in two rows. */
    fun because(): Flow<List<Row>> = taste.map { t ->
        val seen = HashSet<String>()
        t.read.sortedByDescending { (m, _) -> weight(m) }.mapNotNull { (m, i) ->
            val items = i.similar.filter { t.fits(it) && it.title.plain() !in seen }
            if (items.size < 3) return@mapNotNull null
            seen += items.map { it.title.plain() }
            Row("Because you read ${m.title}", items)
        }.take(5)
    }.flowOn(Dispatchers.Default)

    /** A title the user scored well counts for more, one they did not like for nothing. */
    private fun weight(m: Manga) = when { m.myScore in 1..4 -> 0; m.myScore >= 8 || m.favourite > 0 -> 3; m.inLibrary -> 2; else -> 1 }

    /** The genres most common among what the user reads, as AniList spells them. */
    fun topGenres(): Flow<List<String>> = taste.map { t ->
        t.read.flatMap { (m, _) -> m.genres.mapNotNull { g -> Genres.firstOrNull { it.plain() == g.plain() }?.let { it to weight(m) } } }
            .groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }.entries.sortedByDescending { it.value }.map { it.key }.filter { it.lowercase() !in t.genres }
    }.flowOn(Dispatchers.Default)

    suspend fun dismiss(m: Manga) = (listOf(m.title) + m.altTitles?.lines().orEmpty()).filter { it.isNotBlank() }.forEach { db.taste().dismiss(Dismissed(it.plain(), m.title, m.genres.joinToString(", "), System.currentTimeMillis())) }

    suspend fun dismiss(s: Suggestion) = (listOf(s.title) + s.alt).forEach { db.taste().dismiss(Dismissed(it.plain(), s.title, s.genres.joinToString(", "), System.currentTimeMillis())) }

    enum class Chart(val label: String) { Now("Trending"), Year("This year"), Popular("All time"), Rated("Top rated"), New("Just started") }
    enum class Kind(val label: String) { All("All"), Manga("Manga"), Manhwa("Manhwa"), Manhua("Manhua"), Novel("Novels") }

    private val charts = ConcurrentHashMap<String, Pair<Long, List<Suggestion>>>()

    /** A public AniList chart. Kept for an hour, since it changes slowly and the service allows few questions. */
    suspend fun chart(chart: Chart, kind: Kind, genre: String?, page: Int): List<Suggestion> = withContext(Dispatchers.IO) {
        val key = "$chart $kind $genre $page"
        val found = charts[key]?.takeIf { System.currentTimeMillis() - it.first < TimeUnit.HOURS.toMillis(1) }?.second ?: run {
            val year = LocalDate.now().year
            val args = buildList {
                add("type: MANGA"); add("isAdult: false")
                add(if (kind == Kind.Novel) "format: NOVEL" else "format_not: NOVEL")
                when (kind) { Kind.Manga -> add("countryOfOrigin: JP"); Kind.Manhwa -> add("countryOfOrigin: KR"); Kind.Manhua -> add("countryOfOrigin: CN"); else -> {} }
                when (chart) {
                    Chart.Now -> add("sort: TRENDING_DESC"); Chart.Popular -> add("sort: POPULARITY_DESC"); Chart.Rated -> add("sort: SCORE_DESC")
                    Chart.Year -> { add("sort: POPULARITY_DESC"); add("startDate_greater: ${year * 10_000}") }
                    Chart.New -> { add("sort: START_DATE_DESC"); add("popularity_greater: 300"); add("status: RELEASING") }
                }
                if (genre != null) add("genre: \"$genre\"")
            }
            val body = buildJsonObject { put("query", "{ Page(page: $page, perPage: 30) { media(${args.joinToString()}) { averageScore genres title { romaji english } coverImage { large } } } }") }
            val request = Request.Builder().url("https://graphql.anilist.co").header("Accept", "application/json").post(body.toString().toRequestBody("application/json".toMediaType())).build()
            val answer = client.newCall(request).awaitSuccess().use { json.parseToJsonElement(it.body.string()) }
            answer.at("data", "Page", "media").list().mapNotNull { it.toSuggestion() }.also { charts[key] = System.currentTimeMillis() to it }
        }
        val no = db.taste().dismissed().first().mapTo(HashSet()) { it.name }
        val excluded = settings.state.value.excludedGenres.map { it.lowercase() }
        found.filter { s -> (s.alt + s.title).none { it.plain() in no } && s.genres.none { it.lowercase() in excluded } }
    }

    private fun JsonElement.toSuggestion(): Suggestion? {
        val title = at("title", "english").text() ?: at("title", "romaji").text() ?: return null
        return Suggestion(title, at("coverImage", "large").text(), at("averageScore").int(), listOfNotNull(at("title", "romaji").text()), at("genres").list().mapNotNull { it.text() })
    }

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
            if (m.at("isAdult").text() == "true") null else m?.toSuggestion()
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

    companion object {
        /** AniList's own list. */
        val Genres = listOf("Action", "Adventure", "Comedy", "Drama", "Ecchi", "Fantasy", "Horror", "Mahou Shoujo", "Mecha", "Music", "Mystery", "Psychological", "Romance", "Sci-Fi", "Slice of Life", "Sports", "Supernatural", "Thriller")

        private fun String.plain() = lowercase().filter { it.isLetterOrDigit() }

        private val QUERY = """
            query(${'$'}search: String) { Page(perPage: 6) { media(search: ${'$'}search, type: MANGA) {
              siteUrl averageScore popularity favourites format chapters volumes countryOfOrigin synonyms
              title { romaji english native } startDate { year } endDate { year }
              rankings { rank allTime context } tags { name rank isMediaSpoiler }
              staff(perPage: 6) { edges { role node { name { full } image { medium } } } }
              characters(sort: [ROLE, RELEVANCE], perPage: 12) { edges { role node { name { full } image { medium } } } }
              relations { edges { relationType node { type title { userPreferred } coverImage { large } } } }
              recommendations(sort: RATING_DESC, perPage: 12) { nodes { mediaRecommendation {
                isAdult averageScore genres title { romaji english } coverImage { large } } } }
            } } }
        """.trimIndent().replace(Regex("\\s+"), " ")
    }
}
