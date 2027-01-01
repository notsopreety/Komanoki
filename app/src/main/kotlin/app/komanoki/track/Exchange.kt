package app.komanoki.track

import app.komanoki.Container
import app.komanoki.data.Manga
import app.komanoki.data.Mover
import app.komanoki.data.friendly
import eu.kanade.tachiyomi.network.HttpException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Moves whole lists between the library and a service. Goes on when its page is left. */
class Exchange(private val c: Container) {
    /** [missed] are names that need the user's eye. */
    class State(val service: Int, val done: Int, val total: Int, val hits: Int, val missed: List<String>, val running: Boolean, val error: String? = null)

    val state = MutableStateFlow<State?>(null)
    private var job: Job? = null

    fun stop() { job?.cancel(); state.value = state.value?.let { State(it.service, it.done, it.total, it.hits, it.missed, false) } }

    private fun run(tracker: Tracker, work: suspend (report: (Int, Int, Int, List<String>) -> Unit) -> Unit) {
        job?.cancel()
        state.value = State(tracker.id, 0, 0, 0, emptyList(), true)
        job = c.scope.launch {
            try {
                work { done, total, hits, missed -> state.value = State(tracker.id, done, total, hits, missed.toList(), true) }
                state.value = state.value?.let { State(it.service, it.done, it.total, it.hits, it.missed, false) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                state.value = state.value?.let { State(it.service, it.done, it.total, it.hits, it.missed, false, e.friendly()) }
            }
        }
    }

    /** Services ask for patience with 429; then the same title is tried again. */
    private suspend fun <T> patient(block: suspend () -> T): T {
        repeat(3) { i -> try { return block() } catch (e: HttpException) { if (e.code != 429) throw e; delay(20_000L * (i + 1)) } }
        return block()
    }

    /** Finds every title of the user's list in the enabled sources and saves it here, with its progress. */
    fun bring(tracker: Tracker) = run(tracker) { report ->
        val linked = c.db.tracks().everything().filter { it.service == tracker.id }.mapTo(HashSet()) { it.remoteId }
        val list = patient { tracker.mine() }.filter { it.first.id !in linked }
        val missed = ArrayList<String>()
        var hits = 0
        report(0, list.size, 0, missed)
        list.forEachIndexed { i, (hit, track) ->
            val row = find(hit.title)
            if (row == null) missed += hit.title
            else {
                hits++
                if (!row.inLibrary) c.db.manga().setInLibrary(row.id, true, System.currentTimeMillis())
                c.db.tracks().put(track.copy(mangaId = row.id))
                runCatching { c.library.refresh(row.id) }
                val read = c.db.chapters().list(row.id).filter { it.number in 0f..track.progress && !it.read }.map { it.id }
                read.chunked(500).forEach { c.db.chapters().setReadAll(it, true) }
            }
            report(i + 1, list.size, hits, missed)
        }
    }

    private suspend fun find(title: String): Manga? {
        c.db.manga().libraryOnce().firstOrNull { m -> (listOf(m.title) + m.altTitles?.lines().orEmpty()).any { Mover.similarity(title, it) > 0.92 } }?.let { return it }
        return c.catalogs.enabled.value.filter { !it.novel }.firstNotNullOfOrNull { s ->
            runCatching { withTimeout(20_000) { c.library.search(s.id, title).items.maxByOrNull { Mover.similarity(title, it.title) }?.takeIf { Mover.similarity(title, it.title) > 0.85 } } }.getOrNull()
        }
    }

    /** Puts every library title that is not on the service yet onto its list, when the name leaves no doubt. */
    fun send(tracker: Tracker) = run(tracker) { report ->
        val linked = c.db.tracks().everything().filter { it.service == tracker.id }.mapTo(HashSet()) { it.mangaId }
        val s = c.settings.state.value
        val list = c.db.manga().libraryOnce().filter { it.id !in linked && !(it.adult && s.adultIncognito) }.sortedByDescending { it.lastReadAt }
        val missed = ArrayList<String>()
        var hits = 0
        report(0, list.size, 0, missed)
        list.forEachIndexed { i, m ->
            val names = (listOf(m.title) + m.altTitles?.lines().orEmpty()).filter { it.isNotBlank() }
            val hit = patient { tracker.search(m.title, m.novel) }.map { h -> h to names.maxOf { Mover.similarity(it, h.title) } }.maxByOrNull { it.second }?.takeIf { it.second > 0.9 }?.first
            if (hit == null) missed += m.title else { patient { c.trackers.link(m, tracker, hit) }; hits++ }
            report(i + 1, list.size, hits, missed)
            delay(900)
        }
    }
}
