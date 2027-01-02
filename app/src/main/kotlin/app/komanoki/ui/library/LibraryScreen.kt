package app.komanoki.ui.library

import android.content.Intent
import app.komanoki.data.pinKey
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.AssistChip
import androidx.compose.foundation.horizontalScroll
import app.komanoki.data.ProgressStyle
import androidx.compose.foundation.lazy.grid.items
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.komanoki.Container
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Category
import app.komanoki.data.Download
import app.komanoki.data.Library
import app.komanoki.data.LibraryItem
import app.komanoki.data.LibrarySort
import app.komanoki.data.LibraryView
import app.komanoki.data.Manga
import app.komanoki.source.Sort
import app.komanoki.source.Status
import app.komanoki.ui.CategoriesKey
import app.komanoki.ui.Go
import app.komanoki.ui.MigrateKey
import app.komanoki.ui.components.Ask
import app.komanoki.ui.components.BackButton
import app.komanoki.ui.components.ChoiceStrip
import app.komanoki.ui.components.Confirm
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Page
import app.komanoki.ui.components.SearchField
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.SubPage
import app.komanoki.ui.components.SwitchLine
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.TitleGrid
import app.komanoki.ui.components.TitleTile
import app.komanoki.ui.components.Tool
import app.komanoki.ui.coverKey
import app.komanoki.ui.theme.LocalSettings
import app.komanoki.work.Batch
import eu.kanade.tachiyomi.source.Source
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.add
import uy.kohesive.injekt.api.get

data class Shelf(val id: Long, val name: String, val items: List<LibraryItem>, val inner: List<Shelf> = emptyList())
data class LibraryUi(val shelves: List<Shelf>, val categories: List<Category>, val total: Int)

enum class Want { Any, Yes, No }

private fun ProgressStyle.of(i: LibraryItem): String? {
    if (i.total == 0 || this == ProgressStyle.None) return null
    val read = (i.total - i.unread).coerceAtLeast(0)
    return when (this) { ProgressStyle.Read -> "${read * 100 / i.total}%"; ProgressStyle.Left -> "${100 - read * 100 / i.total}% left"; ProgressStyle.ChaptersRead -> "$read read"; else -> if (i.unread == 0) "Done" else "${i.unread} left" }
}

/** Narrowing the library. Each question can be left open, wanted or unwanted. */
data class Narrow(val unread: Want = Want.Any, val started: Want = Want.Any, val finished: Want = Want.Any, val saved: Want = Want.Any, val novel: Want = Want.Any, val tracked: Want = Want.Any, val scored: Want = Want.Any) {
    val active get() = listOf(unread, started, finished, saved, novel, tracked, scored).count { it != Want.Any }
    fun fits(i: LibraryItem, isTracked: Boolean) = ok(unread, i.unread > 0) && ok(started, i.manga.lastReadAt > 0) && ok(finished, i.manga.state == Status.Completed) &&
        ok(saved, i.saved > 0) && ok(novel, i.manga.novel) && ok(tracked, isTracked) && ok(scored, i.manga.myScore > 0)
    private fun ok(w: Want, v: Boolean) = w == Want.Any || (w == Want.Yes) == v
}

class LibraryViewModel(private val c: Container) : ViewModel() {
    val find = MutableStateFlow("")
    val narrow = MutableStateFlow(Narrow())
    val selected = MutableStateFlow<Set<Long>>(emptySet())
    val refresh = MutableStateFlow<Float?>(null)
    val message = MutableStateFlow<String?>(null)
    private val seed = System.currentTimeMillis()

    private val rows = combine(c.db.manga().library(), c.db.tracks().all().map { l -> l.mapTo(HashSet()) { it.mangaId } }.distinctUntilChanged(), find, narrow, c.settings.state.map { it.librarySort to it.pinned }.distinctUntilChanged()) { all, tracked, text, n, (sort, pinned) ->
        val kept = all.filter { n.fits(it, it.manga.id in tracked) && matches(it.manga, text.trim()) }
        all.size to when (sort) {
            LibrarySort.Recent -> kept.sortedByDescending { maxOf(it.manga.lastReadAt, it.manga.addedAt) }
            LibrarySort.Updated -> kept.sortedByDescending { it.newestAt }
            LibrarySort.Unread -> kept.sortedByDescending { it.unread }
            LibrarySort.Title -> kept.sortedBy { it.manga.title.lowercase() }
            LibrarySort.Added -> kept.sortedByDescending { it.manga.addedAt }
            LibrarySort.Chapters -> kept.sortedByDescending { it.total }
            LibrarySort.Score -> kept.sortedByDescending { it.manga.myScore }
            LibrarySort.Random -> kept.shuffled(kotlin.random.Random(seed))
        }.let { l -> if (pinned.isEmpty()) l else l.sortedBy { it.manga.pinKey !in pinned } }
    }

    val ui = combine(rows, c.db.categories().observe(), c.db.categories().links()) { (total, items), categories, links ->
        val of = links.groupBy({ it.categoryId }, { it.mangaId }).mapValues { it.value.toSet() }
        val linked = links.mapTo(HashSet()) { it.mangaId }
        val visible = categories.map { it.category }.filterNot { it.hidden }
        fun shelf(cat: Category): Shelf {
            val inner = visible.filter { it.parent == cat.id }.map { x -> Shelf(x.id, x.name, items.filter { it.manga.id in of[x.id].orEmpty() }) }
            val ids = of[cat.id].orEmpty()
            return Shelf(cat.id, cat.name, items.filter { i -> i.manga.id in ids || inner.any { s -> i in s.items } }, inner)
        }
        val shelves = visible.filter { it.parent == 0L }.map(::shelf)
        val loose = items.filter { it.manga.id !in linked }
        LibraryUi(
            if (shelves.isEmpty()) listOf(Shelf(0, "All", items)) else listOf(Shelf(-1, "All", items)) + shelves + if (loose.isEmpty()) emptyList() else listOf(Shelf(0, "Not on a shelf", loose)),
            categories.map { it.category }, total,
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Plain words look at names; `author:`, `tag:` and `source:` narrow it down, a leading minus excludes. */
    private fun matches(m: Manga, text: String): Boolean = text.isEmpty() || text.split(Regex("\\s+(?=-?\\w+:)|,\\s*")).all { part ->
        val not = part.startsWith('-') && part.length > 1
        val p = if (not) part.drop(1) else part
        val value = p.substringAfter(':').trim()
        val hit = when (p.substringBefore(':', "").lowercase()) {
            "author" -> m.author?.contains(value, true) == true
            "tag", "genre" -> m.genres.any { it.contains(value, true) }
            "source" -> c.catalogs.info(m.source)?.name?.contains(value, true) == true
            "note" -> m.notes?.contains(value, true) == true
            else -> m.title.contains(p, true) || m.author?.contains(p, true) == true || m.altTitles?.contains(p, true) == true
        }
        hit != not
    }

    fun refresh(only: Set<Long>? = null) {
        if (refresh.value != null) return
        refresh.value = 0f
        viewModelScope.launch {
            try {
                val failed = c.library.refreshLibrary(only) { refresh.value = it }
                message.value = if (failed == 0) "Everything is up to date" else "$failed titles could not be checked"
            } finally {
                refresh.value = null
            }
        }
    }

    fun toggle(id: Long) = selected.update { if (id in it) it - id else it + id }

    fun forSelected(block: suspend Container.(Long) -> Unit) {
        val ids = selected.value
        selected.value = emptySet()
        c.scope.launch { ids.forEach { c.block(it) } }
    }

    fun shelve(ids: Collection<Long>, add: Set<Long>, remove: Set<Long>) = viewModelScope.launch {
        val dao = c.db.categories()
        ids.forEach { id -> dao.set(id, dao.of(id) - remove + add) }
        selected.value = emptySet()
    }
}

@Composable
fun LibraryScreen(go: Go) {
    val c = LocalContainer.current
    val vm = viewModel { LibraryViewModel(c) }
    val state by vm.ui.collectAsStateWithLifecycle()
    val progress by vm.refresh.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val find by vm.find.collectAsStateWithLifecycle()
    val narrow by vm.narrow.collectAsStateWithLifecycle()
    val s = LocalSettings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) { message?.let { snackbar.showSnackbar(it); vm.message.value = null } }
    var searching by rememberSaveable { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(false) }
    var shelving by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    BackHandler(selected.isNotEmpty()) { vm.selected.value = emptySet() }
    BackHandler(searching && selected.isEmpty()) { searching = false; vm.find.value = "" }
    val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val ui = state
    val pager = rememberPagerState { ui?.shelves?.size ?: 1 }
    val shelf = ui?.shelves?.getOrNull(pager.currentPage)

    Page(
        Modifier.nestedScroll(scroll.nestedScrollConnection), snackbar = snackbar,
        topBar = {
            Column {
                when {
                    selected.isNotEmpty() -> TopAppBar(
                        title = { Text("${selected.size} selected") },
                        navigationIcon = { Tool(R.drawable.ic_close, "Clear selection") { vm.selected.value = emptySet() } },
                        actions = {
                            val picked = ui?.shelves?.firstOrNull()?.items.orEmpty().map { it.manga }.filter { it.id in selected }
                            val allPinned = picked.isNotEmpty() && picked.all { it.pinKey in s.pinned }
                            Tool(R.drawable.ic_push_pin, if (allPinned) "Unpin" else "Pin to the top") {
                                val keys = picked.map { it.pinKey }.toSet()
                                c.settings.update { copy(pinned = if (allPinned) pinned - keys else pinned + keys) }
                                vm.selected.value = emptySet()
                            }
                            Tool(R.drawable.ic_share, "Share") {
                                val text = picked.joinToString("\n") { m -> listOfNotNull(m.title, m.publicUrl).joinToString("\n") }
                                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
                                vm.selected.value = emptySet()
                            }
                            Tool(R.drawable.ic_select_all, "Select all") { shelf?.let { vm.selected.value = selected + it.items.map { i -> i.manga.id } } }
                            Tool(R.drawable.ic_flip_to_back, "Invert") { shelf?.let { x -> vm.selected.value = x.items.map { it.manga.id }.toSet() - selected } }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    )
                    searching -> Box(Modifier.statusBarsPadding().padding(16.dp, 8.dp)) {
                        SearchField(find, { vm.find.value = it }, "Title, tag:action, -source:name", lead = { BackButton { searching = false; vm.find.value = "" } })
                    }
                    else -> TopAppBar(
                        title = { Text("Library", style = MaterialTheme.typography.headlineMediumEmphasized, fontWeight = FontWeight.ExtraBold) }, scrollBehavior = scroll,
                        actions = {
                            Tool(R.drawable.ic_search, "Search library") { searching = true }
                            Tool(R.drawable.ic_bolt, "Random title") { shelf?.items?.randomOrNull()?.let { go.open(it.manga, "library") } }
                            BadgedBox({ if (narrow.active > 0) Badge { Text("${narrow.active}") } }) { Tool(R.drawable.ic_tune, "Sort, filter and view") { sheet = true } }
                        },
                    )
                }
                if (ui != null && ui.shelves.size > 1 && s.showCategoryTabs) {
                    PrimaryScrollableTabRow(pager.currentPage.coerceAtMost(ui.shelves.lastIndex), edgePadding = 8.dp, divider = {}) {
                        ui.shelves.forEachIndexed { i, x ->
                            Tab(i == pager.currentPage, { scope.launch { pager.animateScrollToPage(i) } }, text = { Text("${x.name}  ${x.items.size}", maxLines = 1) })
                        }
                    }
                }
                AnimatedVisibility(progress != null) { LinearWavyProgressIndicator({ progress ?: 1f }, Modifier.fillMaxWidth().padding(16.dp, 4.dp)) }
            }
        },
    ) { padding ->
        when {
            ui == null -> Loading(Modifier.padding(padding))
            ui.total == 0 -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                Message(R.drawable.ic_collections_bookmark, "Nothing saved yet", "Find something on Home or in Browse and save it. It will wait for you here.")
            }
            else -> Box(Modifier.fillMaxSize()) {
                HorizontalPager(pager, key = { ui.shelves.getOrNull(it)?.id ?: it }) { i ->
                    ui.shelves.getOrNull(i)?.let { x -> ShelfPage(x, padding, selected, progress != null, vm, go) }
                }
                AnimatedVisibility(selected.isNotEmpty(), Modifier.align(Alignment.BottomCenter), slideInVertically { it } + fadeIn(), slideOutVertically { it } + fadeOut()) {
                    HorizontalFloatingToolbar(true, Modifier.padding(bottom = padding.calculateBottomPadding() + 8.dp), colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors()) {
                        Tool(R.drawable.ic_label, "Put on shelves") { shelving = true }
                        Tool(R.drawable.ic_done_all, "Mark read") { vm.forSelected { id -> db.chapters().setReadAll(db.chapters().list(id).map { it.id }, true) } }
                        Tool(R.drawable.ic_download, "Download unread") { vm.forSelected { id -> downloads.add(Batch.Unread.pick(db.chapters().list(id))) } }
                        Tool(R.drawable.ic_refresh, "Check for new chapters") { val ids = selected; vm.selected.value = emptySet(); vm.refresh(ids) }
                        Tool(R.drawable.ic_swap_horiz, "Move to another source") { val ids = selected.toList(); vm.selected.value = emptySet(); go.to(MigrateKey(ids)) }
                        Tool(R.drawable.ic_delete, "Remove") { removing = true }
                    }
                }
            }
        }
    }
    if (sheet) ViewSheet(vm, narrow) { sheet = false }
    if (shelving && ui != null) ShelfDialog(ui.categories, selected, { shelving = false }, { go.to(CategoriesKey) }) { add, remove -> vm.shelve(selected, add, remove) }
    if (removing) RemoveDialog(selected.size, { removing = false }) { files -> vm.forSelected { id -> db.manga().setInLibrary(id, false, 0); if (files) downloads.deleteTitle(id) } }
}

@Composable
private fun ShelfPage(shelf: Shelf, padding: PaddingValues, selected: Set<Long>, busy: Boolean, vm: LibraryViewModel, go: Go) {
    val s = LocalSettings.current
    val c = LocalContainer.current
    var inner by rememberSaveable(shelf.id) { mutableStateOf<Long?>(null) }
    val items = shelf.inner.firstOrNull { it.id == inner }?.items ?: shelf.items
    val pull = rememberPullToRefreshState()
    PullToRefreshBox(
        busy, { vm.refresh(if (shelf.id <= 0) null else shelf.items.map { it.manga.id }.toSet()) }, state = pull,
        indicator = { PullToRefreshDefaults.LoadingIndicator(pull, busy, Modifier.align(Alignment.TopCenter).padding(top = padding.calculateTopPadding())) },
    ) {
        TitleGrid(rememberLazyGridState(), PaddingValues(16.dp, padding.calculateTopPadding() + 8.dp, 16.dp, padding.calculateBottomPadding() + 96.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "quick") {
                val n by vm.narrow.collectAsStateWithLifecycle()
                fun flip(w: Want) = if (w == Want.Yes) Want.Any else Want.Yes
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    FilterChip(n.unread == Want.Yes, { vm.narrow.value = n.copy(unread = flip(n.unread)) }, { Text("Unread") })
                    FilterChip(n.started == Want.Yes, { vm.narrow.value = n.copy(started = flip(n.started)) }, { Text("Started") })
                    FilterChip(n.saved == Want.Yes, { vm.narrow.value = n.copy(saved = flip(n.saved)) }, { Text("On this device") })
                    FilterChip(n.finished == Want.Yes, { vm.narrow.value = n.copy(finished = flip(n.finished)) }, { Text("Completed") })
                    if (n.active > 0) AssistChip({ vm.narrow.value = Narrow() }, { Text("Clear") }, leadingIcon = { Symbol(R.drawable.ic_close, modifier = Modifier.size(18.dp)) })
                }
            }
            if (shelf.inner.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "inner") {
                ChoiceStrip(listOf<Long?>(null) + shelf.inner.map { it.id }, inner, { inner = it }, { id -> shelf.inner.firstOrNull { it.id == id }?.name ?: "All" })
            }
            items(items, key = { it.manga.id }, contentType = { "tile" }) { item ->
                val m = item.manga
                val badge = listOfNotNull(
                    "★".takeIf { m.pinKey in s.pinned },
                    s.progress.of(item),
                    if (m.newChapters > 0) "${m.newChapters} new" else if (s.badgeUnread && item.unread > 0) (if (item.unread > 999) "999+" else "${item.unread}") else null,
                    if (s.badgeSaved && item.saved > 0) "↓${item.saved}" else null,
                ).joinToString(" ").ifEmpty { null }
                TitleTile(
                    m, { if (selected.isEmpty()) go.open(m, "library") else vm.toggle(m.id) }, Modifier.animateItem(), coverKey("library", m.id), badge,
                    if (s.badgeSource) c.catalogs.info(m.source)?.name else null, m.id in selected, { vm.toggle(m.id) },
                )
            }
            if (items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "none") { Message(R.drawable.ic_check, "Nothing here", "No title fits this shelf and filter.") }
        }
    }
}

@Composable
private fun ViewSheet(vm: LibraryViewModel, narrow: Narrow, close: () -> Unit) {
    val c = LocalContainer.current
    val s = LocalSettings.current
    ModalBottomSheet(close) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            SectionTitle("Show")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                @Composable fun chip(name: String, now: Want, set: (Want) -> Unit) = FilterChip(
                    now != Want.Any, { set(Want.entries[(now.ordinal + 1) % 3]) }, { Text(name) },
                    leadingIcon = when (now) { Want.Yes -> ({ Symbol(R.drawable.ic_check, "Only", Modifier.size(18.dp)) }); Want.No -> ({ Symbol(R.drawable.ic_close, "Without", Modifier.size(18.dp)) }); else -> null },
                )
                chip("Unread", narrow.unread) { vm.narrow.value = narrow.copy(unread = it) }
                chip("Started", narrow.started) { vm.narrow.value = narrow.copy(started = it) }
                chip("Completed", narrow.finished) { vm.narrow.value = narrow.copy(finished = it) }
                chip("Saved", narrow.saved) { vm.narrow.value = narrow.copy(saved = it) }
                chip("Novels", narrow.novel) { vm.narrow.value = narrow.copy(novel = it) }
                chip("Scored", narrow.scored) { vm.narrow.value = narrow.copy(scored = it) }
                chip("Tracked", narrow.tracked) { vm.narrow.value = narrow.copy(tracked = it) }
            }
            SectionTitle("Sort by")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LibrarySort.entries.forEach { by -> FilterChip(by == s.librarySort, { c.settings.update { copy(librarySort = by) } }, { Text(by.label) }) }
            }
            SectionTitle("View")
            ChoiceStrip(LibraryView.entries, s.libraryView, { c.settings.update { copy(libraryView = it) } }, { it.label })
            if (s.libraryView != LibraryView.List) {
                Text(if (s.columns == 0) "Tiles per row: as many as fit" else "Tiles per row: ${s.columns}", Modifier.padding(start = 8.dp, top = 16.dp))
                Slider(s.columns.toFloat(), { v -> c.settings.update { copy(columns = v.roundToInt()) } }, Modifier.semantics { contentDescription = "Tiles per row" }, valueRange = 0f..8f, steps = 7)
            }
            SectionTitle("Progress on the covers")
            ChoiceStrip(ProgressStyle.entries, s.progress, { c.settings.update { copy(progress = it) } }, { it.label })
            SectionTitle("On the covers")
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                SwitchLine("Unread chapters", s.badgeUnread, 0, 4) { c.settings.update { copy(badgeUnread = it) } }
                SwitchLine("Saved chapters", s.badgeSaved, 1, 4) { c.settings.update { copy(badgeSaved = it) } }
                SwitchLine("Source", s.badgeSource, 2, 4) { c.settings.update { copy(badgeSource = it) } }
                SwitchLine("Shelf tabs", s.showCategoryTabs, 3, 4) { c.settings.update { copy(showCategoryTabs = it) } }
            }
        }
    }
}

/** Shelves for one or many titles. With several, a shelf only some are on starts as "leave as is". */
@Composable
fun ShelfDialog(categories: List<Category>, ids: Collection<Long>, close: () -> Unit, manage: () -> Unit, save: (add: Set<Long>, remove: Set<Long>) -> Unit) {
    val c = LocalContainer.current
    val start by produceState<Map<Long, Int>?>(null, ids) { value = ids.flatMap { c.db.categories().of(it) }.groupingBy { it }.eachCount() }
    val counts = start ?: return
    var changed by remember { mutableStateOf(emptyMap<Long, Boolean>()) }
    AlertDialog(
        close, title = { Text("Shelves") },
        text = {
            if (categories.isEmpty()) Text("You have no shelves yet. Make some to group your library.")
            else LazyColumn(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                itemsIndexed(categories) { i, cat ->
                    val n = counts[cat.id] ?: 0
                    val now = changed[cat.id]?.let { if (it) ToggleableState.On else ToggleableState.Off } ?: when (n) { 0 -> ToggleableState.Off; ids.size -> ToggleableState.On; else -> ToggleableState.Indeterminate }
                    SegmentedListItem(
                        onClick = { changed = changed + (cat.id to (now != ToggleableState.On)) }, shapes = ListItemDefaults.segmentedShapes(i, categories.size),
                        trailingContent = { TriStateCheckbox(now, null) },
                    ) { Text(if (cat.parent != 0L) "    ${cat.name}" else cat.name) }
                }
            }
        },
        confirmButton = {
            if (categories.isEmpty()) Button({ close(); manage() }, shapes = ButtonDefaults.shapes()) { Text("Make shelves") }
            else Button({ close(); save(changed.filterValues { it }.keys, changed.filterValues { !it }.keys) }, shapes = ButtonDefaults.shapes()) { Text("Save") }
        },
        dismissButton = { TextButton({ close(); if (categories.isNotEmpty()) manage() }, shapes = ButtonDefaults.shapes()) { Text(if (categories.isEmpty()) "Cancel" else "Edit shelves") } },
    )
}

@Composable
private fun RemoveDialog(count: Int, close: () -> Unit, remove: (Boolean) -> Unit) {
    var files by remember { mutableStateOf(false) }
    AlertDialog(
        close, icon = { Symbol(R.drawable.ic_delete) }, title = { Text(if (count == 1) "Remove this title?" else "Remove $count titles?") },
        text = {
            Column {
                Text("Your place and history stay for when you come back.")
                Row(Modifier.padding(top = 12.dp).clickable { files = !files }, verticalAlignment = Alignment.CenterVertically) { Checkbox(files, { files = it }); Text("Delete saved chapters too") }
            }
        },
        confirmButton = { Button({ close(); remove(files) }, shapes = ButtonDefaults.shapes()) { Text("Remove") } },
        dismissButton = { TextButton(close, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
    )
}

@Composable
fun CategoriesScreen(back: () -> Unit) {
    val c = LocalContainer.current
    val list by remember { c.db.categories().observe() }.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var add by remember { mutableStateOf<Long?>(null) }
    var edit by remember { mutableStateOf<Category?>(null) }
    var remove by remember { mutableStateOf<Category?>(null) }
    val dao = c.db.categories()
    fun move(cat: Category, by: Int) = scope.launch {
        val same = dao.all().filter { it.parent == cat.parent }.toMutableList()
        val i = same.indexOfFirst { it.id == cat.id }
        val j = i + by
        if (j !in same.indices) return@launch
        same.add(j, same.removeAt(i))
        dao.update(same.mapIndexed { n, x -> x.copy(position = n) })
    }
    // Inner shelves follow the one they belong to.
    val rows = list.filter { it.category.parent == 0L }.flatMap { top -> listOf(top) + list.filter { it.category.parent == top.category.id } }
    SubPage(
        "Shelves", back,
        floating = { ExtendedFloatingActionButton(onClick = { add = 0 }, icon = { Symbol(R.drawable.ic_add, "New shelf") }, text = { Text("New shelf") }) },
    ) {
        if (rows.isEmpty()) item { Message(R.drawable.ic_label, "No shelves yet", "Shelves become tabs in your library. A title can be on several, and shelves can hold smaller ones.") }
        itemsIndexed(rows, key = { _, r -> r.category.id }) { i, r ->
            val cat = r.category
            var menu by remember { mutableStateOf(false) }
            Box(Modifier.animateItem().padding(start = if (cat.parent != 0L) 28.dp else 0.dp)) {
                Line(
                    cat.name, i, rows.size, R.drawable.ic_label,
                    listOfNotNull(if (r.titles == 1) "1 title" else "${r.titles} titles", "hidden".takeIf { cat.hidden }, "not checked for new chapters".takeIf { cat.skipUpdates }).joinToString(" · "),
                    trail = {
                        Row {
                            Tool(R.drawable.ic_keyboard_arrow_up, "Move ${cat.name} up") { move(cat, -1) }
                            Tool(R.drawable.ic_keyboard_arrow_down, "Move ${cat.name} down") { move(cat, 1) }
                            Box {
                                Tool(R.drawable.ic_more_vert, "More for ${cat.name}") { menu = true }
                                DropdownMenu(menu, { menu = false }) {
                                    @Composable fun entry(text: String, icon: Int, act: () -> Unit) = DropdownMenuItem({ Text(text) }, { menu = false; act() }, leadingIcon = { Symbol(icon) })
                                    entry("Rename", R.drawable.ic_edit) { edit = cat }
                                    if (cat.parent == 0L) entry("Add a shelf inside", R.drawable.ic_add) { add = cat.id }
                                    entry(if (cat.hidden) "Show in library" else "Hide from library", R.drawable.ic_visibility_off) { scope.launch { dao.update(listOf(cat.copy(hidden = !cat.hidden))) } }
                                    entry(if (cat.skipUpdates) "Check for new chapters" else "Skip when checking", R.drawable.ic_update) { scope.launch { dao.update(listOf(cat.copy(skipUpdates = !cat.skipUpdates))) } }
                                    entry("Delete", R.drawable.ic_delete) { remove = cat }
                                }
                            }
                        }
                    },
                ) { edit = cat }
            }
        }
    }
    add?.let { parent -> Ask("New shelf", "Name", action = "Add", close = { add = null }) { n -> scope.launch { dao.insert(Category(name = n, position = list.size, parent = parent)) } } }
    edit?.let { cat -> Ask("Rename shelf", "Name", cat.name, close = { edit = null }) { n -> scope.launch { dao.update(listOf(cat.copy(name = n))) } } }
    remove?.let { cat -> Confirm("Delete ${cat.name}?", "The titles on it stay in your library.", "Delete", R.drawable.ic_delete, { remove = null }) { scope.launch { dao.orphan(cat.id); dao.delete(cat.id) } } }
}
