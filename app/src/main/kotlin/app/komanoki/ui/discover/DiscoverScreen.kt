package app.komanoki.ui.discover

import app.komanoki.source.Query
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalCenteredHeroCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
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
import app.komanoki.source.SourceInfo
import app.komanoki.source.Status
import app.komanoki.ui.components.ChoiceStrip
import app.komanoki.ui.components.CoverImage
import app.komanoki.ui.components.MangaTile
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.SourceIcon
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.TileCells
import app.komanoki.ui.coverKey
import app.komanoki.ui.library.CoverScrim
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DiscoverUi(
    val sources: List<SourceInfo>? = null,
    val source: SourceInfo? = null,
    val filters: Filters = Filters(),
    val query: Query = Query(),
    val items: List<Manga> = emptyList(),
    val loading: Boolean = true,
    val hasNext: Boolean = false,
    val error: String? = null,
)

class DiscoverViewModel(private val c: Container) : ViewModel() {
    val ui = MutableStateFlow(DiscoverUi())
    private var page = 0
    private var job: Job? = null
    private var filterJob: Job? = null

    init {
        viewModelScope.launch {
            // Building the source list takes a moment the first time.
            val enabled = withContext(Dispatchers.Default) { c.catalogs.enabled }
            combine(enabled, c.settings.state.map { it.sourceId }.distinctUntilChanged()) { all, id ->
                all to (all.firstOrNull { it.id == id } ?: all.firstOrNull())
            }.collectLatest { (all, source) ->
                val changed = ui.value.source?.id != source?.id
                ui.update { it.copy(sources = all, source = source) }
                if (source != null && changed) {
                    ui.update { it.copy(query = Query(), filters = Filters()) }
                    reload()
                    loadFilters(source)
                }
            }
        }
    }

    private fun loadFilters(source: SourceInfo) {
        filterJob?.cancel()
        filterJob = viewModelScope.launch {
            // Filters are optional: a source that cannot list them still browses fine.
            val filters = withContext(Dispatchers.IO) { runCatching { c.library.source(source.id).filters() }.getOrNull() } ?: return@launch
            ui.update { it.copy(filters = filters) }
            if (filters.sorts.isNotEmpty() && ui.value.query.sort !in filters.sorts) apply(Query(filters.sorts.first()))
        }
    }

    fun select(source: SourceInfo) = c.settings.update { copy(sourceId = source.id) }

    fun apply(query: Query) {
        if (ui.value.query == query) return
        ui.update { it.copy(query = query) }
        reload()
    }

    fun reload() {
        job?.cancel()
        page = 0
        ui.update { it.copy(items = emptyList(), hasNext = true, error = null, loading = false) }
        more()
    }

    fun more() {
        val now = ui.value
        val source = now.source ?: return
        if (now.loading || !now.hasNext) return
        ui.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            try {
                val result = c.library.list(source.id, now.query, page + 1, now.items.size)
                page++
                val showAdult = c.settings.state.value.showAdult
                ui.update {
                    val merged = (it.items + result.items.filter { m -> showAdult || !m.adult }).distinctBy(Manga::id)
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

private const val HERO = 7

@Composable
fun DiscoverScreen(open: (Manga, String) -> Unit, search: () -> Unit, sources: () -> Unit) {
    val container = LocalContainer.current
    val vm = viewModel { DiscoverViewModel(container) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val grid = rememberLazyGridState()
    var sheet by remember { mutableStateOf(false) }

    LaunchedEffect(grid) {
        snapshotFlow {
            val info = grid.layoutInfo
            info.totalItemsCount - (info.visibleItemsInfo.lastOrNull()?.index ?: 0)
        }.distinctUntilChanged().collect { left -> if (left < 12 && vm.ui.value.error == null) vm.more() }
    }

    Scaffold(
        topBar = { Surface(color = MaterialTheme.colorScheme.surface) { SearchPill(search, sources) } },
    ) { padding ->
        LazyVerticalGrid(
            state = grid,
            columns = TileCells,
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "sources", contentType = "sources") {
                val list = ui.sources.orEmpty()
                val current = ui.source
                if (current != null) {
                    ChoiceStrip(
                        list, current, vm::select, { it.name }, Modifier.padding(vertical = 8.dp),
                        icon = { SourceIcon(it.id, it.name, Modifier.size(28.dp)) },
                    )
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "feed", contentType = "feed") {
                if (ui.source != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChoiceStrip(
                        ui.filters.sorts, ui.query.sort, { vm.apply(ui.query.copy(sort = it)) }, { it.label },
                        Modifier.weight(1f).padding(vertical = 4.dp),
                    )
                    if (ui.filters.genres.isNotEmpty() || ui.filters.statuses.isNotEmpty()) {
                        FilledTonalIconToggleButton(ui.query.filtered, { sheet = true }, shapes = IconButtonDefaults.toggleableShapes()) {
                            Symbol(R.drawable.ic_filter_list, "Filter by genre and status")
                        }
                    }
                }
            }
            if (ui.items.size > HERO) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "hero-${ui.source?.id}-${ui.query.hashCode()}", contentType = "hero") {
                    Hero(ui.items.take(HERO)) { open(it, "hero") }
                }
            }
            val rest = if (ui.items.size > HERO) ui.items.drop(HERO) else ui.items
            items(rest, key = { it.id }, contentType = { "tile" }) { manga ->
                MangaTile(manga, { open(manga, "discover") }, sharedKey = coverKey("discover", manga.id))
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "footer") {
                if (ui.sources?.isEmpty() == true) {
                    Message(
                        R.drawable.ic_add, "No sources yet", "Pick the sites you read from. There are hundreds to choose from.",
                        action = "Choose sources", onAction = sources,
                    )
                } else {
                    Footer(ui, retry = { if (ui.items.isEmpty()) vm.reload() else vm.more() })
                }
            }
        }
    }
    if (sheet) FilterSheet(ui.filters, ui.query, { sheet = false; vm.apply(it) }) { sheet = false }
}

@Composable
private fun Footer(ui: DiscoverUi, retry: () -> Unit) {
    when {
        ui.error != null -> Message(
            R.drawable.ic_cloud_off, "${ui.source?.name ?: "This source"} is not answering", ui.error,
            action = "Try again", onAction = retry,
        )
        ui.loading -> Box(
            Modifier.fillMaxWidth().heightIn(min = if (ui.items.isEmpty()) 320.dp else 96.dp),
            contentAlignment = Alignment.Center,
        ) { LoadingIndicator(Modifier.size(56.dp)) }
        ui.items.isEmpty() -> Message(
            R.drawable.ic_mood_bad, "Nothing here", "This source returned an empty list.",
            action = "Try again", onAction = retry,
        )
    }
}

@Composable
private fun FilterSheet(filters: Filters, query: Query, apply: (Query) -> Unit, close: () -> Unit) {
    var draft by remember { mutableStateOf(query) }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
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
                                draft = draft.copy(
                                    genres = when {
                                        on -> draft.genres - genre
                                        filters.manyGenres -> draft.genres + genre
                                        else -> setOf(genre)
                                    },
                                )
                            }, { Text(genre.title) })
                        }
                    }
                }
            }
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ apply(Query(query.sort)) }, ButtonDefaults.shapes(), Modifier.weight(1f)) { Text("Reset") }
                Button({ apply(draft) }, ButtonDefaults.shapes(), Modifier.weight(1f)) { Text("Show titles") }
            }
        }
    }
}

/** Looks like the M3 search bar and opens the search screen. */
@Composable
private fun SearchPill(onClick: () -> Unit, sources: () -> Unit) {
    Row(
        Modifier.statusBarsPadding().padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.weight(1f).height(56.dp),
        ) {
            Row(
                Modifier.padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Symbol(R.drawable.ic_search)
                Text(
                    "Search your sources", style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        FilledTonalIconButton(sources, IconButtonDefaults.shapes(), Modifier.size(56.dp)) {
            Symbol(R.drawable.ic_translate, "Choose sources")
        }
    }
}

@Composable
private fun Hero(items: List<Manga>, onClick: (Manga) -> Unit) {
    HorizontalCenteredHeroCarousel(
        state = rememberCarouselState { items.size },
        itemSpacing = 8.dp,
        modifier = Modifier.fillMaxWidth().height(320.dp).padding(vertical = 8.dp),
    ) { i ->
        val manga = items.getOrNull(i) ?: return@HorizontalCenteredHeroCarousel
        Box(
            Modifier
                .fillMaxSize()
                .maskClip(MaterialTheme.shapes.extraLarge)
                .clickable { onClick(manga) },
        ) {
            CoverImage(manga, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(CoverScrim))
            Column(
                Modifier.align(Alignment.BottomStart).padding(20.dp).graphicsLayer {
                    val info = carouselItemDrawInfo
                    val open = if (info.maxSize > 0f) info.size / info.maxSize else 1f
                    alpha = ((open - 0.7f) / 0.3f).coerceIn(0f, 1f)
                },
            ) {
                Text(
                    manga.title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.headlineSmallEmphasized,
                )
                manga.author?.let {
                    Text(
                        it, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}
