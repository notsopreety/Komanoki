package app.komanoki.ui.browse

import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import app.komanoki.widget.pinSource
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.material3.InputChip
import androidx.compose.foundation.lazy.LazyRow
import app.komanoki.ui.theme.LocalSettings
import app.komanoki.ui.components.Ask
import app.komanoki.source.genreQuery
import app.komanoki.source.query
import app.komanoki.source.save
import app.komanoki.data.SavedSearch
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.komanoki.Container
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Manga
import app.komanoki.data.friendly
import app.komanoki.source.Filters
import app.komanoki.source.Genre
import app.komanoki.source.Query
import app.komanoki.source.Sort
import app.komanoki.source.SourceCatalog
import app.komanoki.source.SourceInfo
import app.komanoki.source.Status
import app.komanoki.ui.Go
import app.komanoki.ui.SourceSettingsKey
import app.komanoki.ui.WebKey
import app.komanoki.ui.components.BackButton
import app.komanoki.ui.components.ChoiceStrip
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Page
import app.komanoki.ui.components.SearchField
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.TitleGrid
import app.komanoki.ui.components.TitleTile
import app.komanoki.ui.components.Tool
import app.komanoki.ui.coverKey
import app.komanoki.ui.settings.Group
import eu.kanade.tachiyomi.jsplugin.source.JsSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SourceUi(
    val info: SourceInfo? = null,
    val filters: Filters = Filters(),
    val query: Query = Query(),
    val items: List<Manga> = emptyList(),
    val loading: Boolean = true,
    val hasNext: Boolean = false,
    val error: String? = null,
    /** Whether the source has settings of its own. */
    val adjustable: Boolean = false,
)

class SourceViewModel(private val c: Container, private val id: Long, text: String, genre: String) : ViewModel() {
    val ui = MutableStateFlow(SourceUi(query = Query(text = text)))
    private var page = 0
    private var job: Job? = null

    init {
        viewModelScope.launch {
            c.parserUpdates.tick()
            val info = withContext(Dispatchers.Default) { c.catalogs.info(id) }
            ui.update { it.copy(info = info) }
            if (genre.isNotEmpty()) {
                val query = withContext(Dispatchers.IO) { runCatching { c.library.source(id).genreQuery(genre) }.getOrNull() }
                // The sheet must show the very filters the query ticked.
                if (query != null) ui.update { it.copy(query = query, filters = it.filters.copy(native = query.native)) }
            }
            reload()
            val adjustable = withContext(Dispatchers.IO) { runCatching { c.library.source(id).adjustable }.getOrDefault(false) }
            ui.update { it.copy(adjustable = adjustable) }
            // Filters are optional: a source that cannot list them still browses fine.
            val filters = withContext(Dispatchers.IO) { runCatching { c.library.source(id).filters() }.getOrNull() } ?: return@launch
            ui.update { it.copy(filters = if (it.query.native != null) filters.copy(native = it.query.native) else filters) }
            val sort = ui.value.query.sort
            if (filters.sorts.isNotEmpty() && sort !in filters.sorts) apply(ui.value.query.copy(sort = filters.sorts.first()))
        }
    }

    fun apply(query: Query) {
        ui.update { it.copy(query = query) }
        reload()
    }

    /** Native filters carry their state inside, so clearing them means asking for new ones. */
    fun reset() = viewModelScope.launch {
        val filters = withContext(Dispatchers.IO) { runCatching { c.library.source(id).filters() }.getOrNull() }
        if (filters != null) ui.update { it.copy(filters = filters) }
        apply(Query(ui.value.query.sort))
    }

    fun rename(old: SavedSearch, name: String) = c.settings.update { copy(searches = searches.map { if (it == old) it.copy(name = name) else it }) }
    fun save(name: String) = c.settings.update { copy(searches = searches.filterNot { it.source == id && it.name == name } + ui.value.query.save(id, name)) }

    fun open(search: SavedSearch) = viewModelScope.launch {
        val filters = withContext(Dispatchers.IO) { runCatching { c.library.source(id).filters() }.getOrNull() } ?: ui.value.filters
        ui.update { it.copy(filters = filters) }
        apply(search.query(filters))
    }

    fun reload() {
        job?.cancel()
        page = 0
        ui.update { it.copy(items = emptyList(), hasNext = true, error = null, loading = false) }
        more()
    }

    fun more() {
        val now = ui.value
        if (now.loading || !now.hasNext) return
        ui.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            try {
                val result = c.library.list(id, now.query, page + 1, now.items.size)
                page++
                val adult = c.settings.state.value.showAdult || now.info?.adult == true
                ui.update {
                    val merged = (it.items + result.items.filter { m -> adult || !m.adult }).distinctBy(Manga::id)
                    // Some sites repeat the last page forever.
                    it.copy(items = merged, loading = false, hasNext = result.hasNext && merged.size > it.items.size)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ui.update { it.copy(loading = false, error = e.friendly()) }
            }
        }
    }
}

@Composable
fun SourceScreen(id: Long, text: String, genre: String, go: Go) {
    val c = LocalContainer.current
    val vm = viewModel(key = "source-$id") { SourceViewModel(c, id, text, genre) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    var sheet by remember { mutableStateOf(false) }
    var find by rememberSaveable { mutableStateOf(text) }
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var naming by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<SavedSearch?>(null) }
    val saved = LocalSettings.current.searches.filter { it.source == id }
    LaunchedEffect(grid) {
        snapshotFlow { grid.layoutInfo.let { it.totalItemsCount - (it.visibleItemsInfo.lastOrNull()?.index ?: 0) } }
            .distinctUntilChanged().collect { left -> if (left < 12 && vm.ui.value.error == null) vm.more() }
    }
    val filterable = ui.filters.native != null || ui.filters.genres.isNotEmpty() || ui.filters.statuses.isNotEmpty()
    Page(
        topBar = {
            Surface {
                Column(Modifier.statusBarsPadding().padding(16.dp, 8.dp)) {
                    SearchField(find, { find = it; if (it.isEmpty() && ui.query.text.isNotEmpty()) vm.apply(ui.query.copy(text = "")) }, "Search ${ui.info?.name.orEmpty()}", onSearch = { vm.apply(ui.query.copy(text = find.trim())) }, lead = { BackButton(go.back) })
                    Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                        ChoiceStrip(ui.filters.sorts, ui.query.sort, { vm.apply(ui.query.copy(sort = it, text = "", native = null)); find = "" }, { it.label }, Modifier.weight(1f))
                        if (filterable) {
                            FilledTonalIconToggleButton(ui.query.filtered, { sheet = true }, IconButtonDefaults.toggleableShapes()) { Symbol(R.drawable.ic_filter_list, "Filters") }
                        }
                        Box {
                            Tool(R.drawable.ic_more_vert, "More") { menu = true }
                            DropdownMenu(menu, { menu = false }) {
                                if (ui.query.filtered || ui.query.text.isNotEmpty()) DropdownMenuItem({ Text("Save this search") }, { menu = false; naming = true }, leadingIcon = { Symbol(R.drawable.ic_bookmark) })
                                if (saved.isNotEmpty()) DropdownMenuItem({ Text("Rename a saved search") }, { menu = false; if (saved.size == 1) renaming = saved[0] else choosing = true }, leadingIcon = { Symbol(R.drawable.ic_edit) })
                                DropdownMenuItem({ Text("Put on home screen") }, { menu = false; if (!pinSource(context, id, c.catalogs.info(id)?.name ?: "Source")) Toast.makeText(context, "Your launcher does not take icons", Toast.LENGTH_SHORT).show() }, leadingIcon = { Symbol(R.drawable.ic_home) })
                                DropdownMenuItem({ Text("Open in browser") }, { menu = false; scope.launch { siteOf(c, id)?.let { go.to(WebKey(it, id)) } } }, leadingIcon = { Symbol(R.drawable.ic_public) })
                                if (ui.adjustable) DropdownMenuItem({ Text("Source settings") }, { menu = false; go.to(SourceSettingsKey(id)) }, leadingIcon = { Symbol(R.drawable.ic_tune) })
                                DropdownMenuItem({ Text("Random title") }, { menu = false; ui.items.randomOrNull()?.let { go.open(it, "source") } }, leadingIcon = { Symbol(R.drawable.ic_bolt) })
                            }
                        }
                    }
                    if (saved.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(saved, key = { it.name }) { search ->
                            InputChip(
                                false, { find = search.text; vm.open(search) }, { Text(search.name) },
                                trailingIcon = {
                                    Box(Modifier.size(24.dp).clip(CircleShape).clickable { c.settings.update { copy(searches = searches - search) } }, Alignment.Center) { Symbol(R.drawable.ic_close, "Delete ${search.name}", Modifier.size(18.dp)) }
                                },
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        TitleGrid(grid, PaddingValues(16.dp, padding.calculateTopPadding() + 8.dp, 16.dp, padding.calculateBottomPadding() + 24.dp)) {
            // Holds the top in place: without it the grid would stay with the loading ring as titles push it down.
            item(span = { GridItemSpan(maxLineSpan) }, key = "top") { Box(Modifier.height(1.dp)) }
            items(ui.items, key = { it.id }, contentType = { "tile" }) { m ->
                TitleTile(m, { go.open(m, "source") }, sharedKey = coverKey("source", m.id), onLongClick = { scope.launch { c.db.manga().setInLibrary(m.id, !m.inLibrary, System.currentTimeMillis()) } })
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "end") {
                when {
                    ui.error != null -> Message(R.drawable.ic_cloud_off, "${ui.info?.name ?: "This source"} is not answering", ui.error!!, action = "Try again", onAction = { if (ui.items.isEmpty()) vm.reload() else vm.more() })
                    ui.loading -> Box(Modifier.fillMaxWidth().heightIn(min = if (ui.items.isEmpty()) 320.dp else 96.dp), Alignment.Center) { LoadingIndicator(Modifier.size(56.dp)) }
                    ui.items.isEmpty() -> Message(R.drawable.ic_mood_bad, "Nothing here", "No title fits. Try other words or fewer filters.", action = "Reset", onAction = { find = ""; vm.reset() })
                }
            }
        }
    }
    if (choosing) Pick("Rename which one?", saved.map { it.name }, emptySet(), false, { choosing = false }) { renaming = saved.getOrNull(it.first()) }
    renaming?.let { old -> Ask("Rename", "Name", old.name, close = { renaming = null }) { if (it.isNotBlank()) vm.rename(old, it.trim()) } }
    if (naming) Ask("Save this search", "Name", ui.query.text, close = { naming = false }) { vm.save(it.trim()) }
    if (sheet) {
        val native = ui.filters.native
        if (native != null) NativeFilterSheet(native, { sheet = false; vm.reset() }, { sheet = false }) { sheet = false; vm.apply(ui.query.copy(native = native)) }
        else FilterSheet(ui.filters, ui.query, { sheet = false; vm.apply(it) }) { sheet = false }
    }
}

suspend fun siteOf(c: Container, id: Long): String? = runCatching {
    when (val catalog = c.library.source(id)) {
        is SourceCatalog -> (catalog.source as? HttpSource)?.baseUrl ?: (catalog.source as? JsSource)?.baseUrl
        else -> catalog.webUrl(Manga(source = id, url = "", title = ""))
    }
}.getOrNull()

@Composable
fun FilterSheet(filters: Filters, query: Query, apply: (Query) -> Unit, close: () -> Unit) {
    var draft by remember { mutableStateOf(query) }
    SheetFrame(close, { apply(Query(query.sort, query.text)) }, { apply(draft) }) {
        if (filters.statuses.isNotEmpty()) {
            SectionTitle("Status")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                filters.statuses.forEach { status ->
                    val on = draft.status == status
                    FilterChip(on, { draft = draft.copy(status = if (on) null else status) }, { Text(status.label) })
                }
            }
        }
        if (filters.genres.isNotEmpty()) {
            SectionTitle(if (filters.manyGenres) "Genres" else "Genre")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                filters.genres.forEach { genre ->
                    val on = genre in draft.genres
                    FilterChip(on, {
                        draft = draft.copy(genres = when { on -> draft.genres - genre; filters.manyGenres -> draft.genres + genre; else -> setOf(genre) })
                    }, { Text(genre.title) })
                }
            }
        }
    }
}

@Composable
private fun SheetFrame(close: () -> Unit, reset: () -> Unit, apply: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), content = content)
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(reset, ButtonDefaults.shapes(), Modifier.weight(1f)) { Text("Reset") }
                Button(apply, ButtonDefaults.shapes(), Modifier.weight(1f)) { Text("Show titles") }
            }
        }
    }
}

/** Draws whatever filters a source defines. They are mutable objects, so a counter redraws them. */
@Composable
private fun NativeFilterSheet(filters: FilterList, reset: () -> Unit, close: () -> Unit, apply: () -> Unit) {
    var version by remember { mutableIntStateOf(0) }
    val changed = { version++; Unit }
    SheetFrame(close, reset, apply) { version.let { filters.forEach { NativeFilter(it, changed) } } }
}

@Suppress("UNCHECKED_CAST")
@Composable
private fun NativeFilter(filter: Filter<*>, changed: () -> Unit) {
    when (filter) {
        is Filter.Header -> Text(filter.name, Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        is Filter.Separator -> HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
        is Filter.Text -> OutlinedTextField(filter.state, { filter.state = it; changed() }, Modifier.fillMaxWidth().padding(vertical = 6.dp), label = { Text(filter.name) }, singleLine = true, shape = MaterialTheme.shapes.large)
        is Filter.Select<*> -> {
            var open by remember { mutableStateOf(false) }
            Line(filter.name, body = filter.values.getOrNull(filter.state)?.toString(), trail = { Symbol(R.drawable.ic_keyboard_arrow_down) }) { open = true }
            Box(Modifier.height(6.dp))
            if (open) Pick(filter.name, filter.values.map { it.toString() }, setOf(filter.state), false, { open = false }) { it.firstOrNull()?.let { i -> filter.state = i; changed() } }
        }
        is Filter.Sort -> {
            SectionTitle(filter.name)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                filter.values.forEachIndexed { i, value ->
                    val now = filter.state?.takeIf { it.index == i }
                    FilterChip(
                        now != null, { filter.state = Filter.Sort.Selection(i, now?.ascending?.not() ?: false); changed() }, { Text(value) },
                        trailingIcon = now?.let { { Symbol(if (it.ascending) R.drawable.ic_keyboard_arrow_up else R.drawable.ic_keyboard_arrow_down, if (it.ascending) "Rising" else "Falling", Modifier.size(18.dp)) } },
                    )
                }
            }
        }
        is Filter.CheckBox -> FilterChip(filter.state, { filter.state = !filter.state; changed() }, { Text(filter.name) })
        is Filter.TriState -> TriChip(filter, changed)
        is Filter.Group<*> -> {
            var open by rememberSaveable(filter.name) { mutableStateOf(false) }
            val inner = filter.state.filterIsInstance<Filter<*>>()
            val on = inner.count { (it is Filter.CheckBox && it.state) || (it is Filter.TriState && !it.isIgnored()) }
            Line(filter.name, body = if (on > 0) "$on chosen" else null, trail = { Symbol(if (open) R.drawable.ic_keyboard_arrow_up else R.drawable.ic_keyboard_arrow_down) }) { open = !open }
            if (open) FlowRow(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { inner.forEach { NativeFilter(it, changed) } }
            Box(Modifier.height(6.dp))
        }
    }
}

/** Off, wanted, unwanted. The icon carries the difference, not only the colour. */
@Composable
private fun TriChip(filter: Filter.TriState, changed: () -> Unit) = FilterChip(
    !filter.isIgnored(), { filter.state = (filter.state + 1) % 3; changed() }, { Text(filter.name) },
    leadingIcon = when {
        filter.isIncluded() -> ({ Symbol(R.drawable.ic_check, "Included", Modifier.size(18.dp)) })
        filter.isExcluded() -> ({ Symbol(R.drawable.ic_close, "Excluded", Modifier.size(18.dp)) })
        else -> null
    },
    colors = if (filter.isExcluded()) FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.errorContainer, selectedLabelColor = MaterialTheme.colorScheme.onErrorContainer, selectedLeadingIconColor = MaterialTheme.colorScheme.onErrorContainer) else FilterChipDefaults.filterChipColors(),
)
