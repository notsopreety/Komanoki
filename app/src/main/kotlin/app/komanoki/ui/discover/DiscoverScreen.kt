package app.komanoki.ui.discover

import app.komanoki.ui.components.TileCells
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.carousel.HorizontalCenteredHeroCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import app.komanoki.data.Feed
import app.komanoki.data.Manga
import app.komanoki.data.friendly
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.CoverImage
import app.komanoki.ui.components.MangaTile
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SourceIcon
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.coverKey
import app.komanoki.ui.library.CoverScrim
import eu.kanade.tachiyomi.source.CatalogueSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DiscoverUi(
    val sources: List<CatalogueSource> = emptyList(),
    val source: CatalogueSource? = null,
    val feed: Feed = Feed.Popular,
    val items: List<Manga> = emptyList(),
    val loading: Boolean = true,
    val hasNext: Boolean = false,
    val error: String? = null,
)

class DiscoverViewModel(private val c: Container) : ViewModel() {
    val ui = MutableStateFlow(DiscoverUi())
    private var page = 0
    private var job: Job? = null

    init {
        viewModelScope.launch {
            combine(
                c.sources.builtinSources.filter { it.isNotEmpty() },
                c.settings.state.map { it.sourceId }.distinctUntilChanged(),
            ) { all, id -> all to (all.firstOrNull { it.id == id } ?: all.first()) }
                .collectLatest { (all, source) ->
                    val changed = ui.value.source?.id != source.id
                    ui.update { it.copy(sources = all, source = source) }
                    if (changed) reload()
                }
        }
    }

    fun select(source: CatalogueSource) = c.settings.update { copy(sourceId = source.id) }

    fun select(feed: Feed) {
        if (ui.value.feed == feed) return
        ui.update { it.copy(feed = feed) }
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
                val result = c.library.feed(source.id, now.feed, page + 1)
                page++
                ui.update {
                    val merged = (it.items + result.items).distinctBy(Manga::id)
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
fun DiscoverScreen(open: (Manga, String) -> Unit, search: () -> Unit) {
    val container = LocalContainer.current
    val vm = viewModel { DiscoverViewModel(container) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val grid = rememberLazyGridState()

    LaunchedEffect(grid) {
        snapshotFlow {
            val info = grid.layoutInfo
            info.totalItemsCount - (info.visibleItemsInfo.lastOrNull()?.index ?: 0)
        }.distinctUntilChanged().collect { left -> if (left < 12 && vm.ui.value.error == null) vm.more() }
    }

    Scaffold(
        topBar = { Surface(color = MaterialTheme.colorScheme.surface) { SearchPill(search) } },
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
                SourceRow(ui.sources, ui.source) { vm.select(it) }
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "feed", contentType = "feed") {
                Choice(Feed.entries, ui.feed, vm::select, { it.label }, Modifier.padding(vertical = 4.dp))
            }
            if (ui.items.size > HERO) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "hero-${ui.source?.id}-${ui.feed}", contentType = "hero") {
                    Hero(ui.items.take(HERO)) { open(it, "hero") }
                }
            }
            val rest = if (ui.items.size > HERO) ui.items.drop(HERO) else ui.items
            items(rest, key = { it.id }, contentType = { "tile" }) { manga ->
                MangaTile(manga, { open(manga, "discover") }, sharedKey = coverKey("discover", manga.id))
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "footer") {
                Footer(ui, retry = { if (ui.items.isEmpty()) vm.reload() else vm.more() })
            }
        }
    }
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

/** Looks like the M3 search bar and opens the search screen. */
@Composable
private fun SearchPill(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.statusBarsPadding().padding(16.dp, 8.dp).fillMaxWidth().height(56.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Symbol(R.drawable.ic_search)
            Text(
                "Search every source", style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SourceRow(sources: List<CatalogueSource>, selected: CatalogueSource?, onSelect: (CatalogueSource) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        sources.forEachIndexed { i, source ->
            ToggleButton(
                checked = source.id == selected?.id,
                onCheckedChange = { onSelect(source) },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    sources.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                modifier = Modifier.heightIn(min = 52.dp),
                icon = { SourceIcon(source.id, source.name, Modifier.size(28.dp)) },
            ) { Text(source.name, maxLines = 1) }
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
