package app.komanoki.ui.detail

import app.komanoki.ui.reader.savePictures
import app.komanoki.data.FetchEarly
import app.komanoki.data.enumOr
import app.komanoki.data.Secret
import app.komanoki.ui.Private
import app.komanoki.ui.stats.TitleStatsSheet
import app.komanoki.widget.pinTitle
import app.komanoki.ui.components.Line
import app.komanoki.image.PageImage
import app.komanoki.data.MarkItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import app.komanoki.ui.components.FitLabel
import app.komanoki.ui.components.Page
import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.komanoki.App
import app.komanoki.Container
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Chapter
import app.komanoki.data.Download
import app.komanoki.data.DownloadState
import app.komanoki.data.Manga
import app.komanoki.data.SwipeAction
import app.komanoki.data.Track
import app.komanoki.data.friendly
import app.komanoki.image.Cover
import app.komanoki.novel.EpubSheet
import app.komanoki.source.Details
import app.komanoki.source.Epub
import app.komanoki.source.Status
import app.komanoki.ui.CategoriesKey
import app.komanoki.ui.Go
import app.komanoki.ui.MigrateKey
import app.komanoki.ui.GenreKey
import app.komanoki.ui.SearchKey
import app.komanoki.ui.WebKey
import app.komanoki.ui.browse.Pick
import app.komanoki.ui.components.BackButton
import app.komanoki.ui.components.Backdrop
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.ChoiceStrip
import app.komanoki.ui.components.CoverImage
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Markdown
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Pill
import app.komanoki.ui.components.SearchField
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.Tool
import app.komanoki.ui.components.rowColors
import app.komanoki.ui.components.sharedCover
import app.komanoki.ui.library.ShelfDialog
import app.komanoki.ui.more
import app.komanoki.ui.theme.CoverTheme
import app.komanoki.ui.theme.LocalSettings
import app.komanoki.ui.track.TrackSheet
import app.komanoki.work.Batch
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.materialkolor.ktx.themeColor
import eu.kanade.tachiyomi.source.model.rating
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.add
import uy.kohesive.injekt.api.get

data class DetailUi(
    val manga: Manga,
    val chapters: List<Chapter>,
    val resume: Chapter?,
    val sourceName: String,
    val novel: Boolean,
    val queue: Map<Long, Download>,
)

class DetailViewModel(private val app: App, private val id: Long) : ViewModel() {
    private val c: Container = app.container
    val refreshing = MutableStateFlow(false)
    val error = MutableStateFlow<String?>(null)
    private val sourceName = MutableStateFlow("")

    val ui = combine(
        c.db.manga().observe(id).filterNotNull(), c.db.chapters().observe(id), sourceName, c.db.downloads().of(id),
    ) { m, list, name, queue ->
        DetailUi(m, list, c.library.resumeTarget(list, m.branch), name, m.novel, queue.associateBy { it.chapterId })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val insight = c.insights.observe(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Titles the source itself relates to this one. Null until asked for. */
    val related = MutableStateFlow<List<Manga>?>(null)

    init {
        viewModelScope.launch {
            val row = c.db.manga().get(id) ?: return@launch
            sourceName.value = withContext(Dispatchers.Default) { c.catalogs.info(row.source)?.name.orEmpty() }
            c.db.manga().clearNew(id)
            if (System.currentTimeMillis() - row.fetchedAt > TimeUnit.HOURS.toMillis(6)) refresh() else loadInsight()
        }
        viewModelScope.launch {
            c.db.manga().observe(id).filterNotNull().distinctUntilChangedBy { it.cover }.collect(::extractSeed)
        }
    }

    /** The first pages of the chapter that comes next, so it opens at once. */
    suspend fun fetchEarly() {
        val s = c.settings.state.value
        if (s.fetchEarly == FetchEarly.Never || s.fetchEarly == FetchEarly.Wifi && c.net.metered || !c.net.online.value) return
        val row = c.db.manga().get(id) ?: return
        val chapter = c.library.resumeTarget(id) ?: return
        if (chapter.downloaded) return
        runCatching {
            if (row.novel) c.library.text(row, chapter)
            else {
                val pages = c.library.pages(row, chapter)
                val at = if (chapter.read) 0 else chapter.lastPage
                pages.withIndex().drop(at).take(2).forEach { (i, p) -> c.images.page(PageImage(row.source, row.id, chapter.id, i, p.url, p.imageUrl)).close() }
            }
        }
    }

    private suspend fun loadInsight() {
        if (c.settings.state.value.insights) c.db.manga().get(id)?.let { c.insights.load(it) }
    }

    fun loadRelated() {
        if (related.value != null) return
        viewModelScope.launch {
            val row = c.db.manga().get(id) ?: return@launch
            val showAdult = c.settings.state.value.showAdult
            related.value = try {
                c.library.related(row).filter { it.id != id && (showAdult || !it.adult) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    val marks = c.db.marks().of(id).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val pace = c.db.taste().pace().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The pages of the chapter the user is in. Null while they are on their way. */
    val pages = MutableStateFlow<Pair<Long, List<PageImage>>?>(null)
    val pagesError = MutableStateFlow<String?>(null)

    fun loadPages(chapter: Chapter) {
        if (pages.value?.first == chapter.id) return
        pages.value = null
        pagesError.value = null
        viewModelScope.launch {
            try {
                val row = c.db.manga().get(id) ?: return@launch
                pages.value = chapter.id to c.library.pages(row, chapter).mapIndexed { i, p -> PageImage(row.source, row.id, chapter.id, i, p.url, p.imageUrl) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                pagesError.value = e.friendly()
            }
        }
    }

    fun unmark(m: MarkItem) = viewModelScope.launch { c.db.marks().remove(m.mark.chapterId, m.mark.page) }
    fun score(n: Int) = viewModelScope.launch { c.db.taste().score(id, n) }

    /** Keeps a copy, so it stays whatever becomes of the source it came from. */
    fun useCover(cover: Cover) = viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            val file = app.filesDir.resolve("covers").apply { mkdirs() }.resolve("$id-${System.currentTimeMillis()}")
            c.images.cover(cover).use { it.data.toFile().copyTo(file, true) }
            c.db.manga().get(id)?.let { edit(it.copy(cover = file.toURI().toString())) }
        }.onFailure { message.value = it.friendly() }
    }

    fun setBranch(branch: String) = viewModelScope.launch { c.db.manga().setBranch(id, branch) }

    fun download(chapters: List<Chapter>) = viewModelScope.launch { c.downloads.add(chapters) }
    fun cancel(chapters: List<Long>) = viewModelScope.launch { c.downloads.cancel(chapters) }
    fun deleteSaved(chapters: List<Chapter>) = viewModelScope.launch { c.downloads.delete(chapters) }

    val message = MutableStateFlow<String?>(null)

    fun export(chapters: List<Chapter>, target: Uri) {
        c.scope.launch {
            message.value = try {
                c.downloads.export(chapters, app.contentResolver, target)
                "Exported"
            } catch (e: Exception) {
                e.friendly()
            }
        }
    }

    fun refresh() {
        if (refreshing.value) return
        refreshing.value = true
        error.value = null
        viewModelScope.launch {
            try {
                c.library.refresh(id)
                loadInsight()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error.value = e.friendly()
            } finally {
                refreshing.value = false
            }
        }
    }

    private suspend fun extractSeed(manga: Manga) {
        val url = manga.cover ?: return
        if (manga.seed != null) return
        val request = ImageRequest.Builder(app).data(Cover(manga.source, url)).size(96).allowHardware(false).build()
        val image = (c.imageLoader.execute(request) as? SuccessResult)?.image ?: return
        val color = withContext(Dispatchers.Default) {
            image.toBitmap().asImageBitmap().themeColor(fallback = Color(c.settings.state.value.seed))
        }
        c.db.manga().setSeed(id, color.toArgb())
    }

    fun setSaved(saved: Boolean) = viewModelScope.launch {
        c.db.manga().setInLibrary(id, saved, System.currentTimeMillis())
    }

    fun setRead(chapter: Chapter, read: Boolean) = viewModelScope.launch { c.db.chapters().setRead(chapter.id, read) }

    fun readUpTo(chapter: Chapter) = viewModelScope.launch { c.db.chapters().markReadUpTo(id, chapter.position) }

    suspend fun webUrl(manga: Manga): String? = runCatching {
        withContext(Dispatchers.IO) { c.library.source(manga.source).webUrl(manga) }
    }.getOrNull()

    fun bookmark(ids: List<Long>, on: Boolean) = viewModelScope.launch { c.db.chapters().setBookmarked(ids, on) }
    fun setReadAll(ids: List<Long>, read: Boolean) = viewModelScope.launch { c.db.chapters().setReadAll(ids, read) }
    fun setNotes(text: String) = viewModelScope.launch { c.db.manga().setNotes(id, text.ifBlank { null }) }
    fun hideGroups(groups: Set<String>) = viewModelScope.launch { c.db.manga().setHiddenGroups(id, groups.joinToString("\n").ifEmpty { null }) }

    /** Saves the user's wording. Fields that differ from before are kept from later refreshes. */
    fun edit(new: Manga) = viewModelScope.launch {
        val old = c.db.manga().get(id) ?: return@launch
        val changed = buildSet {
            addAll(old.locked.orEmpty().split(',').filter { it.isNotEmpty() })
            if (new.title != old.title) add("title")
            if (new.author != old.author) add("author")
            if (new.description != old.description) add("description")
            if (new.genre != old.genre) add("genre")
            if (new.cover != old.cover) add("cover")
            if (new.status != old.status) add("status")
        }
        c.db.manga().update(
            old.copy(
                title = new.title, author = new.author, description = new.description, genre = new.genre, cover = new.cover, status = new.status,
                locked = changed.joinToString(","), seed = if (new.cover != old.cover) null else old.seed,
            ),
        )
    }

    fun undoEdits() = viewModelScope.launch {
        c.db.manga().get(id)?.let { c.db.manga().update(it.copy(locked = null, seed = null)) }
        refresh()
    }

    fun useCover(uri: Uri) = viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            val file = app.filesDir.resolve("covers").apply { mkdirs() }.resolve("$id-${System.currentTimeMillis()}")
            app.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use(input::copyTo) }
            c.db.manga().get(id)?.let { edit(it.copy(cover = file.toURI().toString())) }
        }.onFailure { message.value = it.friendly() }
    }

    fun openWeb(manga: Manga) = viewModelScope.launch {
        val url = webUrl(manga) ?: return@launch
        runCatching {
            app.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

private enum class Section(val label: String) { Chapters("Chapters"), Pages("Pages"), Details("Details"), Similar("Similar") }

@Composable
fun DetailScreen(id: Long, sharedKey: String, go: Go) {
    val app = LocalContext.current.applicationContext as App
    val c = app.container
    val vm = viewModel(key = "detail-$id") { DetailViewModel(app, id) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val insight by vm.insight.collectAsStateWithLifecycle()
    val related by vm.related.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val categories by remember { c.db.categories().observe() }.collectAsStateWithLifecycle(emptyList())
    val tracks by remember(id) { c.db.tracks().observe(id) }.collectAsStateWithLifecycle(emptyList())
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); vm.message.value = null } }
    var section by rememberSaveable { mutableStateOf(enumOr(c.settings.state.value.detailTab, Section.Chapters)) }
    LaunchedEffect(section) { if (section == Section.Similar) vm.loadRelated() }
    val marks by vm.marks.collectAsStateWithLifecycle()
    val pace by vm.pace.collectAsStateWithLifecycle()
    val pages by vm.pages.collectAsStateWithLifecycle()
    val pagesError by vm.pagesError.collectAsStateWithLifecycle()
    val s = LocalSettings.current
    val first = ui?.resume?.id
    LaunchedEffect(first) { if (first != null) { kotlinx.coroutines.delay(600); vm.fetchEarly() } }
    var pickedPages by remember { mutableStateOf(emptySet<Int>()) }
    BackHandler(pickedPages.isNotEmpty()) { pickedPages = emptySet() }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var menu by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    BackHandler(selected.isNotEmpty()) { selected = emptySet() }

    Private(ui?.manga)
    CoverTheme(ui?.manga?.seed) {
        val list = rememberLazyListState()
        val scrolled by remember { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 120 } }
        val state = ui
        var newestFirst by rememberSaveable { mutableStateOf(true) }
        var filter by rememberSaveable { mutableStateOf(ChapterFilter.All) }
        var find by rememberSaveable { mutableStateOf<String?>(null) }
        val branches = remember(state?.chapters) { state?.chapters.orEmpty().mapNotNull { it.branch }.distinct().sorted() }
        val hidden = remember(state?.manga?.hiddenGroups) { state?.manga?.hiddenGroups?.lines().orEmpty().toSet() }
        val groups = remember(state?.chapters) { state?.chapters.orEmpty().mapNotNull { it.scanlator }.distinct().sorted() }
        val mine = remember(state?.chapters, state?.manga?.branch, hidden) {
            val all = state?.chapters.orEmpty()
            (if (branches.size < 2) all else all.filter { it.branch == state?.manga?.branch }).filter { it.scanlator !in hidden }
        }
        val chapters = remember(mine, newestFirst, filter, find) {
            val text = find.orEmpty().trim()
            mine.filter { filter.fits(it) && (text.isEmpty() || it.name.contains(text, ignoreCase = true)) }.let { if (newestFirst) it else it.asReversed() }
        }
        Page(
            snackbar = snackbar,
            topBar = {
                if (selected.isNotEmpty()) TopAppBar(
                    title = { Text("${selected.size} selected") }, navigationIcon = { Tool(R.drawable.ic_close, "Clear selection") { selected = emptySet() } },
                    actions = {
                        Tool(R.drawable.ic_select_all, "Select all") { selected = chapters.map { it.id }.toSet() }
                        Tool(R.drawable.ic_swap_vert, "Select everything between") {
                            val at = chapters.indices.filter { chapters[it].id in selected }
                            selected = chapters.subList(at.first(), at.last() + 1).map { it.id }.toSet()
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) else TopAppBar(
                    title = { if (scrolled) Text(state?.manga?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { BackButton(go.back) },
                    actions = {
                        if (refreshing) LoadingIndicator(Modifier.size(40.dp)) else Tool(R.drawable.ic_refresh, "Check for new chapters", onClick = vm::refresh)
                        Tool(R.drawable.ic_download, "Download chapters", state != null) { sheet = Sheet.Download }
                        Box {
                            Tool(R.drawable.ic_more_vert, "More", state != null) { menu = true }
                            DropdownMenu(menu, { menu = false }) {
                                val m = state?.manga
                                @Composable fun entry(text: String, icon: Int, act: () -> Unit) = DropdownMenuItem({ Text(text) }, { menu = false; act() }, leadingIcon = { Symbol(icon) })
                                entry("Shelves", R.drawable.ic_label) { sheet = Sheet.Shelves }
                                entry("Notes", R.drawable.ic_edit) { sheet = Sheet.Notes }
                                entry(if ((m?.myScore ?: 0) > 0) "Your score: ${m?.myScore}" else "Give a score", R.drawable.ic_star) { sheet = Sheet.Score }
                                if ((m?.lastReadAt ?: 0) > 0) entry("Your time with it", R.drawable.ic_schedule) { sheet = Sheet.Stats }
                                if (m != null) entry(if (m.id in Secret.titles) "Stop reading incognito" else "Read incognito", R.drawable.ic_visibility_off) { if (!Secret.titles.add(m.id)) { Secret.titles.remove(m.id); vm.message.value = "Your reading is remembered again" } else vm.message.value = "Nothing about this title is kept until the app closes" }
                                if ((m?.lastReadAt ?: 0) > 0) entry("Remove from history", R.drawable.ic_history) { scope.launch { c.db.manga().forget(id); vm.message.value = "Removed from history" } }
                                entry("Put on home screen", R.drawable.ic_home) { scope.launch { if (m != null && !pinTitle(app, m)) vm.message.value = "Your launcher does not take icons" } }
                                if (m != null) entry("Not interested", R.drawable.ic_mood_bad) { scope.launch { c.insights.dismiss(m); vm.message.value = "It will not be suggested" } }
                                entry("Edit details", R.drawable.ic_format_paint) { sheet = Sheet.Edit }
                                entry("Move to another source", R.drawable.ic_swap_horiz) { go.to(MigrateKey(listOf(id))) }
                                if (groups.size > 1) entry("Scanlation groups", R.drawable.ic_group) { sheet = Sheet.Groups }
                                entry("Share", R.drawable.ic_share) {
                                    scope.launch {
                                        val url = m?.let { vm.webUrl(it) } ?: return@launch
                                        app.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${m.title}\n$url"), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                }
                                if (state?.novel == true) { entry("Export as EPUB", R.drawable.ic_upload_file) { sheet = Sheet.Epub }; entry("Save as plain text", R.drawable.ic_text_fields) { sheet = Sheet.Text } }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = if (scrolled) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent),
                )
            },
            floating = {
                val savePicked = {
                    val list = pages?.second.orEmpty().filter { it.index in pickedPages }
                    pickedPages = emptySet()
                    c.scope.launch { savePictures(app, c, list) }
                    Unit
                }
                if (pickedPages.isNotEmpty()) ExtendedFloatingActionButton(
                    { Text(if (pickedPages.size == 1) "Save 1 page" else "Save ${pickedPages.size} pages") }, { Symbol(R.drawable.ic_save) }, savePicked,
                    containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                )
                val resume = state?.resume
                // At the top the page has a bigger button of its own.
                AnimatedVisibility(resume != null && s.continueButton && selected.isEmpty() && pickedPages.isEmpty() && scrolled, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                    if (resume == null) return@AnimatedVisibility
                    val started = state.chapters.any { it.lastReadAt > 0 }
                    FloatingActionButton({ go.read(resume, state.manga) }, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                        Symbol(R.drawable.ic_play_arrow, if (started) "Continue ${resume.name}" else "Start reading")
                    }
                }
            },
        ) { padding ->
            if (state == null) {
                Loading(Modifier.padding(padding))
                return@Page
            }
            LaunchedEffect(section, state.resume?.id) { if (section == Section.Pages) state.resume?.let(vm::loadPages) }
            val wide = LocalConfiguration.current.screenWidthDp >= 600
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Backdrop(
                    state.manga,
                    Modifier.fillMaxWidth().height(380.dp).graphicsLayer { translationY = if (list.firstVisibleItemIndex == 0) -list.firstVisibleItemScrollOffset.toFloat() else -size.height },
                )
                LazyColumn(
                    state = list,
                    // Long lines are hard to read, so the column stops growing on wide windows.
                    modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
                    contentPadding = PaddingValues(16.dp, padding.calculateTopPadding(), 16.dp, padding.calculateBottomPadding() + 96.dp),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    item(key = "header", contentType = "header") { Header(state, sharedKey, go) { sheet = Sheet.Cover } }
                    item(key = "actions", contentType = "actions") {
                        Actions(
                            state.manga, tracks.size, save = {
                                vm.setSaved(it)
                                if (it && categories.isNotEmpty()) sheet = Sheet.Shelves
                                else if (it && app.container.settings.state.value.trackOnAdd && app.container.trackers.accounts.value.isNotEmpty() && tracks.isEmpty()) sheet = Sheet.Track
                            },
                            track = { sheet = Sheet.Track }, web = { scope.launch { vm.webUrl(state.manga)?.let { go.to(WebKey(it, state.manga.source)) } } }, notes = { sheet = Sheet.Notes },
                        )
                    }
                    state.resume?.let { resume ->
                        item(key = "resume", contentType = "resume") {
                            ResumeBar(resume, state.chapters.any { it.lastReadAt > 0 }, mine.count { !it.read }, remember(mine, pace, s.readingTime) { if (state.novel || !s.readingTime) null else estimate(mine, pace) }) { go.read(resume, state.manga) }
                        }
                    }
                    item(key = "about", contentType = "about") { About(state.manga) { go.to(GenreKey(it, state.manga.source, state.manga.id)) } }
                    if (!state.manga.notes.isNullOrBlank()) item(key = "notes") {
                        Surface({ sheet = Sheet.Notes }, Modifier.fillMaxWidth().padding(top = 12.dp), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.tertiaryContainer) {
                            Markdown(state.manga.notes, Modifier.padding(20.dp, 14.dp))
                        }
                    }
                    item(key = "sections", contentType = "sections") { Choice(Section.entries.filter { (it != Section.Pages || !state.novel && s.pagesTab) && (it != Section.Similar || s.similarTab) }, section, { section = it }, { it.label }, Modifier.padding(top = 20.dp, bottom = 4.dp)) }
                    if (section == Section.Pages && !state.novel) {
                        pages(pickedPages, { pickedPages = if (it in pickedPages) pickedPages - it else pickedPages + it }, marks, pages?.takeIf { it.first == state.resume?.id }?.second, state.resume, pagesError, state.manga.seed, if (wide) 6 else 3, go, { vm.unmark(it) }) { state.resume?.let(vm::loadPages) }
                        return@LazyColumn
                    }
                    if (section == Section.Details) {
                        item(key = "score") { Line("Your score", body = if (state.manga.myScore > 0) "${state.manga.myScore} of 10" else "Not scored yet", icon = R.drawable.ic_star) { sheet = Sheet.Score } }
                        details(state.manga, insight, { go.to(GenreKey(it)) }) { go.to(SearchKey(it)) }
                        return@LazyColumn
                    }
                    if (section == Section.Similar) {
                        similar(related, insight, { go.open(it, "similar") }) { go.to(SearchKey(it)) }
                        return@LazyColumn
                    }
                    if (branches.size > 1) item(key = "branches", contentType = "branches") {
                        ChoiceStrip(branches, state.manga.branch.orEmpty(), { vm.setBranch(it) }, { it }, Modifier.padding(vertical = 4.dp), icon = { Symbol(R.drawable.ic_group, modifier = Modifier.size(18.dp)) })
                    }
                    item(key = "bar", contentType = "bar") {
                        Column(Modifier.padding(vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (find != null) SearchField(find.orEmpty(), { find = it }, "Chapter name or number", Modifier.weight(1f), lead = { Tool(R.drawable.ic_close, "Stop searching") { find = null } })
                                else {
                                    Column(Modifier.weight(1f)) {
                                        Text(when (chapters.size) { 0 -> "Chapters"; 1 -> "1 chapter"; else -> "${chapters.size} chapters" }, style = MaterialTheme.typography.titleLargeEmphasized)
                                        val missing = remember(mine) { missing(mine) }
                                        if (missing > 0) Text("$missing missing at this source", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                    }
                                    Tool(if (s.chapterGrid) R.drawable.ic_format_list else R.drawable.ic_view_day, if (s.chapterGrid) "Show as list" else "Show as tiles") { c.settings.update { copy(chapterGrid = !chapterGrid) } }
                                    Tool(R.drawable.ic_search, "Find a chapter") { find = "" }
                                    Tool(R.drawable.ic_swap_vert, if (newestFirst) "Show oldest first" else "Show newest first") { newestFirst = !newestFirst }
                                }
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                                ChapterFilter.entries.forEach { f -> FilterChip(f == filter, { filter = f }, { Text(f.label) }) }
                            }
                        }
                    }
                    if (chapters.isEmpty()) item(key = "empty") {
                        when {
                            error != null -> Message(R.drawable.ic_cloud_off, "Could not load chapters", error!!, action = "Try again", onAction = vm::refresh)
                            refreshing -> Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) { LoadingIndicator(Modifier.size(56.dp)) }
                            mine.isNotEmpty() -> Message(R.drawable.ic_check, "No matches", "No chapter fits what you are looking for.")
                            else -> Message(R.drawable.ic_menu_book, "No chapters", "The source lists none for this title.", action = "Search other sources", onAction = { go.to(SearchKey(state.manga.title)) })
                        }
                    }
                    fun toggle(x: Chapter) { selected = if (x.id in selected) selected - x.id else selected + x.id }
                    if (s.chapterGrid) chapterGrid(chapters, if (wide) 8 else 5, selected, { if (selected.isEmpty()) go.read(it, state.manga) else toggle(it) }, ::toggle)
                    else itemsIndexed(chapters, key = { _, x -> x.id }, contentType = { _, _ -> "chapter" }) { i, chapter ->
                        SwipeRow(chapter, vm) {
                            ChapterRow(
                                chapter, i, chapters.size, state.queue[chapter.id], chapter.id in selected,
                                { if (selected.isEmpty()) go.read(chapter, state.manga) else selected = if (chapter.id in selected) selected - chapter.id else selected + chapter.id },
                                { selected = if (chapter.id in selected) selected - chapter.id else selected + chapter.id }, vm,
                            )
                        }
                    }
                }
                AnimatedVisibility(selected.isNotEmpty(), Modifier.align(Alignment.BottomCenter), slideInVertically { it } + fadeIn(), slideOutVertically { it } + fadeOut()) {
                    val picked = state.chapters.filter { it.id in selected }
                    val ids = picked.map { it.id }
                    HorizontalFloatingToolbar(true, Modifier.padding(bottom = padding.calculateBottomPadding() + 12.dp), colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors()) {
                        val allRead = picked.all { it.read }
                        val allMarked = picked.all { it.bookmarked }
                        Tool(if (allRead) R.drawable.ic_deselect else R.drawable.ic_done_all, if (allRead) "Mark unread" else "Mark read") { vm.setReadAll(ids, !allRead); selected = emptySet() }
                        if (picked.size == 1) Tool(R.drawable.ic_keyboard_arrow_down, "Mark this and older read") { vm.readUpTo(picked[0]); selected = emptySet() }
                        Tool(if (allMarked) R.drawable.ic_bookmark_fill else R.drawable.ic_bookmark_add, if (allMarked) "Remove bookmark" else "Bookmark") { vm.bookmark(ids, !allMarked); selected = emptySet() }
                        if (picked.any { !it.downloaded }) Tool(R.drawable.ic_download, "Download") { vm.download(picked); selected = emptySet() }
                        if (picked.any { it.downloaded }) Tool(R.drawable.ic_delete, "Delete downloads") { vm.deleteSaved(picked.filter { it.downloaded }); selected = emptySet() }
                    }
                }
            }
        }
        if (state != null) when (sheet) {
            Sheet.Download -> DownloadSheet(state.manga, mine, state.queue, vm) { sheet = null }
            Sheet.Shelves -> ShelfDialog(categories.map { it.category }, listOf(id), { sheet = null }, { go.to(CategoriesKey) }) { add, remove -> scope.launch { c.db.categories().set(id, c.db.categories().of(id) - remove + add) } }
            Sheet.Track -> TrackSheet(state.manga, go) { sheet = null }
            Sheet.Notes -> NotesSheet(state.manga.notes.orEmpty(), { sheet = null }) { vm.setNotes(it) }
            Sheet.Edit -> EditSheet(state.manga, { sheet = null }, { vm.undoEdits() }) { vm.edit(it) }
            Sheet.Cover -> CoverDialog(state.manga, vm, { sheet = Sheet.Covers }) { sheet = null }
            Sheet.Covers -> CoverFinder(state.manga, { sheet = null }) { vm.useCover(it) }
            Sheet.Score -> ScoreDialog(state.manga.myScore, { sheet = null }) { vm.score(it) }
            Sheet.Epub -> EpubSheet(state.manga, state.chapters) { sheet = null }
            Sheet.Text -> EpubSheet(state.manga, state.chapters, true) { sheet = null }
            Sheet.Stats -> TitleStatsSheet(state.manga, state.chapters) { sheet = null }
            Sheet.Groups -> Pick("Show chapters by", groups, groups.indices.filter { groups[it] !in hidden }.toSet(), true, { sheet = null }) { shown -> vm.hideGroups(groups.filterIndexed { i, _ -> i !in shown }.toSet()) }
            null -> {}
        }
    }
}

private enum class Sheet { Download, Shelves, Track, Notes, Edit, Cover, Covers, Score, Epub, Text, Stats, Groups }

private enum class ChapterFilter(val label: String) {
    All("All"), Unread("Unread"), Saved("Saved"), Marked("Bookmarked");
    fun fits(c: Chapter) = when (this) { All -> true; Unread -> !c.read; Saved -> c.downloaded; Marked -> c.bookmarked }
}

/** Whole chapter numbers skipped between the lowest and highest one listed. */
private fun missing(list: List<Chapter>): Int {
    val numbers = list.filter { it.number >= 1 }.map { it.number.toInt() }.toSet()
    return if (numbers.size < 2) 0 else (numbers.max() - numbers.min() + 1) - numbers.size
}

@Composable
private fun Header(ui: DetailUi, sharedKey: String, go: Go, cover: () -> Unit) {
    val manga = ui.manga
    BoxWithConstraints(Modifier.padding(top = 8.dp)) {
        val wide = maxWidth > 520.dp
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            CoverImage(
                manga,
                Modifier.width(if (wide) 200.dp else 132.dp).aspectRatio(0.7f).sharedCover(sharedKey).clip(MaterialTheme.shapes.extraLarge).clickable(onClickLabel = "See cover", onClick = cover),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    manga.title, style = if (wide) MaterialTheme.typography.displaySmallEmphasized else MaterialTheme.typography.headlineSmallEmphasized,
                    maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.combinedClickable(onClick = {}, onLongClickLabel = "Search for this title", onLongClick = { go.to(SearchKey(manga.title)) }),
                )
                manga.author?.let {
                    Text(
                        it, Modifier.padding(top = 6.dp).clickable(onClickLabel = "More by them") { go.to(SearchKey(it.substringBefore(','))) },
                        style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.primary,
                    )
                }
                FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    manga.state.takeIf { it != Status.Unknown }?.let { Pill(it.label) }
                    manga.rating?.takeIf { it > 0 }?.let { Pill(String.format(LocalConfiguration.current.locales[0], "%.1f", it), R.drawable.ic_star) }
                    if (manga.nextAt > System.currentTimeMillis()) {
                        val days = ((manga.nextAt - System.currentTimeMillis()) / 86_400_000L + 1).toInt()
                        Pill(if (days == 1) "Next tomorrow" else "Next in $days days", R.drawable.ic_schedule)
                    }
                    if (manga.myScore > 0) Pill("Yours: ${manga.myScore}", R.drawable.ic_star, MaterialTheme.colorScheme.tertiaryContainer)
                    if (ui.sourceName.isNotEmpty()) Pill(ui.sourceName)
                }
            }
        }
    }
}

/** Four things people do with a title, side by side. */
@Composable
private fun Actions(manga: Manga, tracked: Int, save: (Boolean) -> Unit, track: () -> Unit, web: () -> Unit, notes: () -> Unit) {
    Row(Modifier.padding(top = 20.dp), Arrangement.spacedBy(8.dp)) {
        @Composable fun act(label: String, icon: Int, on: Boolean, onClick: () -> Unit) {
            val scheme = MaterialTheme.colorScheme
            Surface(
                onClick, Modifier.weight(1f), shape = if (on) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.large,
                color = if (on) scheme.primaryContainer else scheme.surfaceContainerHigh,
            ) {
                Column(Modifier.padding(vertical = 12.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Symbol(icon)
                    FitLabel(label, Modifier.padding(top = 4.dp))
                }
            }
        }
        act(if (manga.inLibrary) "Saved" else "Save", if (manga.inLibrary) R.drawable.ic_bookmark_fill else R.drawable.ic_bookmark, manga.inLibrary) { save(!manga.inLibrary) }
        act(if (tracked > 0) "Tracked" else "Track", R.drawable.ic_sync, tracked > 0, track)
        act("Notes", R.drawable.ic_edit, !manga.notes.isNullOrBlank(), notes)
        act("Website", R.drawable.ic_public, false, web)
    }
}

@Composable
private fun About(manga: Manga, search: (String) -> Unit) {
    val short = LocalSettings.current.shortAbout
    var expanded by rememberSaveable(short) { mutableStateOf(!short) }
    val motion = MaterialTheme.motionScheme
    Column(Modifier.padding(top = 20.dp)) {
        manga.description?.let {
            Text(
                it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = if (expanded) "Show less" else "Show more") { expanded = !expanded }.animateContentSize(motion.defaultSpatialSpec()),
            )
        }
        val genres = manga.genres
        if (expanded) FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { genres.forEach { g -> SuggestionChip({ search(g) }, { Text(g) }) } }
        else if (genres.isNotEmpty()) Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { genres.forEach { g -> SuggestionChip({ search(g) }, { Text(g) }) } }
    }
}

/** A swipe does what the user chose for that side, then the row springs back. */
@Composable
private fun SwipeRow(chapter: Chapter, vm: DetailViewModel, content: @Composable () -> Unit) {
    val s = LocalSettings.current
    if (s.swipeLeft == SwipeAction.None && s.swipeRight == SwipeAction.None) return content()
    fun act(a: SwipeAction) = when (a) {
        SwipeAction.Read -> vm.setRead(chapter, !chapter.read)
        SwipeAction.Bookmark -> vm.bookmark(listOf(chapter.id), !chapter.bookmarked)
        SwipeAction.Download -> if (chapter.downloaded) vm.deleteSaved(listOf(chapter)) else vm.download(listOf(chapter))
        SwipeAction.None -> null
    }
    val scope = rememberCoroutineScope()
    val swipe = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        swipe, enableDismissFromStartToEnd = s.swipeRight != SwipeAction.None, enableDismissFromEndToStart = s.swipeLeft != SwipeAction.None,
        backgroundContent = {
            val right = swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val action = if (right) s.swipeRight else s.swipeLeft
            if (swipe.dismissDirection != SwipeToDismissBoxValue.Settled) Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.shapes.large).padding(horizontal = 24.dp), if (right) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Symbol(when (action) { SwipeAction.Read -> R.drawable.ic_check; SwipeAction.Bookmark -> R.drawable.ic_bookmark; else -> if (chapter.downloaded) R.drawable.ic_delete else R.drawable.ic_download }, action.label)
            }
        },
        onDismiss = { side -> act(if (side == SwipeToDismissBoxValue.StartToEnd) s.swipeRight else s.swipeLeft); scope.launch { swipe.reset() } },
    ) { content() }
}

@Composable
private fun ChapterRow(chapter: Chapter, index: Int, count: Int, download: Download?, selected: Boolean, onClick: () -> Unit, onLong: () -> Unit, vm: DetailViewModel) {
    val ask = rememberNotifyRequest()
    SegmentedListItem(
        selected = selected, onClick = onClick, onLongClick = onLong, onLongClickLabel = "Select", shapes = ListItemDefaults.segmentedShapes(index, count), colors = rowColors(),
        supportingContent = {
            val parts = buildList {
                if (chapter.uploadedAt > 0) add(DateUtils.getRelativeTimeSpanString(chapter.uploadedAt, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString())
                chapter.scanlator?.let(::add)
                if (!chapter.read && chapter.pageCount > 0) add("Page ${chapter.lastPage + 1} of ${chapter.pageCount}")
            }
            if (parts.isNotEmpty()) Text(parts.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        leadingContent = if (chapter.bookmarked) ({ Symbol(R.drawable.ic_bookmark_fill, "Bookmarked", Modifier.size(20.dp)) }) else null,
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (chapter.read) Symbol(R.drawable.ic_check, "Read")
                when {
                    chapter.downloaded -> Box(Modifier.size(48.dp), Alignment.Center) { Symbol(R.drawable.ic_download_done, "Saved on this device") }
                    download?.state == DownloadState.Running && download.total > 0 -> Box(Modifier.size(48.dp), Alignment.Center) { CircularWavyProgressIndicator({ download.done / download.total.toFloat() }, Modifier.size(28.dp)) }
                    download != null && download.state != DownloadState.Failed -> Tool(R.drawable.ic_schedule, "Cancel download of ${chapter.name}") { vm.cancel(listOf(chapter.id)) }
                    else -> Tool(if (download != null) R.drawable.ic_cloud_off else R.drawable.ic_download, if (download != null) "Download failed, try ${chapter.name} again" else "Download ${chapter.name}") { ask(); vm.download(listOf(chapter)) }
                }
            }
        },
    ) { Text(chapter.name, Modifier.alpha(if (chapter.read) 0.55f else 1f), maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = if (chapter.read) null else FontWeight.SemiBold) }
}

@Composable
private fun NotesSheet(initial: String, close: () -> Unit, save: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    ModalBottomSheet({ save(text.trim()); close() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).imePadding(), Arrangement.spacedBy(12.dp)) {
            Text("Notes", style = MaterialTheme.typography.headlineSmallEmphasized)
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 200.dp), placeholder = { Text("Who was that again? **Bold**, *italic*, - lists and links work.") }, shape = MaterialTheme.shapes.extraLarge)
            Button({ save(text.trim()); close() }, ButtonDefaults.shapes(), Modifier.fillMaxWidth()) { Text("Save") }
        }
    }
}

@Composable
private fun EditSheet(manga: Manga, close: () -> Unit, undo: () -> Unit, save: (Manga) -> Unit) {
    var title by rememberSaveable { mutableStateOf(manga.title) }
    var author by rememberSaveable { mutableStateOf(manga.author.orEmpty()) }
    var about by rememberSaveable { mutableStateOf(manga.description.orEmpty()) }
    var tags by rememberSaveable { mutableStateOf(manga.genres.joinToString(", ")) }
    var status by rememberSaveable { mutableStateOf(manga.state) }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp).imePadding(), Arrangement.spacedBy(12.dp)) {
            Text("Edit details", style = MaterialTheme.typography.headlineSmallEmphasized)
            @Composable fun field(label: String, value: String, lines: Int = 1, set: (String) -> Unit) = OutlinedTextField(value, set, Modifier.fillMaxWidth(), label = { Text(label) }, minLines = lines, singleLine = lines == 1, shape = MaterialTheme.shapes.large)
            field("Title", title) { title = it }
            field("Author", author) { author = it }
            field("Genres, separated by commas", tags) { tags = it }
            field("Description", about, 4) { about = it }
            ChoiceStrip(Status.entries, status, { status = it }, { it.label })
            Text("What you change stays yours when the title is refreshed.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!manga.locked.isNullOrEmpty()) OutlinedButton({ undo(); close() }, ButtonDefaults.shapes()) { Text("Undo my edits") }
                Button({
                    save(manga.copy(title = title.trim().ifEmpty { manga.title }, author = author.trim().ifEmpty { null }, description = about.trim().ifEmpty { null }, genre = tags.trim().ifEmpty { null }, status = status.ordinal))
                    close()
                }, ButtonDefaults.shapes(), Modifier.weight(1f)) { Text("Save") }
            }
        }
    }
}

@Composable
private fun CoverDialog(manga: Manga, vm: DetailViewModel, others: () -> Unit, close: () -> Unit) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) vm.useCover(uri); close() }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = close).padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            CoverImage(manga, Modifier.widthIn(max = 480.dp).fillMaxWidth().aspectRatio(0.7f).clip(MaterialTheme.shapes.extraLarge), ContentScale.Fit)
            HorizontalFloatingToolbar(true, Modifier.padding(top = 20.dp)) {
                Tool(R.drawable.ic_share, "Share cover") { close(); c.scope.launch { shareCover(context, c, manga) } }
                Tool(R.drawable.ic_image, "Use another picture") { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                Tool(R.drawable.ic_search, "Covers from other sources", onClick = others)
                if (manga.locked.orEmpty().contains("cover")) Tool(R.drawable.ic_refresh, "Back to the original") { vm.undoEdits(); close() }
            }
        }
    }
}

private suspend fun shareCover(context: Context, c: Container, manga: Manga) {
    val url = manga.cover ?: return
    runCatching {
        val file = context.cacheDir.resolve("shared").apply { mkdirs() }.resolve("cover.jpg")
        c.images.cover(Cover(manga.source, url)).use { it.data.toFile().copyTo(file, true) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/*").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Asks once for permission to show progress; downloads work without it. */
@Composable
fun rememberNotifyRequest(): () -> Unit {
    if (Build.VERSION.SDK_INT < 33) return {}
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    return { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
}

@Composable
private fun DownloadSheet(manga: Manga, chapters: List<Chapter>, queue: Map<Long, Download>, vm: DetailViewModel, close: () -> Unit) {
    val ask = rememberNotifyRequest()
    val saved = chapters.filter { it.downloaded }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.comicbook+zip")) { uri ->
        if (uri != null) vm.export(saved, uri)
        close()
    }
    ModalBottomSheet(onDismissRequest = close) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            Text("Download", style = MaterialTheme.typography.headlineSmallEmphasized, modifier = Modifier.padding(8.dp, 0.dp, 8.dp, 12.dp))
            Batch.entries.forEachIndexed { i, batch ->
                val pick = remember(chapters) { batch.pick(chapters) }
                SegmentedListItem(
                    onClick = { ask(); vm.download(pick); close() },
                    enabled = pick.isNotEmpty(),
                    shapes = ListItemDefaults.segmentedShapes(i, Batch.entries.size),
                    colors = rowColors(),
                    leadingContent = { Symbol(R.drawable.ic_download) },
                    supportingContent = {
                        Text(when (pick.size) { 0 -> "Nothing left to save"; 1 -> "1 chapter"; else -> "${pick.size} chapters" })
                    },
                ) { Text(batch.label) }
            }
            val waiting = queue.keys.toList()
            val more = buildList {
                if (waiting.isNotEmpty()) add(Triple(R.drawable.ic_close, "Cancel ${waiting.size} waiting") { vm.cancel(waiting); close(); Unit })
                if (saved.isNotEmpty()) {
                    add(Triple(R.drawable.ic_upload_file, "Export ${saved.size} saved as CBZ") {
                        export.launch(manga.title.replace(Regex("[\\\\/:*?\"<>|]"), " ").take(80) + ".cbz")
                    })
                    add(Triple(R.drawable.ic_delete, "Delete ${saved.size} saved") { vm.deleteSaved(saved); close() })
                }
            }
            if (more.isNotEmpty()) Spacer(Modifier.height(12.dp))
            more.forEachIndexed { i, (icon, label, action) ->
                SegmentedListItem(
                    onClick = action, shapes = ListItemDefaults.segmentedShapes(i, more.size), colors = rowColors(),
                    leadingContent = { Symbol(icon) },
                ) { Text(label) }
            }
        }
    }
}
