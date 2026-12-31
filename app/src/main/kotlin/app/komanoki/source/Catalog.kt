package app.komanoki.source

import app.komanoki.data.Chapter
import app.komanoki.data.Manga
import okhttp3.Response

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
)

data class Query(
    val sort: Sort = Sort.Popular,
    val text: String = "",
    val genres: Set<Genre> = emptySet(),
    val status: Status? = null,
) {
    val filtered get() = genres.isNotEmpty() || status != null
}

/** A page of listing results. Rows carry no database id yet. */
class Found(val items: List<Manga>, val hasNext: Boolean)

/** [chapters] run from newest to oldest. */
class Details(val manga: Manga, val chapters: List<Chapter>)

data class PageRef(val url: String, val imageUrl: String? = null)

/** One site, whichever parser family serves it. */
interface Catalog {
    val info: SourceInfo

    /** [page] counts from 1; [seen] is how many titles were listed before it. */
    suspend fun list(query: Query, page: Int, seen: Int): Found
    suspend fun filters(): Filters = Filters()
    suspend fun details(row: Manga): Details
    suspend fun pages(row: Manga, chapter: Chapter): List<PageRef>
    suspend fun related(row: Manga): List<Manga> = emptyList()
    suspend fun webUrl(row: Manga): String?

    /** Turns a page into the address of its image. */
    suspend fun resolve(page: PageRef): String

    /** Opens an image, skipping the first [from] bytes when the server allows it. */
    suspend fun open(page: PageRef, url: String, from: Long): Response
    suspend fun openCover(url: String): Response

    /** True when images are altered on the way in, so neither ranges nor an image proxy can be used. */
    val rewritesImages: Boolean get() = false
}
