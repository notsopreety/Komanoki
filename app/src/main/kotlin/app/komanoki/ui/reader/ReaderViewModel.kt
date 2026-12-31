package app.komanoki.ui.reader

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import eu.kanade.tachiyomi.source.model.Page
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

sealed interface PageState {
    data object Waiting : PageState
    data class Ready(val width: Int, val height: Int) : PageState
    data class Failed(val reason: String) : PageState
}

class ReaderPage(val index: Int, val image: PageImage, val source: Page) {
    var state by mutableStateOf<PageState>(PageState.Waiting)
}

@Immutable
data class ReaderUi(
    val manga: Manga? = null,
    val chapter: Chapter? = null,
    val pages: List<ReaderPage> = emptyList(),
    val hasPrevious: Boolean = false,
    val next: Chapter? = null,
    val mode: ReaderMode = ReaderMode.LongStrip,
    val loading: Boolean = true,
    val error: String? = null,
)

class ReaderViewModel(
    private val c: Container,
    private val saved: SavedStateHandle,
    initialChapter: Long,
) : ViewModel() {
    val ui = MutableStateFlow(ReaderUi())

    /** Reading position. Held outside [ui] so turning a page does not recompose the whole reader. */
    var page by mutableStateOf(0)
        private set

    private val chapterDao = c.db.chapters()
    private var pageScope = newPageScope()
    private val jobs = HashMap<Int, Job>()
    private val gate = Semaphore(3)
    private val ahead = if (c.lowRam) 3 else 6
    private var saveJob: Job? = null
    private var openJob: Job? = null

    init {
        load(saved["chapter"] ?: initialChapter)
    }

    private fun newPageScope() = CoroutineScope(viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext.job))

    fun load(chapterId: Long, fromStart: Boolean = false) {
        saveNow()
        saved["chapter"] = chapterId
        pageScope.cancel()
        pageScope = newPageScope()
        jobs.clear()
        openJob?.cancel()
        ui.update { it.copy(pages = emptyList(), loading = true, error = null) }
        openJob = viewModelScope.launch {
            try {
                val chapter = chapterDao.get(chapterId) ?: error("This chapter is no longer listed")
                val manga = c.db.manga().get(chapter.mangaId) ?: error("This title is no longer stored")
                ui.update {
                    it.copy(manga = manga, chapter = chapter, mode = resolveMode(manga))
                }
                val list = c.library.pages(manga, chapter)
                if (list.isEmpty()) error("The source returned no pages for this chapter")
                val pages = list.mapIndexed { i, p ->
                    ReaderPage(i, PageImage(manga.source, chapter.id, i, p.url, p.imageUrl), p)
                }
                val start = if (fromStart || chapter.read) 0 else chapter.lastPage.coerceIn(0, pages.lastIndex)
                page = start
                ui.update {
                    it.copy(
                        pages = pages, loading = false,
                        next = chapterDao.next(manga.id, chapter.position),
                        hasPrevious = chapterDao.previous(manga.id, chapter.position) != null,
                    )
                }
                c.db.manga().touch(manga.id, System.currentTimeMillis())
                onPage(start)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ui.update { it.copy(loading = false, error = e.friendly()) }
            }
        }
    }

    /** Called with the page under the reader's eyes; loads it first, then its neighbours. */
    fun onPage(index: Int) {
        val pages = ui.value.pages
        if (pages.isEmpty()) return
        page = index.coerceIn(0, pages.lastIndex)
        val window = listOf(page) + (page + 1..page + ahead) + (page - 1)
        // Drop queued work far from here, for example after a jump with the slider.
        jobs.entries.removeAll { (i, job) ->
            (i !in window && job.isActive).also { if (it) job.cancel() }
        }
        window.filter { it in pages.indices }.forEach { fetch(pages[it]) }
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            kotlinx.coroutines.delay(600)
            save()
        }
    }

    fun retry(page: ReaderPage) {
        page.state = PageState.Waiting
        jobs.remove(page.index)
        fetch(page)
    }

    private fun fetch(page: ReaderPage) {
        if (page.state !is PageState.Waiting || jobs[page.index]?.isActive == true) return
        jobs[page.index] = pageScope.launch {
            gate.withPermit {
                page.state = try {
                    val (w, h) = c.images.measure(page.image, page.source)
                    PageState.Ready(w, h)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    PageState.Failed(e.friendly())
                }
            }
        }
    }

    fun next() = ui.value.next?.let { load(it.id, fromStart = true) }

    fun previous() {
        val chapter = ui.value.chapter ?: return
        viewModelScope.launch {
            chapterDao.previous(chapter.mangaId, chapter.position)?.let { load(it.id, fromStart = true) }
        }
    }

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
        return when {
            manga.source == WEBTOONS -> ReaderMode.LongStrip
            hints.any { it in StripHints } -> ReaderMode.LongStrip
            hints.any { it == "manga" || it == "japanese" } || manga.source == MANGADEX -> ReaderMode.RightToLeft
            else -> ReaderMode.LongStrip
        }
    }

    private suspend fun save() {
        val state = ui.value
        val chapter = state.chapter ?: return
        val count = state.pages.size
        if (count == 0) return
        chapterDao.saveProgress(chapter.id, page, count, page >= count - 1, System.currentTimeMillis())
    }

    private fun saveNow() {
        val state = ui.value
        val chapter = state.chapter ?: return
        val count = state.pages.size
        val at = page
        if (count == 0) return
        saveJob?.cancel()
        // The app scope lets this finish even though the screen is going away.
        c.scope.launch {
            chapterDao.saveProgress(chapter.id, at, count, at >= count - 1, System.currentTimeMillis())
        }
    }

    override fun onCleared() = saveNow()

    private companion object {
        const val MANGADEX = 80010001L
        const val WEBTOONS = 80010015L
        val StripHints = setOf("long strip", "webtoon", "webtoons", "manhwa", "manhua", "web comic", "full color")
    }
}
