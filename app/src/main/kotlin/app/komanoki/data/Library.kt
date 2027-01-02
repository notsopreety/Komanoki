package app.komanoki.data

import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import app.komanoki.source.ParserCatalog
import kotlinx.coroutines.TimeoutCancellationException
import app.komanoki.source.Origin
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.key
import app.komanoki.net.PageFiles
import app.komanoki.source.Catalog
import app.komanoki.source.Catalogs
import app.komanoki.source.Found
import app.komanoki.source.PageRef
import app.komanoki.source.Query
import app.komanoki.source.Sort
import app.komanoki.source.Status
import app.komanoki.ui.detail.details
import eu.kanade.tachiyomi.source.model.rating
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import uy.kohesive.injekt.api.get

data class Listing(val items: List<Manga>, val hasNext: Boolean)

/** The one place that turns source models into stored rows. */
class Library(private val db: Db, private val catalogs: Catalogs, private val files: PageFiles, private val arrived: suspend (Long) -> Unit = {}) {
    private val manga = db.manga()
    private val chapters = db.chapters()

    suspend fun source(id: Long): Catalog = catalogs.get(id)

    /** Remembers how well a source answers. Being offline or leaving the page says nothing about it. */
    private suspend fun <T> asked(id: Long, block: suspend (Catalog) -> T): T {
        val catalog = source(id)
        val start = System.nanoTime()
        suspend fun note(ok: Boolean) { if (catalog.info.origin != Origin.Local) runCatching { db.health().report(id, ok, ((System.nanoTime() - start) / 1_000_000).toInt()) } }
        return try {
            block(catalog).also { note(true) }
        } catch (e: TimeoutCancellationException) {
            note(false)
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!e.isOffline()) note(false)
            throw e
        }
    }

    suspend fun list(sourceId: Long, query: Query, page: Int, seen: Int): Listing = io {
        asked(sourceId) { store(it, it.list(query, page, seen)) }
    }

    suspend fun search(sourceId: Long, text: String): Listing = list(sourceId, Query(Sort.Popular, text), 1, 0)

    /** Sources that cannot look for people get the name as plain words. */
    suspend fun searchAuthor(sourceId: Long, name: String): Listing = list(sourceId, if (source(sourceId) is ParserCatalog) Query(Sort.Popular, author = name) else Query(Sort.Popular, name), 1, 0)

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
    /** The title an address of some website leads to, or null when no source knows it. */
    suspend fun fromLink(address: String): Manga? = io {
        val url = address.toHttpUrlOrNull() ?: return@io null
        manga.byPublicUrl(address.trimEnd('/'))?.let { return@io it }
        // Sources in use come first, so the title opens in the one the user knows.
        catalogs.byHost(url.host).forEach { s ->
            val path = url.encodedPath + url.encodedQuery?.let { "?$it" }.orEmpty()
            // Sites add the name behind the number, and some sources write addresses in a shorter way of their own.
            val parts = url.pathSegments.filter { it.isNotEmpty() }
            val ways = listOfNotNull(parts.getOrNull(1)?.let { "/manga/$it" }.takeIf { url.host == "mangadex.org" }, path, if (parts.size > 2) "/${parts[0]}/${parts[1]}" else null)
            ways.forEach { way ->
                val row = runCatching { withTimeout(15_000) { s.details(Manga(source = s.info.id, url = way, title = "")).manga } }.getOrNull()
                if (row != null && row.title.isNotBlank()) return@io manga.upsertListing(s.info.id, listOf(row.copy(id = 0, url = way, publicUrl = address))).first()
            }
        }
        val (source, row) = withTimeoutOrNull(40_000) { catalogs.resolve(url) } ?: return@io null
        manga.upsertListing(source, listOf(row)).first()
    }

    suspend fun refresh(id: Long): Int = io {
        val row = manga.get(id) ?: return@io 0
        val result = asked(row.source) { it.details(row) }
        val list = result.chapters.distinctBy { it.url }
            .mapIndexed { i, c -> c.copy(mangaId = id, position = i, name = c.name.ifEmpty { "Chapter" }) }
        val fresh = chapters.sync(id, list)
        // Re-read: the user may have toggled something while we were on the network.
        val current = manga.get(id) ?: return@io 0
        val d = result.manga
        val branches = list.groupingBy { it.branch }.eachCount()
        val locked = current.locked.orEmpty().split(',')
        fun pick(field: String, new: String?, old: String?) = if (field in locked) old else new?.takeIf { it.isNotBlank() } ?: old
        manga.update(
            current.copy(
                title = pick("title", d.title, current.title).orEmpty(),
                cover = pick("cover", d.cover, current.cover),
                author = pick("author", d.author, current.author),
                description = pick("description", d.description, current.description),
                genre = pick("genre", d.genre, current.genre),
                genreKeys = d.genreKeys ?: current.genreKeys,
                status = if (d.state != Status.Unknown && "status" !in locked) d.status else current.status,
                nextAt = predict(list),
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
        arrived(id)
        fresh
    }

    /** Guesses the next release from the middle gap between recent ones. 0 when there is no rhythm to go by. */
    private fun predict(list: List<Chapter>): Long {
        val dates = list.map { it.uploadedAt }.filter { it > 0 }.map { it / DAY }.distinct().sortedDescending().take(10)
        if (dates.size < 4) return 0
        val gap = dates.zipWithNext { a, b -> a - b }.sorted().let { it[it.size / 2] }.coerceIn(1, 60)
        val today = System.currentTimeMillis() / DAY
        // Quiet for three times its usual gap: probably finished or paused.
        if (today - dates.first() > gap * 3 + 7) return 0
        var next = dates.first() + gap
        while (next < today) next += gap
        return next * DAY
    }

    /** Refreshes the whole library, a few titles at a time. Returns how many failed. */
    suspend fun refreshLibrary(
        only: Set<Long>? = null,
        onFresh: suspend (Manga, Int) -> Unit = { _, _ -> },
        history: Boolean = false,
        onFailed: (Manga, String) -> Unit = { _, _ -> },
        onProgress: (Float) -> Unit,
    ): Int = coroutineScope {
        val skipped = db.categories().all().filter { it.skipUpdates }.mapTo(HashSet()) { it.id }
        val lately = if (history) manga.readLately(System.currentTimeMillis() - 90L * 86_400_000) else emptyList()
        val all = (manga.libraryOnce() + lately).filter { row -> only?.contains(row.id) ?: true }
            .filter { row -> skipped.isEmpty() || db.categories().of(row.id).none { it in skipped } }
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
                    } catch (e: Exception) {
                        onFailed(row, e.friendly())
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
        asked(row.source) { it.pages(row, chapter) }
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

    /** A novel chapter as HTML; a saved one comes from the device. */
    suspend fun text(row: Manga, chapter: Chapter): String = io {
        if (chapter.downloaded) files.list(chapter).firstOrNull()?.let { return@io it.readText() }
        asked(row.source) { it.text(row, chapter).ifBlank { error("The source returned an empty chapter") } }
    }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

    private companion object {
        const val DAY = 86_400_000L
    }
}

fun Throwable.isOffline() = friendly() == "You seem to be offline"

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
