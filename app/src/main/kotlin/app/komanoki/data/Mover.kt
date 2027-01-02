package app.komanoki.data

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import app.komanoki.Container
import app.komanoki.source.SourceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import uy.kohesive.injekt.api.get

enum class MoveOrder(val label: String) { Mine("My source order"), Newest("Newest chapter"), Most("Most chapters"), Closest("Closest count") }

/** What moves along when a title changes its source. */
@Serializable
data class MoveOptions(
    val chapters: Boolean = true, val shelves: Boolean = true, val tracking: Boolean = true, val notes: Boolean = true,
    val downloads: Boolean = false, val keepOld: Boolean = false, val order: MoveOrder = MoveOrder.Mine,
    /** Only sources in the language of the one it comes from. */
    val sameLanguage: Boolean = false,
    /** Only sources of the same kind, such as manhwa. */
    val sameKind: Boolean = false,
)

data class Candidate(val manga: Manga, val sourceName: String, val chapters: Int, val newest: Float)

/** Finds a title in other sources and carries the user's progress over. */
class Mover(private val c: Container) {
    /** Searches [sources] and returns the best match of each that has one, best first. */
    suspend fun find(row: Manga, sources: List<SourceInfo>, o: MoveOptions): List<Candidate> = coroutineScope {
        val from = c.catalogs.info(row.source)
        val count = c.db.chapters().list(row.id).size
        val names = (listOf(row.title) + row.altTitles?.lines().orEmpty()).filter { it.isNotBlank() }
        val gate = Semaphore(4)
        val found = sources.filter { it.id != row.source && it.novel == row.novel && (!o.sameLanguage || from == null || it.lang.equals(from.lang, true)) && (!o.sameKind || from?.kind == null || it.kind == from.kind) }.map { source ->
            async {
                gate.withPermit {
                    runCatching {
                        withTimeout(30_000) {
                            val hit = c.library.search(source.id, row.title).items.map { it to names.maxOf { n -> similarity(n, it.title) } }.maxByOrNull { it.second }
                                ?.takeIf { it.second >= 0.75 }?.first ?: return@withTimeout null
                            c.library.refresh(hit.id)
                            val fresh = c.db.manga().get(hit.id) ?: return@withTimeout null
                            val list = c.db.chapters().list(hit.id)
                            if (list.isEmpty()) null else Candidate(fresh, source.name, list.size, list.maxOf { it.number })
                        }
                    }.getOrNull()
                }
            }
        }.awaitAll().filterNotNull()
        val rank = sources.map { it.id }
        when (o.order) {
            MoveOrder.Mine -> found.sortedBy { rank.indexOf(it.manga.source) }
            MoveOrder.Newest -> found.sortedByDescending { it.newest }
            MoveOrder.Most -> found.sortedByDescending { it.chapters }
            MoveOrder.Closest -> found.sortedBy { kotlin.math.abs(it.chapters - count) }
        }
    }

    suspend fun move(from: Manga, to: Manga, o: MoveOptions) = withContext(Dispatchers.IO) {
        val db = c.db
        val old = db.chapters().list(from.id)
        val new = db.chapters().list(to.id)
        if (o.chapters) {
            val byNumber = old.filter { it.number >= 0 }.groupBy { it.number }
            val furthest = old.filter { it.read && it.number >= 0 }.maxOfOrNull { it.number } ?: -1f
            db.chapters().update(new.mapNotNull { n ->
                val same = byNumber[n.number].orEmpty()
                val match = same.firstOrNull { it.lastReadAt > 0 } ?: same.firstOrNull()
                val read = match?.read ?: (n.number in 0f..furthest)
                if (!read && match == null) null
                else n.copy(read = n.read || read, lastPage = match?.lastPage ?: 0, pageCount = match?.pageCount ?: 0, lastReadAt = maxOf(n.lastReadAt, match?.lastReadAt ?: 0), bookmarked = n.bookmarked || same.any { it.bookmarked })
            })
        }
        if (o.shelves) db.categories().of(from.id).takeIf { it.isNotEmpty() }?.let { db.categories().set(to.id, (it + db.categories().of(to.id)).toSet()) }
        if (o.tracking) db.tracks().of(from.id).forEach { db.tracks().put(it.copy(id = 0, mangaId = to.id)); if (!o.keepOld) db.tracks().delete(from.id, it.service) }
        val current = db.manga().get(to.id) ?: return@withContext
        db.manga().update(
            current.copy(
                myScore = if (current.myScore > 0) current.myScore else from.myScore,
                inLibrary = true, addedAt = from.addedAt.takeIf { it > 0 } ?: System.currentTimeMillis(), lastReadAt = maxOf(from.lastReadAt, current.lastReadAt),
                readerMode = from.readerMode ?: current.readerMode, notes = if (o.notes) from.notes ?: current.notes else current.notes, favourite = if (o.keepOld) current.favourite else from.favourite,
            ),
        )
        if (o.downloads) {
            val numbers = old.filter { it.downloaded }.mapTo(HashSet()) { it.number }
            c.downloads.add(db.chapters().list(to.id).filter { it.number >= 0 && it.number in numbers })
        }
        if (!o.keepOld) {
            c.downloads.deleteTitle(from.id)
            db.manga().setFavourite(from.id, 0)
            db.manga().setInLibrary(from.id, false, 0)
            db.manga().forget(from.id)
        }
    }

    /** Groups of saved titles that are probably the same story. */
    suspend fun duplicates(): List<List<Manga>> = withContext(Dispatchers.Default) {
        val all = c.db.manga().libraryOnce()
        val parent = IntArray(all.size) { it }
        fun root(i: Int): Int { var x = i; while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }; return x }
        val seen = HashMap<String, Int>()
        all.forEachIndexed { i, m ->
            (listOf(m.title) + m.altTitles?.lines().orEmpty()).map { "${m.novel}${plain(it)}" }.filter { it.length > 7 }.forEach { key -> seen.put(key, i)?.let { parent[root(i)] = root(it) } }
        }
        all.indices.groupBy(::root).values.filter { it.size > 1 }.map { g -> g.map { all[it] } }
    }

    companion object {
        private fun plain(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

        /** 1 for equal names, by how many letter pairs they share. */
        fun similarity(a: String, b: String): Double {
            val x = plain(a)
            val y = plain(b)
            if (x == y) return 1.0
            if (x.length < 2 || y.length < 2) return 0.0
            val pairs = x.windowed(2).groupingBy { it }.eachCount().toMutableMap()
            var shared = 0
            y.windowed(2).forEach { p -> pairs[p]?.takeIf { it > 0 }?.let { pairs[p] = it - 1; shared++ } }
            return 2.0 * shared / (x.length + y.length - 2)
        }
    }
}
