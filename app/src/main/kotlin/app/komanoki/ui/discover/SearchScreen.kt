package app.komanoki.ui.discover

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.komanoki.Container
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Manga
import app.komanoki.data.friendly
import app.komanoki.source.SourceInfo
import app.komanoki.ui.Go
import app.komanoki.ui.SourceKey
import app.komanoki.ui.components.BackButton
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.MangaTile
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Page
import app.komanoki.ui.components.SearchField
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.SourceIcon
import app.komanoki.ui.components.Tool
import app.komanoki.ui.coverKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

data class SourceHits(
    val source: SourceInfo,
    val items: List<Manga>? = null,
    val error: String? = null,
)

class SearchViewModel(private val c: Container) : ViewModel() {
    val hits = MutableStateFlow<List<SourceHits>>(emptyList())
    private var job: Job? = null
    private var last = ""

    private val prefs = c.searches
    val recent = MutableStateFlow(prefs.getString("recent", null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty())

    private fun keep(list: List<String>) {
        recent.value = list
        prefs.edit { putString("recent", list.joinToString("\n")) }
    }

    fun forget(text: String) = keep(recent.value - text)

    fun search(query: String, novels: Boolean) {
        val q = query.trim()
        if (q.length < 2 || "$q$novels" == last) return
        last = "$q$novels"
        if (!c.settings.state.value.incognito) keep((listOf(q) + (recent.value - q)).take(10))
        job?.cancel()
        job = viewModelScope.launch {
            val sources = withContext(Dispatchers.Default) { c.catalogs.enabled.value.filter { it.novel == novels } }
            val showAdult = c.settings.state.value.showAdult
            hits.value = sources.map { SourceHits(it) }
            val gate = Semaphore(6)
            sources.forEach { source ->
                launch {
                    gate.withPermit {
                        val result = try {
                            val listing = withTimeout(25_000) { c.library.search(source.id, q) }
                            SourceHits(source, listing.items.filter { showAdult || !it.adult }.take(20))
                        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                            SourceHits(source, error = "Took too long to answer")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            SourceHits(source, error = e.friendly())
                        }
                        hits.update { list -> list.map { if (it.source.id == source.id) result else it } }
                    }
                }
            }
        }
    }
}

@Composable
fun SearchScreen(initial: String, go: Go) {
    val container = LocalContainer.current
    val open: (Manga, String) -> Unit = go.open
    val vm = viewModel { SearchViewModel(container) }
    val hits by vm.hits.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf(initial) }
    var novels by rememberSaveable { mutableStateOf(container.settings.state.value.homeNovels) }
    var onlyHits by rememberSaveable { mutableStateOf(false) }
    val recent by vm.recent.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        if (initial.isNotEmpty()) vm.search(initial, novels) else if (vm.hits.value.isEmpty()) focus.requestFocus()
    }

    Page(
        topBar = {
            Surface {
                Column(Modifier.statusBarsPadding().padding(16.dp, 8.dp)) {
                    SearchField(query, { query = it }, "Title or author", Modifier.focusRequester(focus), { keyboard?.hide(); vm.search(query, novels) }, { BackButton(go.back) })
                    Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Choice(listOf(false, true), novels, { novels = it; vm.search(query, it) }, { if (it) "Novels" else "Manga" }, Modifier.weight(1f))
                        FilterChip(onlyHits, { onlyHits = !onlyHits }, { Text("With results") })
                    }
                }
            }
        },
    ) { padding ->
        // Sources with results rise to the top; empty and failed ones sink.
        val ordered = remember(hits, onlyHits) {
            hits.filter { !onlyHits || !it.items.isNullOrEmpty() }.sortedBy { if (!it.items.isNullOrEmpty()) 0 else if (it.items == null && it.error == null) 1 else 2 }
        }
        LazyColumn(
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
            modifier = Modifier.fillMaxSize().imePadding(),
        ) {
            // Holds the scroll position at the top while faster sources slot in above slower ones.
            item(key = "top") { Spacer(Modifier.height(1.dp)) }
            if (hits.isEmpty() && recent.isNotEmpty()) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                        SectionTitle("Recent searches")
                        recent.forEachIndexed { i, text ->
                            Line(text, i, recent.size, R.drawable.ic_history, trail = { Tool(R.drawable.ic_close, "Forget $text") { vm.forget(text) } }) { query = text; keyboard?.hide(); vm.search(text, novels) }
                        }
                    }
                }
            } else if (hits.isEmpty()) {
                item {
                    Message(
                        R.drawable.ic_search, "Search everywhere at once",
                        "Results from every enabled source appear here as they arrive.",
                    )
                }
            }
            items(ordered, key = { it.source.id }) { hit ->
                SourceResults(hit, open, { go.to(SourceKey(hit.source.id, query.trim())) }, Modifier.animateItem())
            }
        }
    }
}

@Composable
private fun SourceResults(hit: SourceHits, open: (Manga, String) -> Unit, more: () -> Unit, modifier: Modifier) {
    androidx.compose.foundation.layout.Column(modifier) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = "Show all from ${hit.source.name}", onClick = more).padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SourceIcon(hit.source, Modifier.size(32.dp))
            Text(hit.source.name, style = MaterialTheme.typography.titleMediumEmphasized, modifier = Modifier.weight(1f))
            when {
                hit.error != null -> Text(
                    hit.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1.4f),
                )
                hit.items == null -> LoadingIndicator(Modifier.size(32.dp))
                hit.items.isEmpty() -> Text(
                    "No results", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (!hit.items.isNullOrEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(hit.items, key = { it.id }) { manga ->
                    MangaTile(
                        manga, { open(manga, "search") }, Modifier.width(116.dp),
                        sharedKey = coverKey("search", manga.id),
                    )
                }
            }
        }
    }
}
