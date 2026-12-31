package app.komanoki.data

import androidx.compose.foundation.layout.size
import app.komanoki.net.PageFiles
import app.komanoki.source.Catalog
import app.komanoki.source.Catalogs
import app.komanoki.source.Found
import app.komanoki.source.PageRef
import app.komanoki.source.Query
import app.komanoki.source.Sort
import app.komanoki.source.Status
import eu.kanade.tachiyomi.source.model.rating
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class Listing(val items: List<Manga>, val hasNext: Boolean)

/** The one place that turns source models into stored rows. */
class Library(private val db: Db, private val catalogs: Catalogs, private val files: PageFiles) {
    private val manga = db.manga()
    private val chapters = db.chapters()

    fun source(id: Long): Catalog = catalogs.get(id)

    suspend fun list(sourceId: Long, query: Query, page: Int, seen: Int): Listing = io {
        val catalog = source(sourceId)
        store(catalog, catalog.list(query, page, seen))
    }

    suspend fun search(sourceId: Long, text: String): Listing = list(sourceId, Query(Sort.Popular, text), 1, 0)

    suspend fun related(row: Manga): List<Manga> = io {
        val catalog = source(row.source)
        store(catalog, Found(catalog.related(row), false)).items
    }

    private suspend fun store(catalog: Catalog, found: Found): Listing {
        val now = System.currentTimeMillis()
        val rows = found.items.filter { it.url.isNotBlank() && it.title.isNotBlank() }.distinctBy { it.url }
            .map { it.copy(source = catalog.info.id, seenAt = now, description = null) }
        return Listing(manga.upsertListing(catalog.info.id, rows), found.hasNext && rows.isNotEmpty())
    }

    /** Fetches details and chapters. Reading progress is preserved. Returns how many chapters are new. */
    suspend fun refresh(id: Long): Int = io {
        val row = manga.get(id) ?: return@io 0
        val result = source(row.source).details(row)
        val list = result.chapters.distinctBy { it.url }
            .mapIndexed { i, c -> c.copy(mangaId = id, position = i, name = c.name.ifEmpty { "Chapter" }) }
        val fresh = chapters.sync(id, list)
        // Re-read: the user may have toggled something while we were on the network.
        val current = manga.get(id) ?: return@io 0
        val d = result.manga
        val branches = list.groupingBy { it.branch }.eachCount()
        manga.update(
            current.copy(
                title = d.title.ifBlank { current.title },
                cover = d.cover?.takeIf { it.isNotBlank() } ?: current.cover,
                author = d.author?.takeIf { it.isNotBlank() } ?: current.author,
                description = d.description?.takeIf { it.isNotBlank() } ?: current.description,
                genre = d.genre?.takeIf { it.isNotBlank() } ?: current.genre,
                status = if (d.state != app.komanoki.source.Status.Unknown) d.status else current.status,
                rating = d.rating ?: current.rating,
                altTitles = d.altTitles ?: current.altTitles,
                publicUrl = d.publicUrl ?: current.publicUrl,
                adult = d.adult || current.adult,
                // Follow the most complete translation until the user picks another.
                branch = current.branch?.takeIf { it in branches }
                    ?: branches.takeIf { it.size > 1 }?.maxBy { it.value }?.key,
                fetchedAt = System.currentTimeMillis(),
            ),
        )
        fresh
    }

    /** Refreshes the whole library, a few titles at a time. Returns how many failed. */
    suspend fun refreshLibrary(onFresh: suspend (Manga, Int) -> Unit = { _, _ -> }, onProgress: (Float) -> Unit): Int = coroutineScope {
        val all = manga.libraryOnce()
        val gate = Semaphore(4)
        val done = AtomicInteger()
        val failed = AtomicInteger()
        all.map { row ->
            launch {
                gate.withPermit {
                    try {
                        val fresh = refresh(row.id)
                        if (fresh > 0) {
                            manga.addNew(row.id, fresh)
                            onFresh(row, fresh)
                        }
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

    /** A saved chapter opens without touching the network. */
    suspend fun pages(row: Manga, chapter: Chapter): List<PageRef> = io {
        if (chapter.downloaded) files.list(chapter).ifEmpty { null }?.let { saved -> return@io saved.map { PageRef("", "") } }
        source(row.source).pages(row, chapter)
    }

    suspend fun next(chapter: Chapter): Chapter? =
        chapters.next(chapter.mangaId, chapter.position, chapter.branch, chapter.number)

    suspend fun previous(chapter: Chapter): Chapter? =
        chapters.previous(chapter.mangaId, chapter.position, chapter.branch, chapter.number)

    /** Where "Continue" should land: the unfinished chapter, the one after it, or the very first. */
    fun resumeTarget(all: List<Chapter>, branch: String?): Chapter? {
        val list = if (branch == null) all else all.filter { it.branch == branch }.ifEmpty { all }
        val last = list.filter { it.lastReadAt > 0 }.maxByOrNull { it.lastReadAt }
            ?: return list.lastOrNull { !it.read } ?: list.lastOrNull()
        if (!last.read) return last
        return list.lastOrNull {
            it.position < last.position && it.branch == last.branch && (last.number < 0 || it.number < 0 || it.number > last.number)
        } ?: last
    }

    suspend fun resumeTarget(mangaId: Long): Chapter? = resumeTarget(chapters.list(mangaId), manga.get(mangaId)?.branch)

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
