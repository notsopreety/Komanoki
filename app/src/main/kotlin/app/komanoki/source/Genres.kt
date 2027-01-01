package app.komanoki.source

import android.content.SharedPreferences
import androidx.core.content.edit
import app.komanoki.data.Manga
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** Sites spell the same genre differently. Every spelling in a row means the first one. */
private val Spellings = listOf(
    listOf("scifi", "sciencefiction", "sf"), listOf("girlslove", "gl", "yuri", "shoujoai"), listOf("boyslove", "bl", "yaoi", "shounenai"),
    listOf("sliceoflife", "dailylife", "everydaylife"), listOf("martialarts", "martialart", "murim", "wuxia"), listOf("shounen", "shonen"), listOf("shoujo", "shojo"),
    listOf("supernatural", "paranormal"), listOf("schoollife", "school", "campus"), listOf("sports", "sport"), listOf("isekai", "otherworld", "transmigration"),
    listOf("comedy", "humor", "humour"), listOf("psychological", "psychology"), listOf("historical", "history"), listOf("mecha", "mechs", "robots"),
    listOf("adventure", "adventures"), listOf("reincarnation", "rebirth"), listOf("villainess", "villainesses"), listOf("monsters", "monster"), listOf("vampires", "vampire"),
    listOf("timetravel", "timeslip"), listOf("videogames", "game", "games", "gaming"), listOf("oneshot", "oneshots"), listOf("cooking", "gourmet", "food"),
).flatMap { same -> same.map { it to same.first() } }.toMap()

/** What two spellings of one genre have in common. */
fun genreId(name: String): String = name.lowercase().filter { it.isLetterOrDigit() }.let { Spellings[it] ?: it }

/** The source's own key for a genre, remembered from the title's page. */
fun Manga.genreNamed(name: String): Genre? = genreKeys?.lines()?.firstNotNullOfOrNull { line ->
    val (key, title) = line.split('\t', limit = 2).takeIf { it.size == 2 } ?: return@firstNotNullOfOrNull null
    Genre(key, title).takeIf { title.trim().equals(name.trim(), ignoreCase = true) }
}

/** Lists [name] with the source's own filter. Null when the source cannot filter by it. */
suspend fun Catalog.genreQuery(name: String, known: Genre? = null): Query? {
    if (known != null) return Query(genres = setOf(known))
    var filters = filters()
    filters.genreQuery(name)?.let { return it }
    // Some extensions only fetch their genres after being asked once.
    if (filters.native?.any { it is Filter.Header && Regex("reset|load|fetch", RegexOption.IGNORE_CASE).containsMatchIn(it.name) } == true) {
        delay(2_500)
        filters = filters()
        return filters.genreQuery(name)
    }
    return null
}

fun Filters.genreQuery(name: String): Query? {
    val id = genreId(name)
    native?.let { return if (choose(it, id)) Query(native = it) else null }
    val genre = genres.firstOrNull { it.title.equals(name, ignoreCase = true) } ?: genres.firstOrNull { genreId(it.title) == id } ?: return null
    return Query(genres = setOf(genre))
}

private val GenreGroup = Regex("genre|tag|categor|theme|demograph|género|gênero|kategori|жанр", RegexOption.IGNORE_CASE)

/** Ticks the one filter that stands for the genre. Groups that are named like genres go first. */
private fun choose(list: FilterList, id: String): Boolean {
    val (likely, other) = list.partition { GenreGroup.containsMatchIn(it.name) }
    return (likely + other).any { filter ->
        when (filter) {
            is Filter.Group<*> -> filter.state.any { tick(it, id) }
            is Filter.Select<*> -> filter.values.indexOfFirst { genreId(it.toString()) == id }.takeIf { it > 0 }?.let { filter.state = it } != null
            else -> tick(filter, id)
        }
    }
}

private fun tick(filter: Any?, id: String): Boolean = when {
    filter is Filter.CheckBox && genreId(filter.name) == id -> { filter.state = true; true }
    filter is Filter.TriState && genreId(filter.name) == id -> { filter.state = Filter.TriState.STATE_INCLUDE; true }
    else -> false
}

private fun Filters.genreNames(): List<String> = native?.filter { GenreGroup.containsMatchIn(it.name) }?.flatMap { f ->
    when (f) {
        is Filter.Group<*> -> f.state.filterIsInstance<Filter<*>>().filter { it is Filter.CheckBox || it is Filter.TriState }.map { it.name }
        is Filter.Select<*> -> f.values.drop(1).map { it.toString() }
        else -> emptyList()
    }
} ?: genres.map { it.title }

data class GenreCount(val name: String, val sources: Int)

/** Every genre the enabled sources can filter by, the widely offered ones first. */
class GenreIndex(private val prefs: SharedPreferences, private val catalogs: Catalogs) {
    val all = MutableStateFlow(read())
    val loading = MutableStateFlow(false)

    private fun read() = prefs.getString("genres", null)?.lines()?.mapNotNull { line ->
        line.split('\t').takeIf { it.size == 2 }?.let { GenreCount(it[0], it[1].toIntOrNull() ?: 1) }
    }.orEmpty().ifEmpty { Common.map { GenreCount(it, 0) } }

    suspend fun load(force: Boolean = false) = withContext(Dispatchers.Default) {
        val sources = catalogs.enabled.value.filterNot { it.novel }.take(30)
        val mark = sources.joinToString(",") { it.id.toString() }
        if (loading.value || (!force && prefs.getString("genres-of", null) == mark)) return@withContext
        loading.value = true
        try {
            val names = HashMap<String, HashMap<String, Int>>()
            val gate = Semaphore(6)
            var answered = 0
            supervisorScope {
                sources.forEach { s ->
                    launch {
                        val found = gate.withPermit {
                            try {
                                withTimeout(15_000) { catalogs.get(s.id).filters().genreNames() }
                            } catch (_: TimeoutCancellationException) {
                                null
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                        } ?: return@launch
                        synchronized(names) {
                            answered++
                            found.map { it.trim() }.filter { it.length in 2..28 }.distinctBy(::genreId).forEach { n -> names.getOrPut(genreId(n)) { HashMap() }.merge(n, 1, Int::plus) }
                        }
                    }
                }
            }
            if (names.isEmpty()) return@withContext
            // Shown in the spelling most sources use.
            val list = names.values.map { same -> GenreCount(same.maxBy { it.value }.key.replaceFirstChar(Char::uppercase), same.values.sum()) }
                .sortedWith(compareByDescending<GenreCount> { it.sources }.thenBy { it.name.lowercase() })
            all.value = list
            prefs.edit {
                putString("genres", list.joinToString("\n") { "${it.name}\t${it.sources}" })
                if (answered * 2 >= sources.size) putString("genres-of", mark)
            }
        } finally {
            loading.value = false
        }
    }

    private companion object {
        val Common = listOf(
            "Action", "Romance", "Fantasy", "Comedy", "Adventure", "Drama", "Isekai", "Slice of Life", "Martial Arts", "Supernatural", "School Life", "Mystery",
            "Horror", "Psychological", "Sci-Fi", "Shounen", "Shoujo", "Seinen", "Josei", "Historical", "Sports", "Tragedy", "Thriller", "Mecha",
        )
    }
}
