package app.komanoki.ui.library

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.carousel.CarouselItemScope
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.komanoki.Container
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Library
import app.komanoki.data.LibraryItem
import app.komanoki.data.LibrarySort
import app.komanoki.data.Manga
import app.komanoki.data.ReadingItem
import app.komanoki.data.Suggestion
import app.komanoki.source.Sort
import app.komanoki.source.Status
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.CoverImage
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.MangaTile
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.SuggestionTile
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.TileCells
import app.komanoki.ui.coverKey
import app.komanoki.ui.theme.LocalSettings
import app.komanoki.work.Downloads
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LibraryUi(val items: List<LibraryItem>, val reading: List<ReadingItem>, val forYou: List<Suggestion>)

class LibraryViewModel(private val c: Container) : ViewModel() {
    val ui = combine(c.db.manga().library(), c.db.manga().reading(10), c.insights.forYou(), ::LibraryUi)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val waiting = c.downloads.queue.map { it.size }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    fun sort(by: LibrarySort) = c.settings.update { copy(librarySort = by) }

    /** Null when idle, else the fraction of titles checked. */
    val refresh = MutableStateFlow<Float?>(null)
    val message = MutableStateFlow<String?>(null)

    fun refresh() {
        if (refresh.value != null) return
        refresh.value = 0f
        viewModelScope.launch {
            try {
                val failed = c.library.refreshLibrary(onProgress = { refresh.value = it })
                message.value = if (failed == 0) "Everything is up to date" else "$failed titles could not be checked"
            } finally {
                refresh.value = null
            }
        }
    }

    fun resume(item: ReadingItem, read: (Long, Int?) -> Unit) = viewModelScope.launch {
        read(c.library.resumeTarget(item.manga.id)?.id ?: item.chapterId, item.manga.seed)
    }
}

private enum class Filter(val label: String) { All("All"), Unread("Unread"), Finished("Done"), Offline("Saved") }

@Composable
fun LibraryScreen(
    open: (Manga, String) -> Unit,
    read: (Long, Int?) -> Unit,
    downloads: () -> Unit,
    search: (String) -> Unit,
) {
    val container = LocalContainer.current
    val vm = viewModel { LibraryViewModel(container) }
    val state by vm.ui.collectAsStateWithLifecycle()
    val progress by vm.refresh.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.message.value = null
        }
    }
    val waiting by vm.waiting.collectAsStateWithLifecycle()
    val sort = LocalSettings.current.librarySort
    var filter by rememberSaveable { mutableStateOf(Filter.All) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column {
                LargeFlexibleTopAppBar(
                    title = { Text("Library", style = LocalTextStyle.current.copy(fontWeight = FontWeight.ExtraBold)) },
                    actions = {
                        SortMenu(sort, vm::sort)
                        IconButton(onClick = downloads, shapes = IconButtonDefaults.shapes()) {
                            BadgedBox({ if (waiting > 0) Badge { Text("$waiting") } }) { Symbol(R.drawable.ic_download, "Downloads") }
                        }
                    },
                    scrollBehavior = scroll,
                )
                AnimatedVisibility(progress != null) {
                    LinearWavyProgressIndicator(
                        progress = { progress ?: 1f },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
        },
    ) { padding ->
        val ui = state
        if (ui == null) {
            Loading(Modifier.padding(padding))
            return@Scaffold
        }
        val shown = remember(ui.items, filter, sort) {
            val kept = when (filter) {
                Filter.All -> ui.items
                Filter.Unread -> ui.items.filter { it.unread > 0 }
                Filter.Finished -> ui.items.filter { it.manga.state == Status.Completed }
                Filter.Offline -> ui.items.filter { it.saved > 0 }
            }
            when (sort) {
                LibrarySort.Recent -> kept.sortedByDescending { maxOf(it.manga.lastReadAt, it.manga.addedAt) }
                LibrarySort.Updated -> kept.sortedByDescending { it.newestAt }
                LibrarySort.Unread -> kept.sortedByDescending { it.unread }
                LibrarySort.Title -> kept.sortedBy { it.manga.title.lowercase() }
                LibrarySort.Added -> kept.sortedByDescending { it.manga.addedAt }
            }
        }
        val pull = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = progress != null,
            onRefresh = vm::refresh,
            state = pull,
            enabled = ui.items.isNotEmpty(),
            indicator = {
                PullToRefreshDefaults.LoadingIndicator(
                    pull, progress != null, Modifier.align(Alignment.TopCenter).padding(top = padding.calculateTopPadding()),
                )
            },
        ) {
            LazyVerticalGrid(
                columns = TileCells,
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                // Keeps "Keep reading" in view when it appears above what is already on screen.
                item(span = { GridItemSpan(maxLineSpan) }, key = "top") { Spacer(Modifier.height(1.dp)) }
                if (ui.reading.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "reading", contentType = "reading") {
                        Column {
                            SectionTitle("Keep reading")
                            ReadingCarousel(ui.reading) { vm.resume(it, read) }
                        }
                    }
                }
                if (ui.items.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "filter", contentType = "filter") {
                        Choice(
                            Filter.entries, filter, { filter = it }, { it.label },
                            Modifier.padding(top = 16.dp, bottom = 8.dp),
                        )
                    }
                }
                items(shown, key = { it.manga.id }, contentType = { "tile" }) { item ->
                    MangaTile(
                        item.manga,
                        onClick = { open(item.manga, "library") },
                        sharedKey = coverKey("library", item.manga.id),
                        badge = when {
                            item.manga.newChapters > 0 -> "${item.manga.newChapters} new"
                            item.unread > 999 -> "999+"
                            item.unread > 0 -> "${item.unread}"
                            else -> null
                        },
                        modifier = Modifier.animateItem(),
                    )
                }
                if (shown.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
                        if (ui.items.isEmpty()) {
                            Message(
                                R.drawable.ic_collections_bookmark, "Nothing saved yet",
                                "Find something in Discover and save it. It will wait for you here.",
                            )
                        } else {
                            Message(R.drawable.ic_check, "No matches", "No title in your library fits this filter.")
                        }
                    }
                }
                if (ui.forYou.isNotEmpty() && filter == Filter.All) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "foryou", contentType = "foryou") {
                        Column {
                            SectionTitle("You might like")
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                lazyItems(ui.forYou, key = { it.title }) { SuggestionTile(it, { search(it.title) }, Modifier.width(116.dp)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SortMenu(selected: LibrarySort, onSelect: (LibrarySort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, shapes = IconButtonDefaults.shapes()) { Symbol(R.drawable.ic_sort, "Sort") }
        DropdownMenu(open, { open = false }) {
            LibrarySort.entries.forEach { by ->
                DropdownMenuItem(
                    text = { Text(by.label) },
                    onClick = { open = false; onSelect(by) },
                    trailingIcon = { if (by == selected) Symbol(R.drawable.ic_check, "Selected") },
                )
            }
        }
    }
}

@Composable
private fun ReadingCarousel(items: List<ReadingItem>, onClick: (ReadingItem) -> Unit) {
    HorizontalMultiBrowseCarousel(
        state = rememberCarouselState { items.size },
        preferredItemWidth = 220.dp,
        itemSpacing = 8.dp,
        modifier = Modifier.fillMaxWidth().height(220.dp),
    ) { i -> items.getOrNull(i)?.let { ReadingCard(it) { onClick(it) } } }
}

@Composable
private fun CarouselItemScope.ReadingCard(item: ReadingItem, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .maskClip(MaterialTheme.shapes.extraLarge)
            .clickable(onClickLabel = "Continue reading", onClick = onClick),
    ) {
        CoverImage(item.manga, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(CoverScrim))
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(16.dp)
                // Text only shows once the tile is wide enough to hold it.
                .graphicsLayer {
                    val info = carouselItemDrawInfo
                    val open = if (info.maxSize > 0f) info.size / info.maxSize else 1f
                    alpha = ((open - 0.7f) / 0.3f).coerceIn(0f, 1f)
                },
        ) {
            Text(
                item.manga.title, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMediumEmphasized,
            )
            Text(
                item.chapterName, color = Color.White.copy(alpha = 0.85f), maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
            )
            LinearWavyProgressIndicator(
                progress = { item.progress },
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.35f),
                waveSpeed = 0.dp,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            )
        }
    }
}

/** Keeps white text readable on any artwork. */
val CoverScrim = Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.82f))
