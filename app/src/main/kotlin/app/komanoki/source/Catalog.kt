package app.komanoki.source

import androidx.compose.material3.Text
import app.komanoki.data.Chapter
import app.komanoki.data.Library
import app.komanoki.data.Manga
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import okhttp3.Response
import uy.kohesive.injekt.api.get

enum class Origin { Builtin, Library, Extension, Plugin, Custom, Local }

data class SourceInfo(
    val id: Long,
    val name: String,
    /** ISO 639 code, or empty for sites in several languages. */
    val lang: String,
    val kind: String,
    val adult: Boolean = false,
    /** Known not to work at the moment. */
    val broken: Boolean = false,
    /** Read successfully from end to end when this version was made. */
    val tested: Boolean = false,
    /** Text to read, not pages to look at. */
    val novel: Boolean = false,
    val origin: Origin = Origin.Library,
    /** An address or a drawable, when the source brings its own icon. */
    val icon: Any? = null,
)

data class Genre(val key: String, val title: String)

enum class Sort(val label: String) {
    Popular("Popular"), Updated("Latest"), Newest("New"), Rating("Top rated"), Alphabetical("A to Z"),
}

enum class Status(val label: String) {
    Unknown("Unknown"), Ongoing("Ongoing"), Completed("Completed"), Hiatus("On hiatus"),
    Cancelled("Cancelled"), Upcoming("Upcoming"),
}

data class Filters(
    val sorts: List<Sort> = listOf(Sort.Popular, Sort.Updated),
    val genres: List<Genre> = emptyList(),
    val statuses: List<Status> = emptyList(),
    val manyGenres: Boolean = false,
    /** Filters in the source's own shape. They hold their state themselves. */
    val native: FilterList? = null,
)

data class Query(
    val sort: Sort = Sort.Popular,
    val text: String = "",
    val genres: Set<Genre> = emptySet(),
    val status: Status? = null,
    val native: FilterList? = null,
    /** Looks for people instead of titles, where the source can tell them apart. */
    val author: String = "",
) {
    val filtered get() = genres.isNotEmpty() || status != null || native != null
}

/** A page of listing results. Rows carry no database id yet. */
class Found(val items: List<Manga>, val hasNext: Boolean)

/** [chapters] run from newest to oldest. */
class Details(val manga: Manga, val chapters: List<Chapter>)

data class PageRef(val url: String, val imageUrl: String? = null, val index: Int = 0)

/** One site, whichever parser family serves it. */
interface Catalog {
    val info: SourceInfo

    /** [page] counts from 1; [seen] is how many titles were listed before it. */
    suspend fun list(query: Query, page: Int, seen: Int): Found
    suspend fun filters(): Filters = Filters()
    suspend fun details(row: Manga): Details
    suspend fun pages(row: Manga, chapter: Chapter): List<PageRef>
    /** The chapter as HTML, for novels. */
    suspend fun text(row: Manga, chapter: Chapter): String = error("This source has no text")
    suspend fun related(row: Manga): List<Manga> = emptyList()
    suspend fun webUrl(row: Manga): String?
    suspend fun chapterUrl(chapter: Chapter): String? = null

    /** Set when the source has settings of its own. */
    val configurable: ConfigurableSource? get() = null
    val adjustable: Boolean get() = configurable != null

    /** Turns a page into the address of its image. */
    suspend fun resolve(page: PageRef): String

    /** Opens an image, skipping the first [from] bytes when the server allows it. */
    suspend fun open(page: PageRef, url: String, from: Long): Response
    suspend fun openCover(url: String): Response

    /** True when images are altered on the way in, so neither ranges nor an image proxy can be used. */
    val rewritesImages: Boolean get() = false
}
