package app.komanoki.ui.detail

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.komanoki.App
import app.komanoki.Container
import app.komanoki.R
import app.komanoki.data.Chapter
import app.komanoki.data.Download
import app.komanoki.data.DownloadState
import app.komanoki.data.Manga
import app.komanoki.data.friendly
import app.komanoki.image.Cover
import app.komanoki.source.Details
import app.komanoki.source.Status
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.ChoiceStrip
import app.komanoki.ui.components.CoverImage
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.rowColors
import app.komanoki.ui.components.sharedCover
import app.komanoki.ui.theme.CoverTheme
import app.komanoki.work.Batch
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.materialkolor.ktx.themeColor
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.rating
import androidx.compose.ui.platform.LocalConfiguration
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
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DetailUi(
    val manga: Manga,
    val chapters: List<Chapter>,
    val resume: Chapter?,
    val sourceName: String,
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
        DetailUi(m, list, c.library.resumeTarget(list, m.branch), name, queue.associateBy { it.chapterId })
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

    fun openWeb(manga: Manga) = viewModelScope.launch {
        val url = webUrl(manga) ?: return@launch
        runCatching {
            app.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

@Composable
fun DetailScreen(
    id: Long,
    sharedKey: String,
    read: (Long, Int?) -> Unit,
    back: () -> Unit,
    search: (String) -> Unit,
    openSimilar: (Manga) -> Unit,
) {
    val app = LocalContext.current.applicationContext as App
    val vm = viewModel(key = "detail-$id") { DetailViewModel(app, id) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val insight by vm.insight.collectAsStateWithLifecycle()
    val related by vm.related.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); vm.message.value = null }
    }
    var section by rememberSaveable { mutableStateOf(Section.Chapters) }
    LaunchedEffect(section) { if (section == Section.Similar) vm.loadRelated() }
    var downloadSheet by remember { mutableStateOf(false) }

    CoverTheme(ui?.manga?.seed) {
        val list = rememberLazyListState()
        val titleInBar by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
        val scroll = TopAppBarDefaults.pinnedScrollBehavior()
        Scaffold(
            modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = {
                        if (titleInBar) Text(ui?.manga?.title.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    navigationIcon = {
                        IconButton(onClick = back, shapes = IconButtonDefaults.shapes()) {
                            Symbol(R.drawable.ic_arrow_back, "Back")
                        }
                    },
                    actions = {
                        if (refreshing) LoadingIndicator(Modifier.size(40.dp)) else {
                            IconButton(onClick = vm::refresh, shapes = IconButtonDefaults.shapes()) {
                                Symbol(R.drawable.ic_refresh, "Check for new chapters")
                            }
                        }
                        IconButton(onClick = { downloadSheet = true }, enabled = ui != null, shapes = IconButtonDefaults.shapes()) {
                            Symbol(R.drawable.ic_download, "Download chapters")
                        }
                        IconButton(onClick = { ui?.let { vm.openWeb(it.manga) } }, shapes = IconButtonDefaults.shapes()) {
                            Symbol(R.drawable.ic_public, "Open in browser")
                        }
                    },
                    scrollBehavior = scroll,
                )
            },
        ) { padding ->
            val state = ui
            if (state == null) {
                Loading(Modifier.padding(padding))
                return@Scaffold
            }
            var newestFirst by rememberSaveable { mutableStateOf(true) }
            var unreadOnly by rememberSaveable { mutableStateOf(false) }
            var find by rememberSaveable { mutableStateOf<String?>(null) }
            val branches = remember(state.chapters) { state.chapters.mapNotNull { it.branch }.distinct().sorted() }
            val mine = remember(state.chapters, state.manga.branch) {
                if (branches.size < 2) state.chapters else state.chapters.filter { it.branch == state.manga.branch }
            }
            val chapters = remember(mine, newestFirst, unreadOnly, find) {
                val text = find.orEmpty().trim()
                mine.filter { (!unreadOnly || !it.read) && (text.isEmpty() || it.name.contains(text, ignoreCase = true)) }
                    .let { if (newestFirst) it else it.asReversed() }
            }
            if (downloadSheet) {
                DownloadSheet(state.manga, mine, state.queue, vm) { downloadSheet = false }
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    state = list,
                    // Long lines are hard to read, so the column stops growing on wide windows.
                    modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(),
                        bottom = padding.calculateBottomPadding() + 32.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    item(key = "header", contentType = "header") { Header(state, sharedKey, vm, read) }
                    item(key = "about", contentType = "about") { About(state.manga, search) }
                    item(key = "sections", contentType = "sections") {
                        Choice(Section.entries, section, { section = it }, { it.label }, Modifier.padding(top = 20.dp, bottom = 4.dp))
                    }
                    if (section == Section.Details) {
                        details(state.manga, insight, search)
                        return@LazyColumn
                    }
                    if (section == Section.Similar) {
                        similar(related, insight, openSimilar, search)
                        return@LazyColumn
                    }
                    if (branches.size > 1) {
                        item(key = "branches", contentType = "branches") {
                            ChoiceStrip(
                                branches, state.manga.branch.orEmpty(), { vm.setBranch(it) }, { it }, Modifier.padding(vertical = 4.dp),
                                icon = { Symbol(R.drawable.ic_group, modifier = Modifier.size(18.dp)) },
                            )
                        }
                    }
                    item(key = "bar", contentType = "bar") {
                        Row(
                            Modifier.padding(top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val text = find
                            if (text != null) {
                                TextField(
                                    text, { find = it }, Modifier.weight(1f), singleLine = true, shape = CircleShape,
                                    placeholder = { Text("Chapter name or number") },
                                    trailingIcon = {
                                        IconButton(onClick = { find = null }, shapes = IconButtonDefaults.shapes()) {
                                            Symbol(R.drawable.ic_close, "Stop searching")
                                        }
                                    },
                                    colors = TextFieldDefaults.colors(
                                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                                    ),
                                )
                            } else {
                                Text(
                                    when (chapters.size) { 0 -> "Chapters"; 1 -> "1 chapter"; else -> "${chapters.size} chapters" },
                                    style = MaterialTheme.typography.titleLargeEmphasized,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(onClick = { find = "" }, shapes = IconButtonDefaults.shapes()) {
                                    Symbol(R.drawable.ic_search, "Find a chapter")
                                }
                            }
                            IconToggleButton(unreadOnly, { unreadOnly = it }, shapes = IconButtonDefaults.toggleableShapes()) {
                                Symbol(R.drawable.ic_filter_list, if (unreadOnly) "Show all chapters" else "Show unread only")
                            }
                            IconButton(onClick = { newestFirst = !newestFirst }, shapes = IconButtonDefaults.shapes()) {
                                Symbol(R.drawable.ic_swap_vert, if (newestFirst) "Show oldest first" else "Show newest first")
                            }
                        }
                    }
                    if (chapters.isEmpty()) {
                        item(key = "empty") {
                            when {
                                error != null -> Message(
                                    R.drawable.ic_cloud_off, "Could not load chapters", error!!,
                                    action = "Try again", onAction = vm::refresh,
                                )
                                refreshing -> Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) {
                                    LoadingIndicator(Modifier.size(56.dp))
                                }
                                mine.isNotEmpty() -> Message(R.drawable.ic_check, "No matches", "No chapter fits what you are looking for.")
                                else -> Message(R.drawable.ic_menu_book, "No chapters", "The source lists none for this title.")
                            }
                        }
                    }
                    itemsIndexed(chapters, key = { _, c -> c.id }, contentType = { _, _ -> "chapter" }) { i, chapter ->
                        ChapterRow(chapter, i, chapters.size, state.queue[chapter.id], vm) { read(chapter.id, state.manga.seed) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(ui: DetailUi, sharedKey: String, vm: DetailViewModel, read: (Long, Int?) -> Unit) {
    val manga = ui.manga
    BoxWithConstraints {
        val wide = maxWidth > 520.dp
        val cover = if (wide) 200.dp else 132.dp
        Column {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                CoverImage(
                    manga,
                    Modifier.width(cover).aspectRatio(0.7f).sharedCover(sharedKey).clip(MaterialTheme.shapes.extraLarge),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        manga.title,
                        style = if (wide) MaterialTheme.typography.displaySmallEmphasized
                        else MaterialTheme.typography.headlineSmallEmphasized,
                        maxLines = 5, overflow = TextOverflow.Ellipsis,
                    )
                    manga.author?.let {
                        Text(
                            it, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        manga.state.takeIf { it != Status.Unknown }?.let { Tag(it.label) }
                        manga.rating?.takeIf { it > 0 }?.let {
                            Tag(String.format(LocalConfiguration.current.locales[0], "%.1f", it), R.drawable.ic_star)
                        }
                        if (ui.sourceName.isNotEmpty()) Tag(ui.sourceName)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val size = ButtonDefaults.MediumContainerHeight
                Button(
                    onClick = { ui.resume?.let { read(it.id, manga.seed) } },
                    enabled = ui.resume != null,
                    shapes = ButtonDefaults.shapesFor(size),
                    contentPadding = ButtonDefaults.contentPaddingFor(size),
                    modifier = Modifier.weight(1f).heightIn(min = size),
                ) {
                    Symbol(R.drawable.ic_play_arrow, modifier = Modifier.size(ButtonDefaults.iconSizeFor(size)))
                    Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(size)))
                    val started = ui.chapters.any { it.lastReadAt > 0 }
                    Text(
                        if (started) "Continue ${ui.resume?.name.orEmpty()}" else "Start reading",
                        style = ButtonDefaults.textStyleFor(size), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                FilledTonalIconToggleButton(
                    checked = manga.inLibrary,
                    onCheckedChange = { vm.setSaved(it) },
                    shapes = IconButtonDefaults.toggleableShapes(),
                    modifier = Modifier.size(IconButtonDefaults.mediumContainerSize()),
                ) {
                    Symbol(
                        if (manga.inLibrary) R.drawable.ic_bookmark_fill else R.drawable.ic_bookmark,
                        if (manga.inLibrary) "Remove from library" else "Save to library",
                    )
                }
            }
        }
    }
}

@Composable
private fun Tag(text: String, icon: Int? = null) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = CircleShape) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) Symbol(icon, modifier = Modifier.size(14.dp))
            Text(text, style = MaterialTheme.typography.labelMediumEmphasized)
        }
    }
}

@Composable
private fun About(manga: Manga, search: (String) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val motion = MaterialTheme.motionScheme
    Column(Modifier.padding(top = 20.dp)) {
        manga.description?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClickLabel = if (expanded) "Show less" else "Show more") { expanded = !expanded }
                    .animateContentSize(motion.defaultSpatialSpec()),
            )
        }
        val genres = manga.genres
        if (genres.isNotEmpty()) {
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (if (expanded) genres else genres.take(6)).forEach { genre ->
                    SuggestionChip(onClick = { search(genre) }, label = { Text(genre) })
                }
            }
        }
    }
}

@Composable
private fun ChapterRow(chapter: Chapter, index: Int, count: Int, download: Download?, vm: DetailViewModel, onClick: () -> Unit) {
    val askNotify = rememberNotifyRequest()
    var menu by remember { mutableStateOf(false) }
    Box {
        SegmentedListItem(
            onClick = onClick,
            onLongClick = { menu = true },
            onLongClickLabel = "Chapter options",
            shapes = ListItemDefaults.segmentedShapes(index, count),
            colors = rowColors(),
            supportingContent = {
                val parts = buildList {
                    if (chapter.uploadedAt > 0) {
                        add(
                            DateUtils.getRelativeTimeSpanString(
                                chapter.uploadedAt, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS,
                            ).toString(),
                        )
                    }
                    chapter.scanlator?.let(::add)
                    if (!chapter.read && chapter.pageCount > 0) add("Page ${chapter.lastPage + 1} of ${chapter.pageCount}")
                }
                if (parts.isNotEmpty()) Text(parts.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        chapter.downloaded -> Symbol(R.drawable.ic_download_done, "Saved on this device")
                        download?.state == DownloadState.Running && download.total > 0 -> CircularWavyProgressIndicator(
                            { download.done / download.total.toFloat() }, Modifier.size(28.dp),
                        )
                        download?.state == DownloadState.Failed -> Symbol(R.drawable.ic_cloud_off, "Download failed")
                        download != null -> Symbol(R.drawable.ic_download, "Waiting to download")
                    }
                    if (chapter.read) Symbol(R.drawable.ic_check, "Read")
                }
            },
            modifier = Modifier.alpha(if (chapter.read) 0.62f else 1f),
        ) {
            Text(chapter.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(
                text = {
                    Text(if (chapter.downloaded) "Delete download" else if (download != null && download.state != DownloadState.Failed) "Cancel download" else "Download")
                },
                leadingIcon = { Symbol(if (chapter.downloaded) R.drawable.ic_delete else R.drawable.ic_download) },
                onClick = {
                    menu = false
                    when {
                        chapter.downloaded -> vm.deleteSaved(listOf(chapter))
                        download != null && download.state != DownloadState.Failed -> vm.cancel(listOf(chapter.id))
                        else -> { askNotify(); vm.download(listOf(chapter)) }
                    }
                },
            )
            DropdownMenuItem(
                text = { Text(if (chapter.read) "Mark as unread" else "Mark as read") },
                leadingIcon = { Symbol(R.drawable.ic_check) },
                onClick = { menu = false; vm.setRead(chapter, !chapter.read) },
            )
            DropdownMenuItem(
                text = { Text("Mark this and older as read") },
                leadingIcon = { Symbol(R.drawable.ic_done_all) },
                onClick = { menu = false; vm.readUpTo(chapter) },
            )
        }
    }
}

private enum class Section(val label: String) { Chapters("Chapters"), Details("Details"), Similar("Similar") }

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
