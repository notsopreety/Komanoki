package app.komanoki.ui.home

import app.komanoki.ui.DiscoverKey
import androidx.core.content.edit
import android.provider.Settings
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.TextButton
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.komanoki.data.NewsItem
import app.komanoki.source.Status
import app.komanoki.ui.ArticleKey
import app.komanoki.ui.components.Pill
import app.komanoki.ui.news.NewsTile
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.togetherWith
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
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
import app.komanoki.data.News
import app.komanoki.data.ReadingItem
import app.komanoki.source.Query
import app.komanoki.source.Sort
import app.komanoki.source.SourceInfo
import app.komanoki.ui.Go
import app.komanoki.ui.NewsKey
import app.komanoki.ui.SearchKey
import app.komanoki.ui.SourcesKey
import app.komanoki.ui.UpdateKey
import app.komanoki.ui.browse.Pick
import app.komanoki.ui.components.Backdrop
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.CoverImage
import app.komanoki.ui.components.MangaTile
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Page
import app.komanoki.ui.components.SuggestionTile
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.TileCells
import app.komanoki.ui.components.sharedCover
import app.komanoki.ui.coverKey
import app.komanoki.ui.theme.LocalSettings
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.absoluteValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import uy.kohesive.injekt.api.get

enum class Feed(val label: String, val sort: Sort) { Latest("Latest", Sort.Updated), Popular("Popular", Sort.Popular) }

data class HomeUi(
    val items: List<Manga> = emptyList(),
    val hero: List<Manga> = emptyList(),
    val loading: Boolean = true,
    val more: Boolean = true,
    val failed: List<String> = emptyList(),
)

/** One stream out of every source the user reads from, so nobody has to page through sources. */
class HomeViewModel(private val c: Container) : ViewModel() {
    val ui = MutableStateFlow(HomeUi())
    val reading = c.db.manga().reading(12).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val forYou = c.insights.forYou().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val feed = MutableStateFlow(Feed.Latest)

    private var page = 0
    private var shown = ""

    private suspend fun remembered(key: String): List<Manga> = c.searches.getString(key, null)?.split(',')?.mapNotNull { it.toLongOrNull()?.let { id -> c.db.manga().get(id) } }.orEmpty()
    private fun remember(key: String, list: List<Manga>) = c.searches.edit { putString(key, list.take(30).joinToString(",") { it.id.toString() }) }

    private var job: Job? = null
    private var heroJob: Job? = null
    private var open = emptyList<SourceInfo>()

    init {
        viewModelScope.launch {
            val enabled = withContext(Dispatchers.Default) { c.catalogs.enabled }
            combine(
                c.settings.state.map { it.homeNovels to it.showAdult }.distinctUntilChanged(), enabled.map { list -> list.map { it.id } }.distinctUntilChanged(), feed,
            ) { mode, _, _ -> mode }.collectLatest { reload() }
        }
    }

    private fun sources(): List<SourceInfo> {
        val s = c.settings.state.value
        return c.catalogs.enabled.value.filter { it.novel == s.homeNovels && (s.showAdult || !it.adult) }.take(MAX)
    }

    fun reload() {
        job?.cancel()
        page = 0
        open = sources()
        val mode = "${c.settings.state.value.homeNovels}-${feed.value}"
        viewModelScope.launch {
            // What was here last time, so the page is never empty while a slow line works on the news.
            if (mode != shown) {
                shown = mode
                val sourceIds = open.mapTo(HashSet()) { it.id }
                val old = remembered("feed-$mode").filter { it.source in sourceIds }
                ui.update { it.copy(items = old, hero = remembered("hero-${c.settings.state.value.homeNovels}").filter { m -> m.source in sourceIds }) }
            }
            ui.update { it.copy(loading = false, more = open.isNotEmpty(), failed = emptyList()) }
            more()
            loadHero()
        }
    }

    fun more() {
        val now = ui.value
        if (now.loading || !now.more) return
        ui.update { it.copy(loading = true) }
        val sort = feed.value.sort
        val adult = c.settings.state.value.showAdult
        job = viewModelScope.launch {
            val turn = page + 1
            val gate = Semaphore(if (c.lowRam) 3 else 6)
            val rows = ConcurrentHashMap<Long, List<Manga>>()
            val finished = ConcurrentHashMap.newKeySet<Long>()
            val broken = ConcurrentHashMap.newKeySet<String>()
            val kept = turn == 1 && ui.value.items.isNotEmpty()
            val start = if (turn == 1) emptyList() else ui.value.items
            // Show what has arrived a few times on the way: a slow source must not hold up the fast ones.
            fun publish() {
                val woven = weave(open.mapNotNull { rows[it.id] }).filter { adult || !it.adult }
                if (start.isNotEmpty() || woven.isNotEmpty()) ui.update { it.copy(items = (start + woven).distinctBy(Manga::id)) }
            }
            coroutineScope {
                open.forEach { source ->
                    launch {
                        gate.withPermit {
                            try {
                                val listing = withTimeout(20_000) { c.library.list(source.id, Query(sort), turn, 0) }
                                rows[source.id] = listing.items
                                if (!listing.hasNext) finished += source.id
                            } catch (e: TimeoutCancellationException) {
                                broken += source.name
                                finished += source.id
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                broken += source.name
                                finished += source.id
                            }
                        }
                        // Only the first page fills in gradually; later ones must not reorder under the finger.
                        if (turn == 1 && !kept) publish()
                    }
                }
            }
            publish()
            page = turn
            if (turn == 1) remember("feed-${c.settings.state.value.homeNovels}-${feed.value}", ui.value.items)
            open = open.filterNot { it.id in finished }
            ui.update { it.copy(loading = false, more = open.isNotEmpty() && it.items.size > start.size, failed = (it.failed + broken).distinct()) }
        }
    }

    private fun loadHero() {
        heroJob?.cancel()
        heroJob = viewModelScope.launch {
            val novels = c.settings.state.value.homeNovels
            val adult = c.settings.state.value.showAdult
            val found = arrayOfNulls<List<Manga>>(4)
            fun pick() = weave(found.filterNotNull()).filter { m -> m.cover != null && (adult || !m.adult) }.distinctBy { m -> m.title.lowercase() }.take(8)
            val empty = ui.value.hero.isEmpty()
            coroutineScope {
                sources().take(4).forEachIndexed { i, source ->
                    launch {
                        found[i] = runCatching { withTimeout(15_000) { c.library.list(source.id, Query(Sort.Popular), 1, 0).items } }.getOrNull()
                        if (empty && ui.value.hero.isEmpty()) ui.update { it.copy(hero = pick()) }
                    }
                }
            }
            val fresh = pick()
            if (fresh.isNotEmpty()) {
                ui.update { it.copy(hero = fresh) }
                remember("hero-$novels", fresh)
            }
        }
    }

    /** One from each in turn. */
    private fun weave(lists: List<List<Manga>>): List<Manga> = buildList {
        for (i in 0 until (lists.maxOfOrNull { it.size } ?: 0)) lists.forEach { it.getOrNull(i)?.let(::add) }
    }

    private companion object {
        const val MAX = 12
    }
}

@Composable
fun HomeScreen(go: Go) {
    val c = LocalContainer.current
    val vm = viewModel { HomeViewModel(c) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val reading by vm.reading.collectAsStateWithLifecycle()
    val forYou by vm.forYou.collectAsStateWithLifecycle()
    val feed by vm.feed.collectAsStateWithLifecycle()
    val update by c.updater.available.collectAsStateWithLifecycle()
    val s = LocalSettings.current
    val scope = rememberCoroutineScope()
    val grid = rememberLazyGridState()
    LaunchedEffect(Unit) { runCatching { c.updater.check() } }
    LaunchedEffect(grid) {
        snapshotFlow { grid.layoutInfo.let { it.totalItemsCount - (it.visibleItemsInfo.lastOrNull()?.index ?: 0) } }
            .distinctUntilChanged().collect { if (it < 9) vm.more() }
    }
    // Endless both ways: far more pages than anyone will turn, starting in the middle.
    val hero = rememberPagerState(ENDLESS / 2) { if (ui.hero.size > 1) ENDLESS else ui.hero.size }
    val pull = rememberPullToRefreshState()

    Page(veil = { grid.firstVisibleItemIndex > 0 }) { padding ->
        Box(Modifier.fillMaxSize()) {
            // The backdrop follows the hero and scrolls away with it.
            Backdrop(
                ui.hero.turning(hero.settledPage),
                Modifier.fillMaxWidth().height(520.dp).graphicsLayer {
                    val gone = if (grid.firstVisibleItemIndex == 0) grid.firstVisibleItemScrollOffset.toFloat() else size.height
                    translationY = -gone
                    alpha = (1f - gone / size.height).coerceIn(0f, 1f)
                },
            )
            PullToRefreshBox(
                isRefreshing = false, onRefresh = vm::reload, state = pull,
                indicator = { PullToRefreshDefaults.LoadingIndicator(pull, false, Modifier.align(Alignment.TopCenter).statusBarsPadding()) },
            ) {
                LazyVerticalGrid(
                    TileCells, Modifier.fillMaxSize(), grid,
                    contentPadding = PaddingValues(16.dp, padding.calculateTopPadding(), 16.dp, padding.calculateBottomPadding() + 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    wide("bar") { TopRow(go, s.homeNovels) { novels -> c.settings.update { copy(homeNovels = novels) } } }
                    update?.let { release -> wide("update") { UpdateCard(release.version) { go.to(UpdateKey) } } }
                    if (ui.hero.isNotEmpty()) {
                        wide("hero") {
                            Hero(ui.hero, hero, open = { go.open(it, "hero") }) { manga ->
                                scope.launch { c.db.manga().setInLibrary(manga.id, true, System.currentTimeMillis()) }
                            }
                        }
                    } else if (ui.loading) wide("hero") { HeroGhost() }
                    if (reading.isNotEmpty()) {
                        wide("reading") {
                            Column {
                                Heading("Keep reading")
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(reading, key = { it.manga.id }) { item ->
                                        ReadingCard(item) {
                                            scope.launch {
                                                val chapter = c.library.resumeTarget(item.manga.id) ?: c.db.chapters().get(item.chapterId)
                                                if (chapter != null) go.read(chapter, item.manga)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (!s.homeNovels) wide("news") { NewsRow(go) }
                    wide("feed") {
                        Row(Modifier.padding(top = 16.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                            Choice(Feed.entries, feed, { vm.feed.value = it }, { it.label }, Modifier.weight(1f).widthIn(max = 420.dp))
                            FilledTonalIconButton({ go.to(DiscoverKey) }, IconButtonDefaults.shapes(), Modifier.size(48.dp)) { Symbol(R.drawable.ic_auto_awesome, "Discover") }
                            if (s.homeNovels) FilledTonalIconButton({ go.to(NewsKey) }, IconButtonDefaults.shapes(), Modifier.size(48.dp)) { Symbol(R.drawable.ic_newspaper, "News") }
                        }
                    }
                    items(ui.items, key = { it.id }, contentType = { "tile" }) { manga ->
                        MangaTile(
                            manga, { go.open(manga, "home") }, Modifier.animateItem(), sharedKey = coverKey("home", manga.id),
                            note = c.catalogs.info(manga.source)?.name,
                        )
                    }
                    if (ui.items.isEmpty() && ui.loading) items(9) { Ghost(Modifier.fillMaxWidth().aspectRatio(0.62f)) }
                    if (forYou.isNotEmpty() && !ui.more && !ui.loading) {
                        wide("foryou") {
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.weight(1f)) { Heading("You might like") }
                                    TextButton({ go.to(DiscoverKey) }, shapes = ButtonDefaults.shapes()) { Text("More") }
                                }
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(forYou, key = { it.title }) { SuggestionTile(it, { go.to(SearchKey(it.title)) }, Modifier.width(116.dp)) }
                                }
                            }
                        }
                    }
                    wide("end") {
                        when {
                            ui.loading && ui.items.isNotEmpty() -> Box(Modifier.fillMaxWidth().height(96.dp), Alignment.Center) { LoadingIndicator(Modifier.size(48.dp)) }
                            !ui.loading && ui.items.isEmpty() -> Message(
                                if (ui.failed.isEmpty()) R.drawable.ic_add else R.drawable.ic_cloud_off,
                                if (ui.failed.isEmpty()) "No ${if (s.homeNovels) "novel" else "manga"} sources yet" else "Nothing arrived",
                                if (ui.failed.isEmpty()) "Pick the sites you read from and they show up here." else "${ui.failed.joinToString()} did not answer.",
                                action = if (ui.failed.isEmpty()) "Choose sources" else "Try again",
                                onAction = { if (ui.failed.isEmpty()) go.to(SourcesKey) else vm.reload() },
                            )
                            ui.failed.isNotEmpty() -> Text(
                                "Did not answer: ${ui.failed.joinToString()}", Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) =
    item(key, { GridItemSpan(maxLineSpan) }, key) { content() }

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = 20.dp, bottom = 12.dp), style = MaterialTheme.typography.titleLargeEmphasized)

@Composable
private fun TopRow(go: Go, novels: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Image(painterResource(R.drawable.logo), null, Modifier.size(44.dp))
        Choice(listOf(false, true), novels, set, { if (it) "Novels" else "Manga" }, Modifier.weight(1f).widthIn(max = 320.dp))
        FilledTonalIconButton({ go.to(SearchKey()) }, IconButtonDefaults.shapes(), Modifier.size(48.dp)) { Symbol(R.drawable.ic_search, "Search") }
    }
}

@Composable
private fun UpdateCard(version: String, onClick: () -> Unit) = Surface(
    onClick = onClick, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth(),
) {
    Row(Modifier.padding(20.dp, 14.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Symbol(R.drawable.ic_update)
        Text("Komanoki $version is ready", Modifier.weight(1f), style = MaterialTheme.typography.titleMediumEmphasized)
        Symbol(R.drawable.ic_arrow_forward)
    }
}

/** The centre cover stands tall, its neighbours lean back. Turns by itself until touched. */
@Composable
private fun Hero(items: List<Manga>, pager: PagerState, open: (Manga) -> Unit, save: (Manga) -> Unit) {
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    val context = LocalContext.current
    val c = LocalContainer.current
    val owner = LocalLifecycleOwner.current
    val motion = MaterialTheme.motionScheme
    // Turning by itself waits while a finger rests on it, while the page is hidden, and when animations are off.
    LaunchedEffect(items.size, dragged) {
        if (dragged || items.size < 2 || Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(6_000)
                pager.animateScrollToPage(pager.currentPage + 1, animationSpec = motion.slowSpatialSpec())
            }
        }
    }
    val manga = items.turning(pager.currentPage) ?: return
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(
            pager, contentPadding = PaddingValues(horizontal = 66.dp), pageSpacing = 4.dp, beyondViewportPageCount = 1, key = { it },
            pageSize = PageSize.Fill, modifier = Modifier.fillMaxWidth().height(300.dp),
        ) { i ->
            val item = items.turning(i) ?: return@HorizontalPager
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val away = ((pager.currentPage - i) + pager.currentPageOffsetFraction)
                    val scale = 1f - 0.16f * away.absoluteValue.coerceAtMost(1f)
                    scaleX = scale
                    scaleY = scale
                    rotationZ = -away.coerceIn(-1f, 1f) * 4f
                    alpha = 1f - 0.45f * away.absoluteValue.coerceAtMost(1f)
                }.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Open") { open(item) }.semantics { contentDescription = item.title },
                Alignment.Center,
            ) {
                // With few titles one of them can be on screen twice, and only one may fly to the next page.
                val flies = if (i == pager.currentPage) Modifier.sharedCover(coverKey("hero", item.id)) else Modifier
                Box(flies.aspectRatio(0.7f).clip(MaterialTheme.shapes.extraLarge)) {
                    CoverImage(
                        item, Modifier.fillMaxSize().graphicsLayer {
                            // The picture lags behind its frame, which gives the row some depth.
                            val away = (pager.currentPage - i) + pager.currentPageOffsetFraction
                            scaleX = 1.12f
                            scaleY = 1.12f
                            translationX = away.coerceIn(-1f, 1f) * size.width * 0.05f
                        },
                    )
                }
            }
        }
        AnimatedContent(manga, label = "title", transitionSpec = { fadeIn() togetherWith fadeOut() }) { m ->
            // A steady height: what follows must not jump as titles change.
            Column(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 104.dp), Arrangement.Top, Alignment.CenterHorizontally) {
                Text(m.title, style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val site = remember(m.source) { c.catalogs.info(m.source)?.name }
                val facts = m.genres.take(3).ifEmpty { listOfNotNull(m.state.takeIf { it != Status.Unknown }?.label, (m.author ?: site)?.takeIf { it.isNotBlank() }) }
                if (facts.isNotEmpty()) Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(6.dp)) { facts.forEach { Pill(it) } }
            }
        }
        Dots(items.size, pager)
        Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Button({ open(manga) }, ButtonDefaults.shapes(), Modifier.heightIn(min = 52.dp).widthIn(min = 180.dp)) {
                Symbol(R.drawable.ic_auto_stories)
                Text("Read", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.titleMediumEmphasized)
            }
            var saved by remember(manga.id) { mutableStateOf(manga.inLibrary) }
            FilledTonalIconToggleButton(saved, { if (it) { saved = true; save(manga) } }, IconButtonDefaults.toggleableShapes(), Modifier.size(52.dp)) {
                Symbol(if (saved) R.drawable.ic_bookmark_fill else R.drawable.ic_bookmark, if (saved) "In your library" else "Save to library")
            }
        }
    }
}

private const val ENDLESS = 100_000

internal fun <T> List<T>.turning(page: Int): T? = if (isEmpty()) null else this[page.mod(size)]

/** Where in the round the hero is. The current dot stretches. */
@Composable
private fun Dots(count: Int, pager: PagerState) {
    if (count < 2) return
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.padding(top = 12.dp).clearAndSetSemantics {}, Arrangement.spacedBy(6.dp)) {
        repeat(count) { i ->
            val on = pager.currentPage.mod(count) == i
            val width by animateDpAsState(if (on) 22.dp else 7.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "dot")
            Box(Modifier.height(7.dp).width(width.coerceAtLeast(1.dp)).background(if (on) scheme.primary else scheme.outlineVariant, CircleShape))
        }
    }
}

/** The latest headlines, with their pictures. */
@Composable
private fun NewsRow(go: Go) {
    val c = LocalContainer.current
    val items by produceState(emptyList<NewsItem>()) {
        value = withContext(Dispatchers.IO) { c.news.cached() }.take(8)
        runCatching { c.news.load() }.onSuccess { value = it.take(8) }
    }
    if (items.isEmpty()) return
    Column {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("News", Modifier.weight(1f), style = MaterialTheme.typography.titleLargeEmphasized)
            TextButton({ go.to(NewsKey) }, ButtonDefaults.shapes()) { Text("All news") }
        }
        LazyRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { it.url }) { n -> NewsTile(n, Modifier.width(264.dp)) { go.to(ArticleKey(n.url)) } }
        }
    }
}

@Composable
private fun HeroGhost() = Box(Modifier.fillMaxWidth().height(420.dp), Alignment.Center) { Ghost(Modifier.height(300.dp).aspectRatio(0.7f)) }

/** A place held for something on its way. */
@Composable
fun Ghost(modifier: Modifier) {
    val pulse by rememberInfiniteTransition(label = "ghost").animateFloat(0.35f, 0.8f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
    Box(modifier.graphicsLayer { alpha = pulse }.background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(20.dp)))
}

@Composable
private fun ReadingCard(item: ReadingItem, onClick: () -> Unit) = Surface(
    onClick = onClick, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.width(280.dp),
) {
    Row(Modifier.padding(10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        CoverImage(item.manga, Modifier.width(64.dp).aspectRatio(0.7f).clip(MaterialTheme.shapes.large))
        Column(Modifier.weight(1f)) {
            Text(item.manga.title, style = MaterialTheme.typography.titleSmallEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                item.chapterName, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LinearWavyProgressIndicator({ item.progress }, Modifier.fillMaxWidth().padding(top = 8.dp), waveSpeed = 0.dp)
        }
    }
}
