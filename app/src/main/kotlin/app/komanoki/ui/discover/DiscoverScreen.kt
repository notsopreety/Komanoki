package app.komanoki.ui.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.komanoki.Container
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Insights
import app.komanoki.data.Suggestion
import app.komanoki.data.friendly
import app.komanoki.ui.Go
import app.komanoki.ui.SearchKey
import app.komanoki.ui.browse.Pick
import app.komanoki.ui.components.BackButton
import app.komanoki.ui.components.ChoiceStrip
import app.komanoki.ui.home.Ghost
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Page
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.SuggestionTile
import app.komanoki.ui.components.TileCells
import app.komanoki.ui.components.Tool
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar

data class ChartUi(val items: List<Suggestion> = emptyList(), val loading: Boolean = true, val end: Boolean = false, val error: String? = null)

class DiscoverViewModel(private val c: Container) : ViewModel() {
    val chart = MutableStateFlow(Insights.Chart.Now)
    val kind = MutableStateFlow(Insights.Kind.All)
    val genre = MutableStateFlow<String?>(null)
    val ui = MutableStateFlow(ChartUi())
    val forYou = c.insights.forYou().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val because = c.insights.because().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    /** Newly started titles in the genre the user reads most. */
    val fresh = MutableStateFlow<Insights.Row?>(null)
    private var page = 0
    private var job: Job? = null

    init {
        viewModelScope.launch {
            combine(chart, kind, genre) { a, b, g -> Triple(a, b, g) }.distinctUntilChanged().collect { job?.cancel(); page = 0; ui.value = ChartUi(loading = false); more() }
        }
        viewModelScope.launch {
            val genre = c.insights.topGenres().first().firstOrNull() ?: return@launch
            val list = runCatching { c.insights.chart(Insights.Chart.New, Insights.Kind.All, genre, 1) }.getOrNull().orEmpty()
            if (list.size >= 4) fresh.value = Insights.Row("Just started: $genre", list)
        }
    }

    fun more() {
        if (ui.value.loading || ui.value.end) return
        ui.value = ui.value.copy(loading = true, error = null)
        job = viewModelScope.launch {
            ui.value = try {
                val next = c.insights.chart(chart.value, kind.value, genre.value, page + 1)
                page++
                val before = ui.value.items.mapTo(HashSet()) { it.title }
                val new = next.filter { before.add(it.title) }
                ui.value.copy(items = ui.value.items + new, loading = false, end = next.isEmpty())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ui.value.copy(loading = false, error = e.friendly())
            }
        }
    }

    suspend fun dismiss(s: Suggestion) {
        c.insights.dismiss(s)
        ui.value = ui.value.copy(items = ui.value.items.filter { it.title != s.title })
        fresh.value = fresh.value?.let { it.copy(items = it.items.filter { x -> x.title != s.title }) }
    }

    suspend fun undo(s: Suggestion) = c.db.taste().dismissed().first().filter { it.title == s.title }.forEach { c.db.taste().forgive(it.name) }
}

/** Charts from AniList, and rows that follow from what the user reads. */
@Composable
fun DiscoverScreen(go: Go) {
    val c = LocalContainer.current
    val vm = viewModel { DiscoverViewModel(c) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val chart by vm.chart.collectAsStateWithLifecycle()
    val kind by vm.kind.collectAsStateWithLifecycle()
    val genre by vm.genre.collectAsStateWithLifecycle()
    val forYou by vm.forYou.collectAsStateWithLifecycle()
    val because by vm.because.collectAsStateWithLifecycle()
    val fresh by vm.fresh.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    val open: (Suggestion) -> Unit = { go.to(SearchKey(it.title)) }
    val dismiss: (Suggestion) -> Unit = { s ->
        scope.launch {
            vm.dismiss(s)
            if (snackbar.showSnackbar("${s.title} will not be suggested again", "Undo") == SnackbarResult.ActionPerformed) vm.undo(s)
        }
    }
    LaunchedEffect(grid) {
        snapshotFlow { (grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= grid.layoutInfo.totalItemsCount - 9 }.distinctUntilChanged().filter { it }.collect { vm.more() }
    }
    // A page shorter than the window never scrolls, so the next one is asked for when this one has settled.
    LaunchedEffect(ui.items.size) { if (ui.items.isNotEmpty() && !grid.canScrollForward) vm.more() }
    Page(
        Modifier.nestedScroll(scroll.nestedScrollConnection), snackbar = snackbar,
        topBar = {
            TopAppBar({ Text("Discover") }, navigationIcon = { BackButton(go.back) }, scrollBehavior = scroll, actions = {
                Tool(R.drawable.ic_filter_list, if (genre == null) "Pick a genre" else "Genre: $genre") { picking = true }
            })
        },
    ) { padding ->
        LazyVerticalGrid(
            TileCells, Modifier.fillMaxSize(), grid, PaddingValues(16.dp, padding.calculateTopPadding(), 16.dp, padding.calculateBottomPadding() + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            fun row(title: String, list: List<Suggestion>) {
                if (list.isNotEmpty()) item(title, { GridItemSpan(maxLineSpan) }, "row") {
                    Column {
                        SectionTitle(title)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(list, key = { it.title }) { SuggestionTile(it, { open(it) }, Modifier.width(116.dp).animateItem()) { dismiss(it) } }
                        }
                    }
                }
            }
            row("For you", forYou)
            because.forEach { row(it.title, it.items) }
            fresh?.let { row(it.title, it.items) }
            item("charts", { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SectionTitle(if (genre == null) "Charts" else "Charts: $genre")
                    ChoiceStrip(Insights.Chart.entries, chart, { vm.chart.value = it }, { it.label })
                    ChoiceStrip(Insights.Kind.entries, kind, { vm.kind.value = it }, { it.label })
                }
            }
            items(ui.items, key = { "c${it.title}" }, contentType = { "tile" }) { SuggestionTile(it, { open(it) }, Modifier.animateItem()) { dismiss(it) } }
            if (ui.items.isEmpty() && ui.loading) items(9) { Ghost(Modifier.fillMaxWidth().aspectRatio(0.62f)) }
            item("end", { GridItemSpan(maxLineSpan) }) {
                when {
                    ui.error != null -> Message(R.drawable.ic_cloud_off, "Nothing arrived", ui.error!!, action = "Try again", onAction = vm::more)
                    ui.loading && ui.items.isNotEmpty() -> Box(Modifier.fillMaxWidth().height(96.dp), Alignment.Center) { LoadingIndicator() }
                    !ui.loading && ui.items.isEmpty() -> Message(R.drawable.ic_search, "Nothing here", "No title fits this choice.")
                }
            }
        }
    }
    if (picking) Pick("Genre", listOf("Any") + Insights.Genres, setOf(Insights.Genres.indexOf(genre) + 1), false, { picking = false }) { vm.genre.value = Insights.Genres.getOrNull(it.first() - 1) }
}
