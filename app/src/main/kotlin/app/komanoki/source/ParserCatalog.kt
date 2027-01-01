package app.komanoki.source

import app.komanoki.data.Chapter
import app.komanoki.data.Manga
import eu.kanade.tachiyomi.network.awaitSuccess
import okhttp3.Request
import okhttp3.Response
import org.koitharu.kotatsu.parsers.MangaParser
import org.koitharu.kotatsu.parsers.model.ContentRating
import org.koitharu.kotatsu.parsers.model.MangaChapter
import org.koitharu.kotatsu.parsers.model.MangaListFilter
import org.koitharu.kotatsu.parsers.model.MangaPage
import org.koitharu.kotatsu.parsers.model.MangaSource
import org.koitharu.kotatsu.parsers.model.MangaState
import org.koitharu.kotatsu.parsers.model.MangaTag
import org.koitharu.kotatsu.parsers.model.SortOrder
import androidx.core.text.HtmlCompat
import okhttp3.Interceptor
import org.koitharu.kotatsu.parsers.model.Manga as RemoteManga

/** A site served by the kotatsu-parsers library. */
class ParserCatalog(override val info: SourceInfo, private val context: ParserContext, private val parser: MangaParser) : Catalog {
    private var cached: Filters? = null

    override suspend fun filters(): Filters = cached ?: run {
        val options = parser.getFilterOptions()
        Filters(
            sorts = Sort.entries.filter { s -> s.orders().any { it in parser.availableSortOrders } },
            genres = options.availableTags.map { Genre(it.key, it.title) }.distinctBy { it.key }.sortedBy { it.title },
            statuses = Status.entries.filter { it.state() != null && it.state() in options.availableStates },
            manyGenres = parser.filterCapabilities.isMultipleTagsSupported,
        ).also { cached = it }
    }

    override suspend fun list(query: Query, page: Int, seen: Int): Found {
        val orders = parser.availableSortOrders
        val order = query.sort.orders().firstOrNull { it in orders } ?: orders.first()
        val filter = MangaListFilter(
            query = query.text.ifEmpty { null },
            tags = query.genres.mapTo(LinkedHashSet()) { MangaTag(it.title, it.key, parser.source) },
            states = setOfNotNull(query.status?.state()),
        )
        val items = parser.getList(seen, order, filter)
        return Found(items.map(::toRow), items.isNotEmpty())
    }

    override suspend fun details(row: Manga): Details {
        val remote = parser.getDetails(row.toRemote())
        return Details(
            toRow(remote).copy(id = row.id, cover = remote.largeCoverUrl ?: remote.coverUrl),
            // Parsers list the oldest chapter first.
            remote.chapters.orEmpty().asReversed().map {
                Chapter(
                    mangaId = row.id, url = it.url, name = it.displayName(), position = 0, scanlator = it.scanlator,
                    uploadedAt = it.uploadDate, number = it.number.takeIf { n -> n > 0 } ?: -1f, volume = it.volume,
                    branch = it.branch,
                )
            },
        )
    }

    override suspend fun pages(row: Manga, chapter: Chapter): List<PageRef> = parser.getPages(
        MangaChapter(
            id = chapter.url.hashCode().toLong(), title = chapter.name, number = chapter.number.coerceAtLeast(0f),
            volume = chapter.volume, url = chapter.url, scanlator = chapter.scanlator,
            uploadDate = chapter.uploadedAt, branch = chapter.branch, source = parser.source,
        ),
    ).map { PageRef(it.url) }

    override suspend fun related(row: Manga): List<Manga> =
        parser.getRelatedManga(row.toRemote()).map(::toRow).filter { it.url != row.url }

    override suspend fun webUrl(row: Manga): String = row.publicUrl ?: "https://${parser.domain}"

    override suspend fun resolve(page: PageRef): String =
        parser.getPageUrl(MangaPage(page.url.hashCode().toLong(), page.url, null, parser.source))

    override suspend fun open(page: PageRef, url: String, from: Long): Response = get(url, from)

    override suspend fun openCover(url: String): Response = get(url, 0)

    private suspend fun get(url: String, from: Long): Response {
        val request = Request.Builder().url(url).tag(MangaSource::class.java, parser.source)
        if (from > 0) request.header("Range", "bytes=$from-")
        return context.imageClient.newCall(request.build()).awaitSuccess()
    }

    override val rewritesImages: Boolean by lazy {
        // Parsers that unscramble images do it by overriding `intercept`.
        runCatching {
            val method = parser.javaClass.getMethod("intercept", Interceptor.Chain::class.java)
            method.declaringClass.name != BASE_PARSER
        }.getOrDefault(true)
    }

    private fun toRow(m: RemoteManga) = Manga(
        source = info.id, url = m.url, title = m.title.trim(), cover = m.coverUrl ?: m.largeCoverUrl,
        author = m.authors.joinToString(", ").ifEmpty { null },
        description = m.description?.let { HtmlCompat.fromHtml(it, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().trim() },
        genre = m.tags.joinToString(";") { it.title }.ifEmpty { null },
        genreKeys = m.tags.joinToString("\n") { "${it.key}\t${it.title}" }.ifEmpty { null },
        status = when (m.state) {
            MangaState.ONGOING -> Status.Ongoing
            MangaState.FINISHED -> Status.Completed
            MangaState.ABANDONED -> Status.Cancelled
            MangaState.PAUSED -> Status.Hiatus
            MangaState.UPCOMING -> Status.Upcoming
            else -> Status.Unknown
        }.ordinal,
        rating = m.rating.takeIf { m.hasRating }?.times(10.0),
        altTitles = m.altTitles.joinToString("\n").ifEmpty { null },
        publicUrl = m.publicUrl, remoteId = m.id,
        adult = info.adult || m.contentRating == ContentRating.ADULT,
    )

    private fun Manga.toRemote() = RemoteManga(
        id = remoteId, title = title, altTitles = altTitles?.lines()?.toSet().orEmpty(), url = url,
        publicUrl = publicUrl ?: "https://${parser.domain}", rating = -1f, contentRating = null, coverUrl = cover,
        tags = emptySet(), state = null, authors = setOfNotNull(author), source = parser.source,
    )

    private fun MangaChapter.displayName(): String {
        val n = numberString()
        val label = listOfNotNull(volumeString()?.let { "Vol. $it" }, n?.let { "Chapter $it" }).joinToString(" ")
        val own = title?.trim().orEmpty()
        return when {
            own.isEmpty() -> label.ifEmpty { "Chapter" }
            label.isEmpty() || (n != null && n in own) -> own
            else -> "$label: $own"
        }
    }

    private fun Sort.orders() = when (this) {
        Sort.Popular -> listOf(SortOrder.POPULARITY, SortOrder.POPULARITY_YEAR, SortOrder.POPULARITY_MONTH, SortOrder.RATING)
        Sort.Updated -> listOf(SortOrder.UPDATED, SortOrder.NEWEST, SortOrder.ADDED)
        Sort.Newest -> listOf(SortOrder.NEWEST, SortOrder.ADDED)
        Sort.Rating -> listOf(SortOrder.RATING)
        Sort.Alphabetical -> listOf(SortOrder.ALPHABETICAL)
    }

    private fun Status.state() = when (this) {
        Status.Ongoing -> MangaState.ONGOING
        Status.Completed -> MangaState.FINISHED
        Status.Hiatus -> MangaState.PAUSED
        Status.Cancelled -> MangaState.ABANDONED
        Status.Upcoming -> MangaState.UPCOMING
        Status.Unknown -> null
    }

    private companion object {
        val BASE_PARSER: String = org.koitharu.kotatsu.parsers.core.AbstractMangaParser::class.java.name
    }
}
