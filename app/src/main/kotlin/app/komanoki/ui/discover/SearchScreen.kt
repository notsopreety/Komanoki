package app.komanoki.ui.discover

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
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
import app.komanoki.source.SourceInfo
import app.komanoki.ui.components.MangaTile
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SourceIcon
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.coverKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

    fun search(query: String) {
        val q = query.trim()
        if (q.length < 2 || q == last) return
        last = q
        job?.cancel()
        job = viewModelScope.launch {
            val sources = withContext(Dispatchers.Default) { c.catalogs.enabled.value }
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
fun SearchScreen(initial: String, open: (Manga, String) -> Unit, back: () -> Unit) {
    val container = LocalContainer.current
    val vm = viewModel { SearchViewModel(container) }
    val hits by vm.hits.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        if (initial.isNotEmpty()) vm.search(initial) else if (vm.hits.value.isEmpty()) focus.requestFocus()
    }

    Scaffold(
        topBar = {
            Surface {
            TextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Title or author") },
                singleLine = true,
                shape = CircleShape,
                leadingIcon = {
                    IconButton(onClick = back, shapes = IconButtonDefaults.shapes()) {
                        Symbol(R.drawable.ic_arrow_back, "Back")
                    }
                },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = ""; focus.requestFocus() }, shapes = IconButtonDefaults.shapes()) {
                            Symbol(R.drawable.ic_close, "Clear")
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); vm.search(query) }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier
                    .statusBarsPadding().padding(16.dp, 8.dp).fillMaxWidth().focusRequester(focus),
            )
            }
        },
    ) { padding ->
        // Sources with results rise to the top; empty and failed ones sink.
        val ordered = remember(hits) {
            hits.sortedBy { if (!it.items.isNullOrEmpty()) 0 else if (it.items == null && it.error == null) 1 else 2 }
        }
        LazyColumn(
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
            modifier = Modifier.fillMaxSize().imePadding(),
        ) {
            // Holds the scroll position at the top while faster sources slot in above slower ones.
            item(key = "top") { Spacer(Modifier.height(1.dp)) }
            if (hits.isEmpty()) {
                item {
                    Message(
                        R.drawable.ic_search, "Search everywhere at once",
                        "Results from every enabled source appear here as they arrive.",
                    )
                }
            }
            items(ordered, key = { it.source.id }) { hit ->
                SourceResults(hit, open, Modifier.animateItem())
            }
        }
    }
}

@Composable
private fun SourceResults(hit: SourceHits, open: (Manga, String) -> Unit, modifier: Modifier) {
    androidx.compose.foundation.layout.Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SourceIcon(hit.source.id, hit.source.name, Modifier.size(32.dp))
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
