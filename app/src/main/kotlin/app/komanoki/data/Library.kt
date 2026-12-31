package app.komanoki.data

import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.builtin.BuiltinSourceManager
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.rating
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

data class Listing(val items: List<Manga>, val hasNext: Boolean)

enum class Feed(val label: String) { Popular("Popular"), Latest("Latest") }

/** The one place that turns source models into stored rows. */
class Library(private val db: Db, val sources: BuiltinSourceManager) {
    private val manga = db.manga()
    private val chapters = db.chapters()

    suspend fun source(id: Long): HttpSource {
        val loaded = sources.builtinSources.first { it.isNotEmpty() }
        return (loaded.firstOrNull { it.id == id } ?: sources.create(id)) as? HttpSource
            ?: error("This source is no longer available")
    }

    suspend fun feed(sourceId: Long, feed: Feed, page: Int): Listing = io {
        val source = source(sourceId)
        store(source, if (feed == Feed.Popular) source.getPopularManga(page) else source.getLatestUpdates(page))
    }

    suspend fun search(source: CatalogueSource, query: String, page: Int = 1): Listing = io {
        store(source, source.getSearchManga(page, query, FilterList()))
    }

    private suspend fun store(source: CatalogueSource, page: MangasPage): Listing {
        val now = System.currentTimeMillis()
        val rows = page.mangas
            .filter { it.url.isNotBlank() }
            .distinctBy { it.url }
            .map {
                Manga(
                    source = source.id, url = it.url, title = it.title.trim(), cover = it.thumbnail_url,
                    author = it.author, rating = it.rating, status = it.status, seenAt = now,
                )
            }
        return Listing(manga.upsertListing(source.id, rows), page.hasNextPage && rows.isNotEmpty())
    }

    /** Fetches details and chapters. Reading progress is preserved. */
    suspend fun refresh(id: Long) = io {
        val row = manga.get(id) ?: return@io
        val source = source(row.source)
        val request = SManga.create().apply {
            url = row.url
            title = row.title
            thumbnail_url = row.cover
        }
        val result = source.getMangaUpdate(request, emptyList(), fetchDetails = true, fetchChapters = true)
        val details = result.manga
        chapters.sync(
            id,
            result.chapters.distinctBy { it.url }.mapIndexed { i, c ->
                Chapter(
                    mangaId = id, url = c.url, name = c.name.trim().ifEmpty { "Chapter" },
                    scanlator = c.scanlator?.takeIf { it.isNotBlank() }, uploadedAt = c.date_upload, position = i,
                )
            },
        )
        // Re-read: the user may have toggled something while we were on the network.
        val current = manga.get(id) ?: return@io
        manga.update(
            current.copy(
                // `title` is lateinit in the source model and some parsers leave it unset.
                title = runCatching { details.title }.getOrNull()?.takeIf { it.isNotBlank() } ?: current.title,
                cover = details.thumbnail_url?.takeIf { it.isNotBlank() } ?: current.cover,
                author = details.author?.takeIf { it.isNotBlank() } ?: current.author,
                description = details.description?.takeIf { it.isNotBlank() } ?: current.description,
                genre = details.genre?.takeIf { it.isNotBlank() } ?: current.genre,
                status = details.status.takeIf { it != SManga.UNKNOWN } ?: current.status,
                rating = details.rating ?: current.rating,
                fetchedAt = System.currentTimeMillis(),
            ),
        )
    }

    /** Refreshes the whole library, a few titles at a time. Returns how many failed. */
    suspend fun refreshLibrary(onProgress: (Float) -> Unit): Int = coroutineScope {
        val all = manga.libraryOnce()
        val gate = Semaphore(4)
        val done = AtomicInteger()
        val failed = AtomicInteger()
        all.map { row ->
            launch {
                gate.withPermit {
                    try {
                        refresh(row.id)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failed.incrementAndGet()
                    }
                    onProgress(done.incrementAndGet() / all.size.toFloat())
                }
            }
        }.forEach { it.join() }
        failed.get()
    }

    suspend fun pages(row: Manga, chapter: Chapter): List<Page> = io {
        source(row.source).getPageList(
            SChapter.create().apply {
                url = chapter.url
                name = chapter.name
            },
        )
    }

    /** Where "Continue" should land: the unfinished chapter, the one after it, or the very first. */
    fun resumeTarget(list: List<Chapter>): Chapter? {
        val last = list.filter { it.lastReadAt > 0 }.maxByOrNull { it.lastReadAt }
            ?: return list.lastOrNull { !it.read } ?: list.lastOrNull()
        if (!last.read) return last
        return list.lastOrNull { it.position < last.position } ?: last
    }

    suspend fun resumeTarget(mangaId: Long): Chapter? = resumeTarget(chapters.list(mangaId))

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }
}

/** Short, human explanation for a failed request. */
fun Throwable.friendly(): String {
    val text = generateSequence(this) { it.cause }.mapNotNull { it.message }.joinToString(" ")
    return when {
        "Unable to resolve host" in text || "No address" in text -> "You seem to be offline"
        "timeout" in text.lowercase() || "timed out" in text.lowercase() -> "The source took too long to answer"
        "HTTP error 404" in text -> "The source no longer has this page"
        "HTTP error 429" in text -> "Too many requests. Wait a moment and try again"
        "HTTP error 5" in text -> "The source is having problems right now"
        "browser check" in text -> "This source wants a browser check that could not be completed"
        "CLEARTEXT" in text -> "This source sent us to an insecure address, so it was blocked"
        else -> message?.take(140) ?: "Something went wrong"
    }
}
