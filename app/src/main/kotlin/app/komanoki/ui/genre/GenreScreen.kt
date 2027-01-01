package app.komanoki.ui.genre

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.nestedscroll.nestedScroll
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
import app.komanoki.source.GenreCount
import app.komanoki.source.Query
import app.komanoki.source.SourceInfo
import app.komanoki.source.genreNamed
import app.komanoki.source.genreQuery
import app.komanoki.ui.GenreKey
import app.komanoki.ui.Go
import app.komanoki.ui.SearchKey
import app.komanoki.ui.SourceKey
import app.komanoki.ui.components.BackButton
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.MangaTile
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Page
import app.komanoki.ui.components.SearchField
import app.komanoki.ui.components.TileCells
import app.komanoki.ui.components.Tool
import app.komanoki.ui.coverKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap

data class GenreUi(
    val items: List<Manga> = emptyList(),
    val loading: Boolean = true,
    val more: Boolean = true,
    /** Sources that have no such filter. */
    val without: List<String> = emptyList(),
    val failed: List<String> = emptyList(),
    val error: String? = null,
)

/** Titles of one genre, by the sources' own filters. */
class GenreViewModel(private val c: Container, private val key: GenreKey) : ViewModel() {
    val own = MutableStateFlow(GenreUi())
    val all = MutableStateFlow(GenreUi())
    val source = MutableStateFlow<SourceInfo?>(null)
    val everywhere = MutableStateFlow(key.source == 0L)

    private class Stream(val source: SourceInfo) { var query: Query? = null; var page = 0; var seen = 0; var done = false }

    private val streams = HashMap<Boolean, List<Stream>>()
    private val jobs = HashMap<Boolean, Job>()

    init {
        viewModelScope.launch {
            source.value = withContext(Dispatchers.Default) { c.catalogs.info(key.source) }
            if (source.value == null) everywhere.value = true
            reload()
        }
    }

    fun show(wide: Boolean) {
        everywhere.value = wide
        if (streams[wide] == null) reload()
    }

    fun reload() {
        val wide = everywhere.value
        jobs[wide]?.cancel()
        val s = c.settings.state.value
        val list = if (!wide) listOfNotNull(source.value) else c.catalogs.enabled.value.filter { it.novel == (source.value?.novel ?: false) && (s.showAdult || !it.adult) }.take(24)
        streams[wide] = list.map(::Stream)
        (if (wide) all else own).value = GenreUi(loading = false)
        more()
    }

    fun again() {
        if (own.value.items.isEmpty() || everywhere.value) return reload()
        own.update { it.copy(more = true, failed = emptyList()) }
        more()
    }

    fun more() {
        val wide = everywhere.value
        val ui = if (wide) all else own
        val open = streams[wide]?.filterNot { it.done } ?: return
        if (ui.value.loading || !ui.value.more) return
        ui.update { it.copy(loading = true, error = null) }
        jobs[wide] = viewModelScope.launch {
            val adult = c.settings.state.value.showAdult
            val rows = ConcurrentHashMap<Long, List<Manga>>()
            val before = ui.value.items
            val gate = Semaphore(if (c.lowRam) 3 else 6)
            fun publish() {
                val lists = open.mapNotNull { rows[it.source.id] }
                val woven = buildList { for (i in 0 until (lists.maxOfOrNull { it.size } ?: 0)) lists.forEach { it.getOrNull(i)?.let(::add) } }
                ui.update { it.copy(items = (before + woven.filter { m -> adult || !m.adult || source.value?.adult == true }).distinctBy(Manga::id).let { l -> if (wide) l.distinctBy { m -> m.title.lowercase().filter(Char::isLetterOrDigit) } else l }) }
            }
            coroutineScope {
                open.forEach { stream ->
                    launch {
                        gate.withPermit {
                            try {
                                withTimeout(25_000) {
                                    val query = stream.query ?: withContext(Dispatchers.IO) {
                                        val known = if (stream.source.id == key.source && key.manga > 0) c.db.manga().get(key.manga)?.genreNamed(key.name) else null
                                        c.library.source(stream.source.id).genreQuery(key.name, known)
                                    }
                                    if (query == null) {
                                        stream.done = true
                                        ui.update { it.copy(without = it.without + stream.source.name) }
                                        return@withTimeout
                                    }
                                    stream.query = query
                                    val found = c.library.list(stream.source.id, query, stream.page + 1, stream.seen)
                                    stream.page++
                                    stream.seen += found.items.size
                                    if (!found.hasNext) stream.done = true
                                    rows[stream.source.id] = found.items
                                }
                            } catch (_: TimeoutCancellationException) {
                                stream.done = wide
                                ui.update { it.copy(failed = (it.failed + stream.source.name).distinct(), error = "${stream.source.name} took too long to answer") }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                stream.done = wide
                                ui.update { it.copy(failed = (it.failed + stream.source.name).distinct(), error = e.friendly()) }
                            }
                        }
                        if (before.isEmpty()) publish()
                    }
                }
            }
            publish()
            ui.update { it.copy(loading = false, more = (wide || it.error == null) && open.any { s -> !s.done } && it.items.size > before.size) }
        }
    }
}

@Composable
fun GenreScreen(key: GenreKey, go: Go) {
    val c = LocalContainer.current
    val vm = viewModel { GenreViewModel(c, key) }
    val everywhere by vm.everywhere.collectAsStateWithLifecycle()
    val source by vm.source.collectAsStateWithLifecycle()
    val ui by (if (everywhere) vm.all else vm.own).collectAsStateWithLifecycle()
    val grid = rememberLazyGridState()
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    LaunchedEffect(grid, everywhere) {
        snapshotFlow { grid.layoutInfo.let { it.totalItemsCount - (it.visibleItemsInfo.lastOrNull()?.index ?: 0) } }
            .distinctUntilChanged().collect { if (it < 10) vm.more() }
    }
    Page(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                { Text(key.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }, navigationIcon = { BackButton(go.back) }, scrollBehavior = scroll,
                actions = { if (!everywhere && source != null) Tool(R.drawable.ic_tune, "More filters") { go.to(SourceKey(key.source, genre = key.name)) } },
            )
        },
    ) { padding ->
        LazyVerticalGrid(
            TileCells, Modifier.fillMaxSize(), grid, PaddingValues(16.dp, padding.calculateTopPadding(), 16.dp, padding.calculateBottomPadding() + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item("scope", { GridItemSpan(maxLineSpan) }) {
                source?.let { s -> Choice(listOf(false, true), everywhere, vm::show, { if (it) "All sources" else s.name }, Modifier.padding(bottom = 8.dp).widthIn(max = 480.dp)) }
            }
            items(ui.items, key = { it.id }, contentType = { "tile" }) { m ->
                MangaTile(m, { go.open(m, "genre") }, Modifier.animateItem(), coverKey("genre", m.id), note = if (everywhere) c.catalogs.info(m.source)?.name else null)
            }
            item("end", { GridItemSpan(maxLineSpan) }) {
                when {
                    ui.loading -> Box(Modifier.fillMaxWidth().heightIn(min = if (ui.items.isEmpty()) 320.dp else 96.dp), Alignment.Center) { LoadingIndicator(Modifier.size(56.dp)) }
                    ui.items.isNotEmpty() -> if (everywhere) Notes(ui) else if (ui.error != null) Message(R.drawable.ic_cloud_off, "The rest did not arrive", ui.error!!, action = "Try again", onAction = vm::again)
                    !everywhere && ui.without.isNotEmpty() -> Message(
                        R.drawable.ic_filter_list, "No ${key.name} filter here", "${source?.name} cannot list titles by this genre. Your other sources may.",
                        action = "Look in all sources", onAction = { vm.show(true) },
                    )
                    ui.error != null && ui.failed.isNotEmpty() -> Message(R.drawable.ic_cloud_off, "Nothing arrived", if (everywhere) "Did not answer: ${ui.failed.joinToString()}" else ui.error!!, action = "Try again", onAction = vm::reload)
                    everywhere && ui.without.isNotEmpty() -> Message(
                        R.drawable.ic_filter_list, "No source has this genre", "None of your sources can filter by ${key.name}. Searching for the word finds titles that mention it.",
                        action = "Search for the word", onAction = { go.to(SearchKey(key.name)) },
                    )
                    else -> Message(R.drawable.ic_mood_bad, "Nothing here", "No title carries this genre.")
                }
            }
        }
    }
}

@Composable
private fun Notes(ui: GenreUi) = Column(Modifier.padding(8.dp)) {
    val lines = listOfNotNull(
        ui.without.takeIf { it.isNotEmpty() }?.let { "Without this genre: ${it.joinToString()}" }, ui.failed.takeIf { it.isNotEmpty() }?.let { "Did not answer: ${it.joinToString()}" },
    )
    lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** All genres the user's sources can filter by. */
@Composable
fun GenresScreen(go: Go) {
    val c = LocalContainer.current
    val all by c.genres.all.collectAsStateWithLifecycle()
    val loading by c.genres.loading.collectAsStateWithLifecycle()
    var find by rememberSaveable { mutableStateOf("") }
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    LaunchedEffect(Unit) { c.genres.load() }
    val shown = if (find.isBlank()) all else all.filter { it.name.contains(find.trim(), ignoreCase = true) }
    Page(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { TopAppBar({ Text("Genres") }, navigationIcon = { BackButton(go.back) }, scrollBehavior = scroll, actions = { if (loading) LoadingIndicator(Modifier.padding(end = 12.dp).size(36.dp)) }) },
    ) { padding ->
        LazyVerticalGrid(
            GridCells.Adaptive(150.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, padding.calculateTopPadding(), 16.dp, padding.calculateBottomPadding() + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("find", { GridItemSpan(maxLineSpan) }) { SearchField(find, { find = it }, "Find a genre", Modifier.padding(bottom = 6.dp)) }
            itemsIndexed(shown, key = { _, g -> g.name }) { i, g -> GenreTile(g, i, Modifier.animateItem()) { go.to(GenreKey(g.name)) } }
            if (shown.isEmpty()) item("none", { GridItemSpan(maxLineSpan) }) { Message(R.drawable.ic_search, "No such genre", "None of your sources offers it.") }
        }
    }
}

private val TileShapes = listOf(
    MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.Sunny, MaterialShapes.Flower, MaterialShapes.Pentagon, MaterialShapes.SoftBurst, MaterialShapes.Gem, MaterialShapes.Puffy,
)

@Composable
fun GenreTile(genre: GenreCount, index: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val (back, ink) = when (index % 3) {
        0 -> scheme.primaryContainer to scheme.onPrimaryContainer
        1 -> scheme.secondaryContainer to scheme.onSecondaryContainer
        else -> scheme.tertiaryContainer to scheme.onTertiaryContainer
    }
    Surface(onClick, modifier.fillMaxWidth().aspectRatio(if (LocalDensity.current.fontScale > 1.3f) 1.3f else 1.9f), shape = MaterialTheme.shapes.extraLarge, color = back, contentColor = ink) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.align(Alignment.BottomEnd).offset(18.dp, 18.dp).size(72.dp).background(ink.copy(alpha = 0.12f), TileShapes[index % TileShapes.size].toShape()))
            Column(Modifier.padding(16.dp, 12.dp)) {
                Text(genre.name, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (genre.sources > 0) Text(if (genre.sources == 1) "1 source" else "${genre.sources} sources", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
