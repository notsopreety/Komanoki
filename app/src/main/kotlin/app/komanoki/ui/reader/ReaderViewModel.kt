package app.komanoki.ui.reader

import app.komanoki.widget.ReadingWidget
import app.komanoki.data.secret
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.layout
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.komanoki.Container
import app.komanoki.data.Chapter
import app.komanoki.data.Manga
import app.komanoki.data.ReaderMode
import app.komanoki.data.enumOr
import app.komanoki.data.friendly
import app.komanoki.image.PageImage
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.runtime.snapshotFlow
import app.komanoki.data.HiddenPage
import app.komanoki.data.PageMark
import app.komanoki.data.Session
import app.komanoki.image.samePicture
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.add
import okio.buffer
import uy.kohesive.injekt.api.get

sealed interface PageState {
    data object Waiting : PageState
    /** [crop] is the part worth showing, when the user wants margins gone. */
    data class Ready(val width: Int, val height: Int, val crop: android.graphics.Rect? = null) : PageState
    data class Failed(val reason: String) : PageState
    /** The user does not want to see this picture. */
    data object Hidden : PageState
}

class ReaderPage(val chapterId: Long, val index: Int, val image: PageImage) {
    var state by mutableStateOf<PageState>(PageState.Waiting)

    /** 0 to 1 while arriving; 0 when the size is unknown. */
    var progress by mutableFloatStateOf(0f)

    /** What has arrived so far, for slow connections. */
    var preview by mutableStateOf<ImageBitmap?>(null)

    /** Height over width. Known from the first few kilobytes, so the layout settles before the image does. */
    var ratio by mutableStateOf<Float?>(null)
    val key get() = "$chapterId:$index"
}

/** One chapter in the flow. [next] is what follows it, or null at the end of the story. */
@Immutable
class Part(val chapter: Chapter, val pages: List<ReaderPage>, val next: Chapter?, val previous: Chapter?)

@Immutable
data class ReaderUi(
    val manga: Manga? = null,
    val parts: List<Part> = emptyList(),
    val mode: ReaderMode = ReaderMode.LongStrip,
    val loading: Boolean = true,
    val error: String? = null,
    /** Why the following chapter could not be attached. */
    val nextError: String? = null,
)

class ReaderViewModel(
    private val c: Container,
    private val saved: SavedStateHandle,
    initialChapter: Long,
    initialPage: Int = -1,
) : ViewModel() {
    val ui = MutableStateFlow(ReaderUi())

    /** Held outside [ui] so turning a page does not recompose the whole reader. */
    var current by mutableStateOf<ReaderPage?>(null)
        private set
    val part: Part? get() = current?.let { page -> ui.value.parts.firstOrNull { it.chapter.id == page.chapterId } }

    private val chapterDao = c.db.chapters()
    private val jobs = HashMap<ReaderPage, Job>()
    private var saveJob: Job? = null
    private var openJob: Job? = null
    private var nextJob: Job? = null

    private val seen = HashSet<String>()
    private var newPages = 0
    private var seconds = 0
    private var lastTurn = System.currentTimeMillis()
    // One sitting, for the statistics.
    private var sitting = System.currentTimeMillis()
    private var sittingPages = 0
    private var sittingSeconds = 0
    private var hidden: List<Long> = emptyList()

    /** Pages of the chapter on screen that carry a bookmark. */
    val marks = snapshotFlow { current?.chapterId }.distinctUntilChanged()
        .flatMapLatest { id -> if (id == null) flowOf(emptyList()) else c.db.marks().pages(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun mark() {
        val page = current ?: return
        val manga = ui.value.manga ?: return
        val on = page.index in marks.value
        c.scope.launch {
            if (on) c.db.marks().remove(page.chapterId, page.index)
            else c.db.marks().add(PageMark(mangaId = manga.id, chapterId = page.chapterId, page = page.index, at = System.currentTimeMillis()))
        }
    }

    /** Hides [page] and everything that looks like it, in this source. False when it is too plain to recognise. */
    suspend fun hide(page: ReaderPage): Boolean {
        val source = ui.value.manga?.source ?: return false
        val print = c.images.fingerprint(page.image) ?: return false
        c.db.marks().hide(HiddenPage(source, print, System.currentTimeMillis()))
        hidden = hidden + print
        page.state = PageState.Hidden
        for (other in flow()) if (other.state is PageState.Ready && c.images.fingerprint(other.image)?.let { samePicture(it, print) } == true) other.state = PageState.Hidden
        return true
    }

    /** Brings [page] back, and with it whatever looks the same. */
    suspend fun unhide(page: ReaderPage) {
        val source = ui.value.manga?.source ?: return
        val print = c.images.fingerprint(page.image) ?: return
        val gone = hidden.filter { samePicture(it, print) }
        c.db.marks().unhide(source, gone)
        hidden = hidden - gone.toSet()
        flow().forEach { if (it.state is PageState.Hidden) it.state = PageState.Waiting }
        pump()
    }

    init {
        saved.get<Long>("chapter").let { old -> if (old == null) open(initialChapter, page = initialPage) else open(old) }
        // Pages that gave up while offline start again by themselves.
        viewModelScope.launch {
            c.net.online.drop(1).filter { it }.collect {
                flow().forEach { if (it.state is PageState.Failed) it.state = PageState.Waiting }
                pump()
            }
        }
    }

    fun reopen() {
        saved.get<Long>("chapter")?.let { open(it) }
    }

    fun open(chapterId: Long, fromStart: Boolean = false, atEnd: Boolean = false, page: Int = -1) {
        save()
        saved["chapter"] = chapterId
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        openJob?.cancel()
        nextJob?.cancel()
        current = null
        ui.update { it.copy(parts = emptyList(), loading = true, error = null, nextError = null) }
        openJob = viewModelScope.launch {
            try {
                val chapter = chapterDao.get(chapterId) ?: error("This chapter is no longer listed")
                val manga = c.db.manga().get(chapter.mangaId) ?: error("This title is no longer stored")
                ui.update { it.copy(manga = manga, mode = resolveMode(manga)) }
                hidden = c.db.marks().hidden(manga.source).first().map { it.print }
                val part = load(manga, chapter)
                val start = if (page >= 0) page.coerceIn(0, part.pages.lastIndex) else if (atEnd) part.pages.lastIndex else if (fromStart || chapter.read) 0 else chapter.lastPage.coerceIn(0, part.pages.lastIndex)
                current = part.pages[start]
                ui.update { it.copy(parts = listOf(part), loading = false) }
                if (!c.settings.state.value.secret(manga)) c.db.manga().touch(manga.id, System.currentTimeMillis())
                c.db.manga().clearNew(manga.id)
                onPage(part.pages[start])
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ui.update { it.copy(loading = false, error = e.friendly()) }
            }
        }
    }

    private suspend fun load(manga: Manga, chapter: Chapter): Part {
        val pages = c.library.pages(manga, chapter)
        if (pages.isEmpty()) error("The source returned no pages for this chapter")
        return Part(
            chapter,
            pages.mapIndexed { i, p ->
                ReaderPage(chapter.id, i, PageImage(manga.source, manga.id, chapter.id, i, p.url, p.imageUrl))
            },
            nextOf(chapter), c.library.previous(chapter),
        )
    }

    private suspend fun nextOf(chapter: Chapter): Chapter? {
        var next = c.library.next(chapter)
        if (c.settings.state.value.skipRead) while (next?.read == true) next = c.library.next(next) ?: break
        return next
    }

    /** Attaches the next chapter before the reader gets there, so the story never stops at a chapter break. */
    fun attachNext() {
        val last = ui.value.parts.lastOrNull() ?: return
        val next = last.next ?: return
        val manga = ui.value.manga ?: return
        if (nextJob?.isActive == true) return
        ui.update { it.copy(nextError = null) }
        nextJob = viewModelScope.launch {
            try {
                val part = load(manga, chapterDao.get(next.id) ?: next)
                ui.update { it.copy(parts = it.parts + part) }
                pump()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ui.update { it.copy(nextError = e.friendly()) }
            }
        }
    }

    private fun flow(): List<ReaderPage> = ui.value.parts.flatMap { it.pages }

    /** Called with the page under the reader's eyes. */
    fun onPage(page: ReaderPage) {
        val before = part
        current = page
        val now = part ?: return
        count(page)
        if (before != null && before !== now) {
            saved["chapter"] = now.chapter.id
            val forward = ui.value.parts.indexOf(before) < ui.value.parts.indexOf(now)
            // Scrolled past the end: the last page may never have been the centre one.
            sat()
            store(before, if (forward) before.pages.lastIndex else 0, finished = forward)
        }
        if (now === ui.value.parts.last() && page.index >= now.pages.size - ATTACH_AT && ui.value.nextError == null) attachNext()
        pump()
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(600)
            save()
        }
    }

    /**
     * Decides what to load. The page being read always goes first, then the ones after it in order,
     * as far ahead as makes sense for the connection. Interrupted pages keep what they have.
     */
    private fun pump() {
        val here = current ?: return
        val pages = flow()
        val at = pages.indexOf(here)
        if (at < 0) return
        val wanted = (listOf(at) + (at + 1..at + ahead()) + (at - 1)).filter { it in pages.indices }.map { pages[it] }
        jobs.entries.removeAll { (page, job) -> (page !in wanted || !job.isActive).also { if (it) job.cancel() } }
        val lanes = lanes()
        for (page in wanted) {
            if (page.state !is PageState.Waiting || page in jobs) continue
            if (jobs.size >= lanes) {
                if (page !== here) break
                // Make room for the page on screen by dropping the one needed last.
                jobs.keys.maxByOrNull { kotlin.math.abs(pages.indexOf(it) - at) }?.let { jobs.remove(it)?.cancel() }
            }
            jobs[page] = viewModelScope.launch { fetch(page) }
        }
    }

    /** A slow line gets a deeper buffer and fewer parallel transfers, so whole pages finish sooner. */
    private fun ahead() = when {
        c.settings.state.value.pagesAhead > 0 -> c.settings.state.value.pagesAhead
        c.net.metered && c.settings.state.value.lightAhead -> 3
        c.net.slow -> 12
        c.net.metered -> if (c.settings.state.value.lightAhead) 3 else 6
        else -> 10
    }

    private fun lanes() = when {
        c.net.speed == 0L -> 3
        c.net.speed < 80_000 -> 1
        c.net.slow -> 2
        c.lowRam -> 3
        else -> 5
    }

    private suspend fun fetch(page: ReaderPage) {
        var lastLook = System.currentTimeMillis()
        val looks = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
        val watcher = viewModelScope.launch {
            for (x in looks) {
                val p = c.images.preview(page.image) ?: continue
                page.ratio = p.height / p.width.toFloat()
                // Only what is near the screen is worth the memory.
                if (near(page)) page.preview = p.bitmap.asImageBitmap()
            }
        }
        page.state = try {
            val (w, h) = c.images.measure(page.image) { received, total ->
                if (total > 0) page.progress = received / total.toFloat()
                val now = System.currentTimeMillis()
                if (now - lastLook > 700 && (page.ratio == null || near(page))) {
                    lastLook = now
                    looks.trySend(Unit)
                }
            }
            if (hidden.isNotEmpty()) c.images.fingerprint(page.image)?.let { mine -> if (hidden.any { samePicture(it, mine) }) throw Unwanted() }
            val crop = if (c.settings.state.value.cropBorders) runCatching { c.images.content(page.image) }.getOrNull() else null
            page.ratio = if (crop != null) crop.height() / crop.width().toFloat() else h / w.toFloat()
            PageState.Ready(w, h, crop)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Unwanted) {
            PageState.Hidden
        } catch (e: Exception) {
            PageState.Failed(e.friendly())
        } finally {
            watcher.cancel()
            page.preview = null
        }
        jobs.remove(page)
        pump()
    }

    private fun near(page: ReaderPage): Boolean {
        val here = current ?: return false
        return page.chapterId == here.chapterId && page.index - here.index in -1..2
    }

    fun retry(page: ReaderPage) {
        page.state = PageState.Waiting
        page.progress = 0f
        pump()
    }

    fun next() = part?.next?.let { open(it.id, fromStart = true) }
    fun previous() = part?.previous?.let { open(it.id, fromStart = true) }
    fun pulledBack() = part?.previous?.let { open(it.id, atEnd = true) }

    fun setMode(mode: ReaderMode) {
        val manga = ui.value.manga ?: return
        val stored = mode.takeIf { it != ReaderMode.Auto }?.name
        val updated = manga.copy(readerMode = stored)
        ui.update { it.copy(manga = updated, mode = resolveMode(updated)) }
        viewModelScope.launch { c.db.manga().setReaderMode(manga.id, stored) }
    }

    private fun resolveMode(manga: Manga): ReaderMode {
        val own = enumOr(manga.readerMode, ReaderMode.Auto)
        val wanted = if (own != ReaderMode.Auto) own else c.settings.state.value.readerMode
        if (wanted != ReaderMode.Auto) return wanted
        val hints = manga.genres.map { it.lowercase() }
        val source = c.catalogs.info(manga.source)
        return when {
            hints.any { it in StripHints } || source?.kind in StripKinds || source?.name == "Webtoons" -> ReaderMode.LongStrip
            hints.any { it == "manga" || it == "japanese" } || source?.name == "MangaDex" -> ReaderMode.RightToLeft
            else -> ReaderMode.LongStrip
        }
    }

    private fun count(page: ReaderPage) {
        val now = System.currentTimeMillis()
        // A page left open while making tea should not count as an hour of reading.
        val spent = ((now - lastTurn) / 1000).coerceIn(0, 60).toInt()
        seconds += spent
        sittingSeconds += spent
        lastTurn = now
        if (seen.add(page.key)) { newPages++; sittingPages++ }
    }

    /** Notes the sitting so far and starts a new one. */
    private fun sat() {
        val manga = ui.value.manga ?: return
        val row = Session(mangaId = manga.id, startedAt = sitting, seconds = sittingSeconds, pages = sittingPages, strip = ui.value.mode == ReaderMode.LongStrip)
        sitting = System.currentTimeMillis(); sittingPages = 0; sittingSeconds = 0
        if (row.seconds >= 5 && c.settings.state.value.keepStats && !c.settings.state.value.secret(manga)) c.scope.launch { c.db.taste().add(row) }
    }

    private fun save() {
        val page = current ?: return
        val part = part ?: return
        store(part, page.index, page.index >= part.pages.lastIndex)
    }

    private fun store(part: Part, index: Int, finished: Boolean) {
        saveJob?.cancel()
        ui.value.manga?.let { c.discord.reading(it, part.chapter) }
        if (ui.value.manga?.let { c.settings.state.value.secret(it) } != false) return
        val pages = newPages.also { newPages = 0 }
        val time = seconds.also { seconds = 0 }
        // The app scope lets this finish even when the screen is going away.
        c.scope.launch {
            val now = System.currentTimeMillis()
            val was = chapterDao.get(part.chapter.id)?.read == true
            chapterDao.saveProgress(part.chapter.id, index, part.pages.size, finished, now)
            if (finished && !was) c.finished(part.chapter)
            if (c.settings.state.value.keepStats && (pages > 0 || time > 0)) c.db.stats().add(java.time.LocalDate.now().toEpochDay(), pages, time)
        }
    }

    override fun onCleared() { save(); sat(); c.discord.stop(); c.scope.launch { ReadingWidget.refresh(c.app) } }

    private class Unwanted : Exception()

    private companion object {
        const val ATTACH_AT = 5
        val StripKinds = setOf("Manhwa", "Manhua")
        val StripHints = setOf("long strip", "webtoon", "webtoons", "manhwa", "manhua", "web comic", "full color")
    }
}
