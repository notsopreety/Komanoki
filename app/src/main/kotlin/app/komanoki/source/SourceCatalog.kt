package app.komanoki.source

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.core.text.HtmlCompat
import app.komanoki.data.Chapter
import app.komanoki.data.Manga
import app.komanoki.extension.Extensions
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.builtin.GenreGroup
import eu.kanade.tachiyomi.source.builtin.GenreSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.rating
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import okhttp3.Response
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/** Any source written against the Tachiyomi interface: built in, from an extension, or a novel plugin. */
class SourceCatalog(override val info: SourceInfo, val source: Source) : Catalog {
    private val http = source as? HttpSource
    private val latest = (source as? CatalogueSource)?.supportsLatest ?: source.supportsLatest

    override val configurable: ConfigurableSource? get() = source as? ConfigurableSource

    private var tags: List<GenreSource.Tag>? = null

    /** A fresh set each time: these filters hold their own state. */
    private suspend fun fresh(): FilterList {
        val site = source as? GenreSource ?: return source.getFilterList()
        val list = tags ?: site.genres().also { if (it.isNotEmpty()) tags = it }
        return if (list.isEmpty()) FilterList() else FilterList(GenreGroup(list))
    }

    override suspend fun filters(): Filters = Filters(
        sorts = if (latest) listOf(Sort.Popular, Sort.Updated) else listOf(Sort.Popular),
        native = fresh().takeIf { list -> list.any { it !is Filter.Header && it !is Filter.Separator } },
    )

    override suspend fun list(query: Query, page: Int, seen: Int): Found {
        val catalogue = source as CatalogueSource
        val result = when {
            query.text.isNotEmpty() || query.native != null -> catalogue.getSearchManga(page, query.text, query.native ?: source.getFilterList())
            query.sort == Sort.Updated && latest -> catalogue.getLatestUpdates(page)
            else -> catalogue.getPopularManga(page)
        }
        return Found(result.mangas.mapNotNull { it.toRow() }, result.hasNextPage)
    }

    private fun SManga.toRow(): Manga? {
        // `url` and `title` are lateinit in the source model and some sources leave them unset.
        val address = runCatching { url }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        return Manga(
            source = info.id, url = address, title = runCatching { title }.getOrNull().orEmpty().trim(), cover = thumbnail_url,
            author = author, rating = rating, status = status.toStatus().ordinal, novel = info.novel, adult = info.adult,
        )
    }

    override suspend fun details(row: Manga): Details {
        val model = row.toModel()
        val result = source.getMangaUpdate(model, emptyList(), fetchDetails = true, fetchChapters = true)
        val m = result.manga
        return Details(
            row.copy(
                title = runCatching { m.title }.getOrNull().orEmpty().trim(),
                cover = m.thumbnail_url,
                author = listOfNotNull(m.author, m.artist).filter { it.isNotBlank() }.distinct().joinToString(", ").ifEmpty { null },
                description = m.description?.let(::plain), genre = m.genre, status = m.status.toStatus().ordinal, rating = m.rating,
                altTitles = m.altTitles.joinToString("\n").ifEmpty { null }, publicUrl = webUrl(row),
            ),
            result.chapters.map {
                Chapter(
                    mangaId = row.id, url = it.url, name = it.name.trim(), position = 0,
                    scanlator = it.scanlator?.takeIf(String::isNotBlank), uploadedAt = it.date_upload,
                    number = it.chapter_number.takeIf { n -> n >= 0 } ?: chapterNumber(it.name),
                )
            },
        )
    }

    private fun plain(text: String) = if ('<' in text && '>' in text) HtmlCompat.fromHtml(text, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().trim() else text

    override suspend fun pages(row: Manga, chapter: Chapter): List<PageRef> =
        source.getPageList(chapter.toModel()).map { PageRef(it.url, it.imageUrl?.takeIf(String::isNotEmpty), it.index) }

    override suspend fun text(row: Manga, chapter: Chapter): String {
        val pages = source.getPageList(chapter.toModel())
        return pages.map { page -> page.text?.takeIf { it.isNotBlank() } ?: source.fetchPageText(page) }.joinToString("\n")
    }

    override suspend fun related(row: Manga): List<Manga> = emptyList()

    val host: String? get() = http?.baseUrl?.toHttpUrlOrNull()?.host

    override suspend fun webUrl(row: Manga): String? = runCatching { http?.getMangaUrl(row.toModel()) }.getOrNull() ?: row.url.takeIf { it.startsWith("http") }

    override suspend fun chapterUrl(chapter: Chapter): String? = runCatching { http?.getChapterUrl(chapter.toModel()) }.getOrNull()

    override suspend fun resolve(page: PageRef): String = page.imageUrl ?: http?.getImageUrl(Page(page.index, page.url)) ?: page.url

    override suspend fun open(page: PageRef, url: String, from: Long): Response = http?.getImage(Page(page.index, page.url, url), from) ?: openCover(url)

    override suspend fun openCover(url: String): Response =
        (http?.client ?: Injekt.get<NetworkHelper>().client).newCall(if (http != null) GET(url, http.headers) else GET(url)).awaitSuccess()

    // Extensions may unscramble images in their own client, so what arrives need not match byte ranges.
    override val rewritesImages: Boolean get() = info.origin == Origin.Extension && http?.client?.interceptors.orEmpty().size > (sharedInterceptors ?: 0)

    private fun Manga.toModel() = SManga.create().also {
        it.url = url
        it.title = title
        it.thumbnail_url = cover
        it.author = author
        it.initialized = fetchedAt > 0
    }

    private fun Chapter.toModel() = SChapter.create().also {
        it.url = url
        it.name = name
        it.scanlator = scanlator
        it.chapter_number = number
        it.date_upload = uploadedAt
    }

    private fun Int.toStatus() = when (this) {
        SManga.ONGOING -> Status.Ongoing
        SManga.COMPLETED, SManga.PUBLISHING_FINISHED -> Status.Completed
        SManga.ON_HIATUS -> Status.Hiatus
        SManga.CANCELLED -> Status.Cancelled
        else -> Status.Unknown
    }

    private companion object {
        val sharedInterceptors by lazy { runCatching { Injekt.get<NetworkHelper>().client.interceptors.size }.getOrNull() }
    }
}

private val Numbered = Regex("""(?:ch(?:apter|ap|\.)?|ep(?:isode|\.)?|#)\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
private val AnyNumber = Regex("""\d+(?:\.\d+)?""")

/** Reads "12.5" out of names like "Vol. 3 Chapter 12.5: Rain". Returns -1 when there is no number. */
fun chapterNumber(name: String): Float =
    (Numbered.find(name)?.groupValues?.get(1) ?: AnyNumber.findAll(name).singleOrNull()?.value)?.toFloatOrNull() ?: -1f
