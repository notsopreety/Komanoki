package app.komanoki.ui.novel

import app.komanoki.ui.Private
import app.komanoki.data.PageMark
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.Flow
import app.komanoki.ui.components.SearchField
import app.komanoki.source.LocalCatalog
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.rememberModalBottomSheetState
import app.komanoki.widget.ReadingWidget
import app.komanoki.data.Session
import app.komanoki.data.secret
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.komanoki.App
import app.komanoki.Container
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.AppSettings
import app.komanoki.data.Chapter
import app.komanoki.data.Manga
import app.komanoki.data.NovelFont
import app.komanoki.data.NovelPaper
import app.komanoki.data.Quote
import app.komanoki.data.friendly
import app.komanoki.novel.Block
import app.komanoki.novel.Narration
import app.komanoki.novel.Voice
import app.komanoki.novel.blocksOf
import app.komanoki.novel.swapper
import app.komanoki.ui.browse.Pick
import app.komanoki.ui.components.Artwork
import app.komanoki.ui.components.BackButton
import app.komanoki.ui.components.ChoiceStrip
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.SwitchLine
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.Tool
import app.komanoki.ui.detail.rememberNotifyRequest
import app.komanoki.ui.reader.Immersive
import app.komanoki.ui.theme.CoverTheme
import app.komanoki.ui.theme.LocalSettings
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.add
import uy.kohesive.injekt.api.get

class NovelPart(val chapter: Chapter, val blocks: List<Block>, val next: Chapter?, val previous: Chapter?) {
    /** The same paragraphs in the user's language, once asked for. */
    var other by mutableStateOf<List<String>?>(null)
}

data class NovelUi(val manga: Manga? = null, val parts: List<NovelPart> = emptyList(), val loading: Boolean = true, val error: String? = null, val nextError: String? = null)

class NovelViewModel(private val c: Container, private val saved: SavedStateHandle, first: Long, at: Int = -1) : ViewModel() {
    val ui = MutableStateFlow(NovelUi())
    val message = MutableStateFlow<String?>(null)
    var translated by mutableStateOf(false)
    var translating by mutableStateOf(false)

    /** Chapter and block under the reader's eyes. */
    var here by mutableStateOf<Pair<Long, Int>?>(null)
        private set
    private var nextJob: Job? = null
    private var saveJob: Job? = null
    private var seconds = 0
    private var sittingSeconds = 0
    private var sitting = System.currentTimeMillis()
    private var last = System.currentTimeMillis()

    val marks = snapshotFlow { here?.first }.distinctUntilChanged().flatMapLatest { id -> if (id == null) flowOf(emptyList()) else c.db.marks().pages(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun mark() {
        val (chapter, block) = here ?: return
        val manga = ui.value.manga ?: return
        // Anything on this screenful counts as the same place.
        val old = marks.value.filter { it in block - 2..block + 2 }
        c.scope.launch {
            if (old.isNotEmpty()) old.forEach { c.db.marks().remove(chapter, it) }
            else c.db.marks().add(PageMark(mangaId = manga.id, chapterId = chapter, page = block, at = System.currentTimeMillis()))
        }
        message.value = if (old.isNotEmpty()) "Bookmark removed" else "Bookmark kept"
    }

    init { saved.get<Long>("chapter").let { old -> if (old == null) open(first, block = at.takeIf { it >= 0 }) else open(old) } }

    fun reopen() { saved.get<Long>("chapter")?.let { open(it) } }

    fun open(id: Long, fromStart: Boolean = false, block: Int? = null) {
        save()
        saved["chapter"] = id
        nextJob?.cancel()
        here = null
        ui.update { it.copy(parts = emptyList(), loading = true, error = null, nextError = null) }
        viewModelScope.launch {
            try {
                val chapter = c.db.chapters().get(id) ?: error("This chapter is no longer listed")
                val manga = c.db.manga().get(chapter.mangaId) ?: error("This title is no longer stored")
                ui.update { it.copy(manga = manga) }
                val part = load(manga, chapter)
                here = id to if (block != null) block.coerceIn(0, part.blocks.lastIndex) else if (fromStart || chapter.read) 0 else chapter.lastPage.coerceIn(0, part.blocks.lastIndex)
                ui.update { it.copy(parts = listOf(part), loading = false) }
                if (!c.settings.state.value.secret(manga)) c.db.manga().touch(manga.id, System.currentTimeMillis())
                c.db.manga().clearNew(manga.id)
                if (translated) translate(part)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { ui.update { it.copy(loading = false, error = e.friendly()) } }
        }
    }

    private suspend fun load(manga: Manga, chapter: Chapter): NovelPart {
        val html = c.library.text(manga, chapter)
        val blocks = withContext(Dispatchers.Default) { blocksOf(html, swapper(c.settings.state.value.swaps)) }.ifEmpty { error("The source returned an empty chapter") }
        val s = c.settings.state.value
        var next = c.library.next(chapter)
        if (s.skipRead) while (next?.read == true) next = c.library.next(next) ?: break
        return NovelPart(chapter, blocks, next, c.library.previous(chapter))
    }

    /** The end of the last loaded chapter is on screen, which a short one reaches without any scrolling. */
    fun atEnd() {
        val part = ui.value.parts.lastOrNull() ?: return
        if (part.next == null) store(part, part.blocks.lastIndex, true) else if (ui.value.nextError == null) attachNext()
    }

    fun attachNext() {
        val now = ui.value
        val next = now.parts.lastOrNull()?.next ?: return
        val manga = now.manga ?: return
        if (nextJob?.isActive == true) return
        ui.update { it.copy(nextError = null) }
        nextJob = viewModelScope.launch {
            try {
                val part = load(manga, c.db.chapters().get(next.id) ?: next)
                ui.update { it.copy(parts = it.parts + part) }
                if (translated) translate(part)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { ui.update { it.copy(nextError = e.friendly()) } }
        }
    }

    fun at(chapterId: Long, block: Int) {
        val before = here
        if (before == chapterId to block) return
        val now = System.currentTimeMillis()
        val spent = ((now - last) / 1000).coerceIn(0, 60).toInt()
        seconds += spent
        sittingSeconds += spent
        last = now
        here = chapterId to block
        if (before != null && before.first != chapterId) {
            saved["chapter"] = chapterId
            val parts = ui.value.parts
            val old = parts.indexOfFirst { it.chapter.id == before.first }
            if (old in 0 until parts.indexOfFirst { it.chapter.id == chapterId }) store(parts[old], parts[old].blocks.lastIndex, true)
        }
        val part = ui.value.parts.firstOrNull { it.chapter.id == chapterId }
        if (part === ui.value.parts.lastOrNull() && part != null && block > part.blocks.size * 0.7 && ui.value.nextError == null) attachNext()
        saveJob?.cancel()
        saveJob = viewModelScope.launch { delay(800); save() }
    }

    private fun save() {
        val (id, block) = here ?: return
        ui.value.parts.firstOrNull { it.chapter.id == id }?.let { store(it, block, block >= it.blocks.lastIndex - 1) }
    }

    private fun store(part: NovelPart, block: Int, finished: Boolean) {
        ui.value.manga?.let { c.discord.reading(it, part.chapter) }
        if (ui.value.manga?.let { c.settings.state.value.secret(it) } != false) return
        val time = seconds.also { seconds = 0 }
        c.scope.launch {
            val was = c.db.chapters().get(part.chapter.id)?.read == true
            c.db.chapters().saveProgress(part.chapter.id, block, part.blocks.size, finished, System.currentTimeMillis())
            if (c.settings.state.value.keepStats && (time > 0 || finished && !was)) c.db.stats().add(LocalDate.now().toEpochDay(), if (finished && !was) 1 else 0, time)
            if (finished && !was) c.finished(part.chapter)
        }
    }

    fun toggleTranslation() {
        translated = !translated
        if (translated) ui.value.parts.forEach { if (it.other == null) viewModelScope.launch { translate(it) } }
    }

    private suspend fun translate(part: NovelPart) {
        translating = true
        try {
            part.other = c.translation.translate(part.chapter.id, part.blocks.map { (it as? Block.Words)?.text?.text.orEmpty() })
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            translated = false
            message.value = "Could not translate: ${e.friendly()}"
        } finally { translating = false }
    }

    class Spot(val chapter: Chapter, val block: Int, val text: String)

    /** Looks through the open chapters and every one that is on the device; the rest would have to be fetched first. */
    fun find(words: String): Flow<List<Spot>> = flow {
        val out = ArrayList<Spot>()
        val manga = ui.value.manga ?: return@flow
        val open = ui.value.parts.associateBy { it.chapter.id }
        val local = manga.source == LocalCatalog.NOVELS
        for (chapter in c.db.chapters().list(manga.id).asReversed()) {
            val blocks = open[chapter.id]?.blocks ?: if (local || chapter.downloaded) runCatching { load(manga, chapter).blocks }.getOrNull() else null
            blocks?.forEachIndexed { i, b ->
                val text = (b as? Block.Words)?.text?.text ?: return@forEachIndexed
                val at = text.indexOf(words, ignoreCase = true)
                if (at >= 0) out += Spot(chapter, i, (if (at > 50) "…" else "") + text.substring((at - 50).coerceAtLeast(0), (at + 110).coerceAtMost(text.length)))
            }
            emit(out.toList())
            if (out.size >= 300) break
        }
    }.flowOn(Dispatchers.Default)

    fun narrate() {
        val now = ui.value
        val (id, block) = here ?: return
        val part = now.parts.firstOrNull { it.chapter.id == id } ?: return
        fun words(p: NovelPart) = p.blocks.mapIndexed { i, b -> if (b is Block.Words) p.other?.getOrNull(i)?.takeIf { translated } ?: b.text.text else "" }
        var current = part
        val title = now.manga?.title.orEmpty()
        // Kept outside this page: narration goes on after the reader is closed.
        c.narrator.next = next@{
            val manga = now.manga ?: return@next null
            c.db.chapters().saveProgress(current.chapter.id, current.blocks.lastIndex, current.blocks.size, true, System.currentTimeMillis())
            c.finished(current.chapter)
            val chapter = current.next ?: return@next null
            runCatching { load(manga, chapter) }.getOrNull()?.let { current = it; Triple(it.chapter.id, it.chapter.name, words(it)) }
        }
        c.narrator.start(id, title, part.chapter.name, words(part), block)
    }

    fun quote(text: String) = viewModelScope.launch {
        val now = ui.value
        val part = now.parts.firstOrNull { it.chapter.id == here?.first } ?: return@launch
        c.db.quotes().add(Quote(mangaId = now.manga!!.id, chapterId = part.chapter.id, chapterName = part.chapter.name, text = text, at = System.currentTimeMillis()))
        message.value = "Quote kept"
    }

    override fun onCleared() {
        save()
        c.discord.stop()
        val manga = ui.value.manga ?: return
        val secret = c.settings.state.value.secret(manga)
        c.scope.launch {
            if (sittingSeconds >= 5 && !secret && c.settings.state.value.keepStats) c.db.taste().add(Session(mangaId = manga.id, startedAt = sitting, seconds = sittingSeconds, pages = 0, strip = false))
            ReadingWidget.refresh(c.app)
        }
    }
}

private data class Row1(val part: NovelPart, val index: Int) { val key get() = "${part.chapter.id}:$index" }

@Composable
fun NovelScreen(chapterId: Long, seed: Int?, back: () -> Unit, block: Int = -1) {
    val c = LocalContainer.current
    val vm = viewModel(key = "novel") { NovelViewModel(c, createSavedStateHandle(), chapterId, block) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val voice by c.narrator.state.collectAsStateWithLifecycle()
    val s = LocalSettings.current
    var chrome by rememberSaveable { mutableStateOf(true) }
    var sheet by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<String?>(null) }
    var finding by remember { mutableStateOf(false) }
    val kept by remember(ui.manga?.id) { c.db.quotes().of(ui.manga?.id ?: 0) }.collectAsStateWithLifecycle(emptyList())
    val marked = remember(kept) { kept.mapTo(HashSet()) { it.text } }
    val snackbar = remember { SnackbarHostState() }
    val ask = rememberNotifyRequest()
    val scope = rememberCoroutineScope()
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); vm.message.value = null } }
    Private(ui.manga)
    var rolling by remember { mutableStateOf(false) }
    Immersive(hideBars = !chrome && s.fullscreen, keepOn = s.keepScreenOn || rolling, turn = s.turn)
    CoverTheme(seed) {
        val scheme = MaterialTheme.colorScheme
        val paper = if (s.novelPaper == NovelPaper.Theme) scheme.surfaceContainerLowest else Color(s.novelPaper.back)
        val ink = if (s.novelPaper == NovelPaper.Theme) scheme.onSurface else Color(s.novelPaper.ink)
        Surface(Modifier.fillMaxSize(), color = paper, contentColor = ink) {
            Box {
                when {
                    ui.error != null -> Box(Modifier.fillMaxSize(), Alignment.Center) { Message(R.drawable.ic_cloud_off, "This chapter did not open", ui.error!!, action = "Try again", onAction = vm::reopen) }
                    ui.loading || ui.parts.isEmpty() -> Loading()
                    else -> key(ui.parts.first().chapter.id) {
                        val rows = remember(ui.parts) { ui.parts.flatMap { p -> List(p.blocks.size + 2) { Row1(p, it - 1) } } }
                        val latest by rememberUpdatedState(rows)
                        val list = rememberLazyListState(remember { val h = vm.here; rows.indexOfFirst { it.part.chapter.id == h?.first && it.index == h.second }.coerceAtLeast(0).let { if (h?.second == 0) 0 else it } })
                        LaunchedEffect(list) {
                            snapshotFlow { latest.getOrNull(list.firstVisibleItemIndex + list.layoutInfo.visibleItemsInfo.size / 3) }.distinctUntilChanged().collect { r -> r?.let { vm.at(it.part.chapter.id, it.index.coerceIn(0, it.part.blocks.lastIndex)) } }
                        }
                        LaunchedEffect(list) {
                            snapshotFlow { latest.size to (list.layoutInfo.totalItemsCount == latest.size && list.layoutInfo.visibleItemsInfo.lastOrNull()?.index == latest.lastIndex) }.distinctUntilChanged().collect { if (it.second) vm.atEnd() }
                        }
                        // Follow the voice, unless the finger is on the page.
                        LaunchedEffect(voice.at, voice.chapterId) {
                            if (!voice.playing || list.isScrollInProgress) return@LaunchedEffect
                            val i = latest.indexOfFirst { it.part.chapter.id == voice.chapterId && it.index == voice.at }
                            if (i >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == i && it.offset > 0 && it.offset + it.size < list.layoutInfo.viewportEndOffset * 0.8 }) list.animateScrollToItem(i, -200)
                        }
                        val pace = with(LocalDensity.current) { (4 + 70 * s.scrollSpeed).dp.toPx() }
                        LaunchedEffect(rolling, pace) {
                            if (!rolling) return@LaunchedEffect
                            var last = withFrameNanos { it }
                            var rest = 0f
                            while (true) {
                                val now = withFrameNanos { it }
                                // Slow scrolling moves less than a pixel a frame, so the rest is carried over.
                                rest += pace * (now - last) / 1_000_000_000f
                                last = now
                                if (rest >= 1f) { list.scrollBy(rest.toInt().toFloat()); rest -= rest.toInt() }
                            }
                        }
                        val font = novelFont(s, c)
                        val style = TextStyle(
                            color = ink, fontSize = s.novelSize.sp, lineHeight = (s.novelSize * s.novelSpacing).sp, fontFamily = font, textAlign = if (s.novelJustify) TextAlign.Justify else TextAlign.Start,
                            textIndent = if (s.novelIndent) TextIndent(firstLine = (s.novelSize * 1.5f).sp) else null, lineBreak = LineBreak.Paragraph, hyphens = if (s.novelJustify) Hyphens.Auto else Hyphens.None,
                        )
                        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = WindowInsets.safeDrawing.asPaddingValues(), horizontalAlignment = Alignment.CenterHorizontally) {
                            items(rows, key = { it.key }) { r ->
                                val block = r.part.blocks.getOrNull(r.index)
                                Box(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = s.novelMargin.dp)) {
                                    when {
                                        r.index < 0 -> Text(r.part.chapter.name, Modifier.padding(top = 72.dp, bottom = 24.dp).clickable(remember { MutableInteractionSource() }, null) { chrome = !chrome }, style = MaterialTheme.typography.headlineMediumEmphasized)
                                        block == null -> Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), Alignment.Center) { NovelEnd(r.part, r.part !== ui.parts.last(), ui.nextError, vm::attachNext, back) }
                                        block is Block.Rule -> Text("✻", Modifier.fillMaxWidth().padding(vertical = 16.dp), textAlign = TextAlign.Center)
                                        block is Block.Picture -> Artwork(ui.manga?.source ?: 0, block.url, Modifier.fillMaxWidth().padding(vertical = 12.dp).heightIn(min = 80.dp, max = 640.dp).clip(MaterialTheme.shapes.large), ContentScale.Fit)
                                        block is Block.Words -> {
                                            val spoken = voice.chapterId == r.part.chapter.id && voice.at == r.index
                                            val other = r.part.other?.getOrNull(r.index)?.takeIf { vm.translated }
                                            val shade by animateColorAsState(if (spoken) scheme.tertiaryContainer else if (block.text.text in marked || other != null && other in marked) scheme.tertiary.copy(alpha = 0.22f) else Color.Transparent, label = "voice")
                                            Text(
                                                if (other != null) AnnotatedString(other) else block.text,
                                                Modifier.fillMaxWidth().background(shade, MaterialTheme.shapes.medium).padding(vertical = (s.novelSize * 0.35f).dp).combinedClickable(
                                                    remember { MutableInteractionSource() }, null, onLongClickLabel = "Paragraph options", onLongClick = { picked = other ?: block.text.text },
                                                ) { if (voice.at >= 0 && voice.chapterId == r.part.chapter.id) c.narrator.jump(r.index) else if (rolling) rolling = false else chrome = !chrome },
                                                style = if (block.heading) style.copy(fontSize = (s.novelSize * 1.25f).sp, fontWeight = FontWeight.Bold) else if (block.centre) style.copy(textAlign = TextAlign.Center, textIndent = null) else if (spoken) style.copy(color = scheme.onTertiaryContainer) else style,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        val part = ui.parts.firstOrNull { it.chapter.id == vm.here?.first }
                        if (!chrome && s.pageNumber && part != null) Text("${((vm.here?.second ?: 0) + 1) * 100 / part.blocks.size} %", Modifier.align(Alignment.BottomEnd).padding(12.dp, 6.dp), style = MaterialTheme.typography.labelSmall, color = ink.copy(alpha = 0.6f))
                        NovelChrome(chrome, { rolling = true; chrome = false }, ui, vm, part, voice, back, { sheet = true }, { ask(); vm.narrate() }, { finding = true }) { index -> scope.launch { list.scrollToItem(latest.indexOfFirst { it.part === part && it.index == index }.coerceAtLeast(0)) } }
                    }
                }
                SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 88.dp))
            }
        }
        if (finding) FindSheet(vm, { finding = false }) { vm.open(it.chapter.id, block = it.block); finding = false }
        if (sheet) NovelSheet(ui.manga?.id) { sheet = false }
        picked?.let { text -> ParagraphSheet(text, { picked = null }) { vm.quote(text) } }
    }
}

@Composable
private fun novelFont(s: AppSettings, c: Container): FontFamily {
    val file = c.files.ownFont
    return when (s.novelFont) {
        NovelFont.App -> MaterialTheme.typography.bodyLarge.fontFamily ?: FontFamily.Default
        NovelFont.Serif -> FontFamily.Serif
        NovelFont.Sans -> FontFamily.SansSerif
        NovelFont.Mono -> FontFamily.Monospace
        NovelFont.Own -> remember(file.lastModified()) { if (file.isFile) runCatching { FontFamily(Font(file)) }.getOrNull() else null } ?: FontFamily.Default
    }
}

@Composable
private fun NovelEnd(part: NovelPart, attached: Boolean, error: String?, retry: () -> Unit, back: () -> Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    val next = part.next
    when {
        next == null -> { Text("You are all caught up."); FilledTonalButton(back, ButtonDefaults.shapes(), Modifier.padding(top = 12.dp)) { Text("Back to chapters") } }
        attached -> Symbol(R.drawable.ic_keyboard_arrow_down, "Next chapter below")
        error != null -> { Text(error, textAlign = TextAlign.Center); Button(retry, ButtonDefaults.shapes(), Modifier.padding(top = 12.dp)) { Text("Try again") } }
        else -> LoadingIndicator(Modifier.size(48.dp))
    }
}

@Composable
private fun BoxScope.NovelChrome(visible: Boolean, roll: () -> Unit, ui: NovelUi, vm: NovelViewModel, part: NovelPart?, voice: Narration, back: () -> Unit, options: () -> Unit, speak: () -> Unit, find: () -> Unit, jump: (Int) -> Unit) {
    val c = LocalContainer.current
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(visible, Modifier.align(Alignment.TopCenter), slideInVertically(motion.defaultSpatialSpec()) { -it } + fadeIn(), slideOutVertically(motion.defaultSpatialSpec()) { -it } + fadeOut()) {
        Surface(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp, 8.dp).widthIn(max = 640.dp).fillMaxWidth(), CircleShape, MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 3.dp) {
            Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                BackButton(back)
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text(part?.chapter?.name.orEmpty(), style = MaterialTheme.typography.titleSmallEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(ui.manga?.title.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val marks by vm.marks.collectAsStateWithLifecycle()
                val marked = marks.any { m -> vm.here?.second?.let { m in it - 2..it + 2 } == true }
                Tool(if (marked) R.drawable.ic_bookmark_fill else R.drawable.ic_bookmark_add, if (marked) "Remove bookmark" else "Bookmark this place") { vm.mark() }
                Tool(R.drawable.ic_search, "Search in this book", onClick = find)
                if (vm.translating) LoadingIndicator(Modifier.size(40.dp)) else IconToggleButton(vm.translated, { vm.toggleTranslation() }, shapes = IconButtonDefaults.toggleableShapes()) { Symbol(R.drawable.ic_translate, "Translate") }
                Tool(R.drawable.ic_tune, "Text and paper", onClick = options)
            }
        }
    }
    AnimatedVisibility(visible || voice.at >= 0, Modifier.align(Alignment.BottomCenter), slideInVertically(motion.defaultSpatialSpec()) { it } + fadeIn(), slideOutVertically(motion.defaultSpatialSpec()) { it } + fadeOut()) {
        HorizontalFloatingToolbar(true, Modifier.navigationBarsPadding().padding(12.dp, 16.dp).widthIn(max = 640.dp), colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors()) {
            if (voice.at >= 0) {
                Tool(R.drawable.ic_skip_previous, "Previous paragraph") { c.narrator.move(-1) }
                Tool(if (voice.playing) R.drawable.ic_pause else R.drawable.ic_play_arrow, if (voice.playing) "Pause" else "Play") { c.narrator.toggle() }
                Tool(R.drawable.ic_skip_next, "Next paragraph") { c.narrator.move(1) }
                Tool(R.drawable.ic_stop, "Stop reading aloud") { c.narrator.stop() }
                Tool(R.drawable.ic_tune, "Voice", onClick = options)
            } else {
                Tool(R.drawable.ic_skip_previous, "Previous chapter", part?.previous != null) { part?.previous?.let { vm.open(it.id, true) } }
                val size = part?.blocks?.size ?: 1
                var drag by remember(part) { mutableStateOf<Float?>(null) }
                Slider(drag ?: (vm.here?.second ?: 0).toFloat(), { drag = it }, Modifier.weight(1f).semantics { contentDescription = "Place in chapter" }, valueRange = 0f..(size - 1).coerceAtLeast(1).toFloat(), onValueChangeFinished = { drag?.let { jump(it.roundToInt()) }; drag = null })
                Tool(R.drawable.ic_swipe_down, "Scroll by itself", onClick = roll)
                if (LocalSettings.current.speakButton) Tool(R.drawable.ic_record_voice_over, "Read aloud", onClick = speak)
                Tool(R.drawable.ic_skip_next, "Next chapter", part?.next != null) { part?.next?.let { vm.open(it.id, true) } }
            }
        }
    }
}

@Composable
private fun FindSheet(vm: NovelViewModel, close: () -> Unit, open: (NovelViewModel.Spot) -> Unit) {
    var words by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf(emptyList<NovelViewModel.Spot>()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(300); runCatching { focus.requestFocus() } }
    LaunchedEffect(words) {
        found = emptyList()
        if (words.trim().length < 2) return@LaunchedEffect
        delay(350)
        busy = true
        try { vm.find(words.trim()).collect { found = it } } finally { busy = false }
    }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            item { SearchField(words, { words = it }, "Search in this book", Modifier.focusRequester(focus)) }
            item {
                Text(
                    if (busy) "Looking" else if (words.trim().length < 2) "Looks in the chapters that are on this device." else if (found.size == 1) "1 place" else "${found.size} places",
                    Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            itemsIndexed(found) { i, s -> Line(s.text, i, found.size, body = s.chapter.name) { open(s) } }
        }
    }
}

@Composable
private fun NovelSheet(mangaId: Long?, close: () -> Unit) {
    val c = LocalContainer.current
    val s = LocalSettings.current
    val context = LocalContext.current
    fun set(block: AppSettings.() -> AppSettings) = c.settings.update(block)
    val font = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching { context.contentResolver.openInputStream(uri)!!.use { i -> c.files.ownFont.outputStream().use(i::copyTo) }; set { copy(novelFont = NovelFont.Own) } }
    }
    var voices by remember { mutableStateOf<List<Voice>?>(null) }
    val quotes by remember(mangaId) { c.db.quotes().of(mangaId ?: 0) }.collectAsStateWithLifecycle(emptyList())
    ModalBottomSheet(close) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                NovelPaper.entries.forEach { p ->
                    val on = p == s.novelPaper
                    val back = if (p == NovelPaper.Theme) MaterialTheme.colorScheme.surfaceContainerHighest else Color(p.back)
                    val ink = if (p == NovelPaper.Theme) MaterialTheme.colorScheme.onSurface else Color(p.ink)
                    Box(
                        Modifier.size(64.dp).clip((if (on) MaterialShapes.Cookie9Sided else MaterialShapes.Circle).toShape()).background(back).border(1.dp, MaterialTheme.colorScheme.outlineVariant, (if (on) MaterialShapes.Cookie9Sided else MaterialShapes.Circle).toShape())
                            .selectable(on, role = Role.RadioButton) { set { copy(novelPaper = p) } }.semantics { contentDescription = "${p.label} paper" },
                        Alignment.Center,
                    ) { Text("Aa", color = ink, style = MaterialTheme.typography.titleMediumEmphasized) }
                }
            }
            @Composable fun amount(name: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, label: String, set: (Float) -> Unit) {
                Row(Modifier.padding(start = 8.dp, top = 12.dp, end = 8.dp)) { Text(name, Modifier.weight(1f)); Text(label, color = MaterialTheme.colorScheme.primary) }
                Slider(value, set, Modifier.semantics { contentDescription = name }, valueRange = range, steps = steps)
            }
            amount("Size", s.novelSize.toFloat(), 12f..34f, 21, "${s.novelSize}") { set { copy(novelSize = it.roundToInt()) } }
            amount("Line spacing", s.novelSpacing, 1.1f..2.4f, 12, "%.1f".format(s.novelSpacing)) { set { copy(novelSpacing = it) } }
            amount("Margins", s.novelMargin.toFloat(), 0f..64f, 15, "${s.novelMargin}") { set { copy(novelMargin = it.roundToInt()) } }
            ChoiceStrip(NovelFont.entries, s.novelFont, { if (it == NovelFont.Own) font.launch(arrayOf("font/*", "application/octet-stream", "application/x-font-ttf")) else set { copy(novelFont = it) } }, { it.label }, Modifier.padding(vertical = 8.dp))
            SwitchLine("Justify", s.novelJustify, 0, 2) { set { copy(novelJustify = it) } }
            SwitchLine("Indent paragraphs", s.novelIndent, 1, 2) { set { copy(novelIndent = it) } }
            amount("Self-scrolling speed", s.scrollSpeed, 0f..1f, 19, "${(s.scrollSpeed * 100).roundToInt()} %") { set { copy(scrollSpeed = it) } }
            SectionTitle("Reading aloud")
            SwitchLine("Button for reading aloud", s.speakButton) { set { copy(speakButton = it) } }
            amount("Speed", s.voiceRate, 0.5f..3f, 24, "%.1f×".format(s.voiceRate)) { set { copy(voiceRate = it) } }
            amount("Pitch", s.voicePitch, 0.5f..2f, 14, "%.1f".format(s.voicePitch)) { set { copy(voicePitch = it) } }
            Line("Voice", icon = R.drawable.ic_record_voice_over, body = s.voice.ifEmpty { "Standard" }) { c.narrator.warmUp { voices = c.narrator.voices() } }
            if (quotes.isNotEmpty()) {
                SectionTitle("Quotes you kept")
                quotes.forEachIndexed { i, q -> Line(q.text, i, quotes.size, R.drawable.ic_format_quote, q.chapterName, trail = { Tool(R.drawable.ic_delete, "Delete quote") { c.scope.launch { c.db.quotes().delete(q.id) } } }) {} }
            }
        }
    }
    voices?.let { list -> Pick("Voice", list.map { it.name }, setOf(list.indexOfFirst { it.id == s.voice }), false, { voices = null }) { p -> p.firstOrNull()?.let { set { copy(voice = list[it].id) } } } }
}

@Composable
private fun ParagraphSheet(text: String, close: () -> Unit, keep: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(close) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            SelectionContainer(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()).padding(8.dp, 0.dp, 8.dp, 16.dp)) { Text(text, style = MaterialTheme.typography.bodyLarge) }
            Line("Keep as a quote", 0, 3, R.drawable.ic_format_quote) { keep(); close() }
            Line("Copy", 1, 3, R.drawable.ic_content_copy) { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Komanoki", text)); close() }
            Line("Share", 2, 3, R.drawable.ic_share) { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)); close() }
        }
    }
}
