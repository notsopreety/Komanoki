package app.komanoki.source

import app.komanoki.data.Chapter
import app.komanoki.data.Manga
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.rating
import eu.kanade.tachiyomi.source.online.HttpSource
import okhttp3.Response

/** The sources in `:source`. */
class BuiltinCatalog(override val info: SourceInfo, private val source: HttpSource) : Catalog {

    override suspend fun list(query: Query, page: Int, seen: Int): Found {
        val result = when {
            query.text.isNotEmpty() -> source.getSearchManga(page, query.text, FilterList())
            query.sort == Sort.Updated -> source.getLatestUpdates(page)
            else -> source.getPopularManga(page)
        }
        return Found(
            result.mangas.filter { it.url.isNotBlank() }.map {
                Manga(
                    source = info.id, url = it.url, title = it.title.trim(), cover = it.thumbnail_url,
                    author = it.author, rating = it.rating, status = it.status.toStatus().ordinal,
                )
            },
            result.hasNextPage,
        )
    }

    override suspend fun details(row: Manga): Details {
        val result = source.getMangaUpdate(row.toModel(), emptyList(), fetchDetails = true, fetchChapters = true)
        val m = result.manga
        return Details(
            row.copy(
                // `title` is lateinit in the source model and some parsers leave it unset.
                title = runCatching { m.title }.getOrNull().orEmpty(),
                cover = m.thumbnail_url, author = listOfNotNull(m.author, m.artist).filter { it.isNotBlank() }
                    .distinct().joinToString(", ").ifEmpty { null },
                description = m.description, genre = m.genre, status = m.status.toStatus().ordinal,
                rating = m.rating, altTitles = m.altTitles.joinToString("\n").ifEmpty { null },
                publicUrl = webUrl(row),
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

    override suspend fun pages(row: Manga, chapter: Chapter): List<PageRef> = source.getPageList(
        SChapter.create().apply {
            url = chapter.url
            name = chapter.name
        },
    ).map { PageRef(it.url, it.imageUrl?.takeIf(String::isNotEmpty)) }

    override suspend fun webUrl(row: Manga): String? = runCatching { source.getMangaUrl(row.toModel()) }.getOrNull()

    override suspend fun resolve(page: PageRef): String = page.imageUrl ?: source.getImageUrl(Page(0, page.url))

    override suspend fun open(page: PageRef, url: String, from: Long): Response =
        source.getImage(Page(0, page.url, url), from)

    override suspend fun openCover(url: String): Response = source.client.newCall(GET(url, source.headers)).awaitSuccess()

    private fun Manga.toModel() = SManga.create().also {
        it.url = url
        it.title = title
        it.thumbnail_url = cover
    }

    private fun Int.toStatus() = when (this) {
        SManga.ONGOING -> Status.Ongoing
        SManga.COMPLETED, SManga.PUBLISHING_FINISHED -> Status.Completed
        SManga.ON_HIATUS -> Status.Hiatus
        SManga.CANCELLED -> Status.Cancelled
        else -> Status.Unknown
    }
}

private val Numbered = Regex("""(?:ch(?:apter|ap|\.)?|ep(?:isode|\.)?|#)\s*(\d+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
private val AnyNumber = Regex("""\d+(?:\.\d+)?""")

/** Reads "12.5" out of names like "Vol. 3 Chapter 12.5: Rain". Returns -1 when there is no number. */
fun chapterNumber(name: String): Float =
    (Numbered.find(name)?.groupValues?.get(1) ?: AnyNumber.findAll(name).singleOrNull()?.value)?.toFloatOrNull() ?: -1f
