package app.komanoki.ui

import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.delay
import app.komanoki.ui.theme.LocalSettings
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.BackHandler
import android.widget.Toast
import androidx.compose.ui.platform.LocalConfiguration
import app.komanoki.ui.genre.GenreScreen
import app.komanoki.ui.genre.GenresScreen
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Chapter
import app.komanoki.data.Library
import app.komanoki.data.Manga
import app.komanoki.ui.activity.ActivityScreen
import app.komanoki.ui.browse.BrowseScreen
import app.komanoki.ui.browse.ExtensionScreen
import app.komanoki.ui.browse.Pick
import app.komanoki.ui.browse.SourceScreen
import app.komanoki.ui.browse.SourceSettingsScreen
import app.komanoki.ui.browse.StoresScreen
import app.komanoki.ui.browse.WebScreen
import app.komanoki.ui.components.LocalDock
import app.komanoki.ui.components.LocalEntryScope
import app.komanoki.ui.components.LocalSharedScope
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.detail.DetailScreen
import app.komanoki.ui.detail.details
import app.komanoki.ui.detail.similar
import app.komanoki.ui.discover.SearchScreen
import app.komanoki.ui.downloads.DownloadsScreen
import app.komanoki.ui.home.HomeScreen
import app.komanoki.ui.library.CategoriesScreen
import app.komanoki.ui.library.LibraryScreen
import app.komanoki.ui.reader.ReaderScreen
import app.komanoki.ui.settings.AboutScreen
import app.komanoki.ui.settings.SettingsPage
import app.komanoki.ui.settings.SettingsScreen
import app.komanoki.ui.stats.StatsScreen
import app.komanoki.ui.sources.SourcesScreen
import app.komanoki.ui.you.UpdateScreen
import app.komanoki.ui.you.YouScreen
import app.komanoki.work.Downloads
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.add
import uy.kohesive.injekt.api.get

@Serializable data object HomeKey : NavKey
@Serializable data object LibraryKey : NavKey
@Serializable data object ActivityKey : NavKey
@Serializable data object BrowseKey : NavKey
@Serializable data object YouKey : NavKey
@Serializable data object SourcesKey : NavKey
@Serializable data object DownloadsKey : NavKey
@Serializable data object StatsKey : NavKey
@Serializable data object AboutKey : NavKey
@Serializable data object SettingsKey : NavKey
@Serializable data object CategoriesKey : NavKey
@Serializable data object UpdateKey : NavKey
@Serializable data object StoresKey : NavKey
@Serializable data object NewsKey : NavKey
@Serializable data object TrackersKey : NavKey
@Serializable data object DuplicatesKey : NavKey
@Serializable data object TrackedKey : NavKey
@Serializable data object ChangesKey : NavKey
@Serializable data class SettingsPageKey(val page: String) : NavKey
@Serializable data class SourceKey(val id: Long, val query: String = "", val genre: String = "") : NavKey
/** [source] and [manga] say where the genre was tapped; 0 looks in every source. */
@Serializable data class GenreKey(val name: String, val source: Long = 0, val manga: Long = 0) : NavKey
@Serializable data object GenresKey : NavKey
@Serializable data object DiscoverKey : NavKey
@Serializable data object MarksKey : NavKey
@Serializable data object WrapKey : NavKey
@Serializable data object ServersKey : NavKey
@Serializable data class ServerKey(val id: String) : NavKey
@Serializable data class ArticleKey(val url: String) : NavKey
@Serializable data class SourceSettingsKey(val id: Long) : NavKey
@Serializable data class ExtensionKey(val pkg: String) : NavKey
@Serializable data class MigrateKey(val ids: List<Long>) : NavKey
@Serializable data class SearchKey(val query: String = "") : NavKey
@Serializable data class WebKey(val url: String, val source: Long = 0) : NavKey

/** [origin] says which tile the cover flies from, and keeps keys unique between tabs. */
@Serializable data class DetailKey(val id: Long, val tab: String, val origin: String) : NavKey
@Serializable data class ReaderKey(val chapterId: Long, val seed: Int?, val page: Int = -1) : NavKey
@Serializable data class NovelKey(val chapterId: Long, val seed: Int?, val block: Int = -1) : NavKey

/** Where a notification or another app leads. */
sealed interface Link {
    data object Downloads : Link
    data object Updates : Link
    data class Title(val id: Long) : Link
    data class Search(val text: String) : Link
    data class AddStore(val url: String) : Link
    /** A page of some website that may be a title. */
    data class Web(val url: String) : Link
    data object Resume : Link
    data class Source(val id: Long) : Link
}

private enum class Tab(val key: NavKey, val label: String, @DrawableRes val icon: Int, @DrawableRes val active: Int) {
    Home(HomeKey, "Home", R.drawable.ic_home, R.drawable.ic_home_fill),
    Library(LibraryKey, "Library", R.drawable.ic_collections_bookmark, R.drawable.ic_collections_bookmark_fill),
    Activity(ActivityKey, "Activity", R.drawable.ic_history, R.drawable.ic_history_fill),
    Browse(BrowseKey, "Browse", R.drawable.ic_explore, R.drawable.ic_explore_fill),
    Discover(DiscoverKey, "Discover", R.drawable.ic_auto_awesome, R.drawable.ic_auto_awesome),
    Marks(MarksKey, "Bookmarks", R.drawable.ic_bookmark, R.drawable.ic_bookmark_fill),
    Downloads(DownloadsKey, "Downloads", R.drawable.ic_download, R.drawable.ic_download_done),
    You(YouKey, "You", R.drawable.ic_person, R.drawable.ic_person_fill),
}

/** What can sit in the dock besides Home and You: name, label and icon. */
val DockPlaces: List<Triple<String, String, Int>> get() = Tab.entries.filter { it != Tab.Home && it != Tab.You }.map { Triple(it.name, it.label, it.icon) }

/** Home first, You last, and at most three of the user's choice between them: more would not fit a small phone. */
private fun places(names: List<String>): List<Tab> = listOf(Tab.Home) + names.mapNotNull { n -> Tab.entries.firstOrNull { it.name == n && it != Tab.Home && it != Tab.You } }.distinct().take(3) + Tab.You

fun coverKey(origin: String, id: Long) = "cover-$origin-$id"

/** What screens may ask for, so none of them needs to know the back stack. */
class Go(
    val to: (NavKey) -> Unit,
    val open: (Manga, String) -> Unit,
    val read: (Chapter, Manga) -> Unit,
    val back: () -> Unit,
)

@Composable
fun Shell(link: MutableStateFlow<Link?>) {
    val s = LocalSettings.current
    val shown = remember(s.tabs) { places(s.tabs) }
    var tab by rememberSaveable { mutableStateOf(shown.firstOrNull { it.name == s.startTab } ?: Tab.Home) }
    // A place taken out of the dock while it is open would leave no way back.
    LaunchedEffect(shown) { if (tab !in shown) tab = Tab.Home }
    val stacks = Tab.entries.associateWith { rememberNavBackStack(it.key) }
    val stack = stacks.getValue(tab)
    val activity = LocalActivity.current
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()

    val adaptive = currentWindowAdaptiveInfoV2()
    val directive = calculatePaneScaffoldDirective(adaptive)
    val listDetail = rememberListDetailSceneStrategy<NavKey>(directive = directive)
    val twoPane = directive.maxHorizontalPartitions > 1
    val compact = !adaptive.windowSizeClass.isWidthAtLeastBreakpoint(600)

    val reading = stack.lastOrNull().let { it is ReaderKey || it is NovelKey }
    val gos = Tab.entries.associateWith { t -> remember(t) { navigator(t, stacks.getValue(t), { key -> c.settings.state.value.readerWindow && activity != null && ReaderWindow.open(activity, key) }) { tab = Tab.Home } } }
    val entries = Tab.entries.associateWith { t -> tabEntries(t, stacks.getValue(t), gos.getValue(t)) }
    // Leaving any other tab goes back to Home first, then out of the app.
    val visible = if (tab == Tab.Home) entries.getValue(tab) else entries.getValue(Tab.Home).take(1) + entries.getValue(tab)

    val last by remember { c.db.manga().reading(1).map { it.firstOrNull() } }.collectAsStateWithLifecycle(null)
    fun resume() {
        val item = last ?: return
        scope.launch {
            val chapter = c.library.resumeTarget(item.manga.id) ?: c.db.chapters().get(item.chapterId) ?: return@launch
            gos.getValue(tab).read(chapter, item.manga)
        }
    }

    val target by link.collectAsStateWithLifecycle()
    LaunchedEffect(target, last) {
        val to = target ?: return@LaunchedEffect
        // The last title loads a moment after a start; wait for it once.
        if (to is Link.Resume && last == null) return@LaunchedEffect
        link.value = null
        val home = when (to) { is Link.AddStore, is Link.Source -> Tab.Browse; Link.Updates -> Tab.Activity; else -> Tab.Library }.let { if (it in shown) it else Tab.Home }
        tab = home
        val back = stacks.getValue(home)
        while (back.size > 1) back.removeAt(back.lastIndex)
        when (to) {
            Link.Downloads -> back.add(DownloadsKey)
            Link.Updates -> if (home != Tab.Activity) back.add(ActivityKey)
            is Link.Title -> back.add(DetailKey(to.id, home.name, "link"))
            is Link.Search -> back.add(SearchKey(to.text))
            is Link.AddStore -> { c.pendingStore.value = to.url; back.add(StoresKey) }
            is Link.Source -> back.add(SourceKey(to.id))
            Link.Resume -> resume()
            is Link.Web -> scope.launch {
                Toast.makeText(activity, "Looking for that title", Toast.LENGTH_SHORT).show()
                val m = runCatching { c.library.fromLink(to.url) }.getOrNull()
                if (m != null) back.add(DetailKey(m.id, home.name, "link")) else {
                    Toast.makeText(activity, "None of the sources knows that page", Toast.LENGTH_LONG).show()
                    back.add(SearchKey(""))
                }
            }
        }
    }

    fun choose(t: Tab) {
        // Tapping the current tab returns to its root.
        if (t == tab) while (stack.size > 1) stack.removeAt(stack.lastIndex) else tab = t
    }

    var leaving by remember { mutableStateOf(false) }
    val context = LocalContext.current
    LaunchedEffect(leaving) { if (leaving) { delay(2_500); leaving = false } }
    BackHandler(s.confirmExit && !leaving && tab == Tab.Home && stack.size == 1) {
        leaving = true
        Toast.makeText(context, "Go back once more to leave", Toast.LENGTH_SHORT).show()
    }

    val pages: @Composable () -> Unit = {
        SharedTransitionLayout {
            CompositionLocalProvider(LocalSharedScope provides if (twoPane) null else this) {
                val motion = MaterialTheme.motionScheme
                val forward = ContentTransform(
                    fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), 0.94f), fadeOut(motion.fastEffectsSpec()),
                )
                val back = ContentTransform(
                    fadeIn(motion.defaultEffectsSpec()), fadeOut(motion.fastEffectsSpec()) + scaleOut(motion.defaultSpatialSpec(), 0.94f),
                )
                NavDisplay(
                    entries = visible,
                    sceneStrategies = listOf(listDetail),
                    transitionSpec = { forward },
                    popTransitionSpec = { back },
                    predictivePopTransitionSpec = { back },
                    onBack = {
                        when {
                            stack.size > 1 -> stack.removeAt(stack.lastIndex)
                            tab != Tab.Home -> tab = Tab.Home
                            else -> activity?.finish()
                        }
                    },
                )
            }
        }
    }

    // One layout for every size: if the pages sat in two branches, unfolding a phone would build them twice at once.
    var scrolledAway by remember(tab) { mutableStateOf(false) }
    val watch = remember(tab) { object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (available.y < -6f) scrolledAway = true else if (available.y > 6f) scrolledAway = false
            return Offset.Zero
        }
    } }
    val dock = compact && stack.size == 1 && !(s.dockHides && scrolledAway)
    val canResume = last != null && s.continueButton && !s.incognito
    val motion = MaterialTheme.motionScheme
    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
            AnimatedVisibility(!compact && !reading) { Rail(shown, tab, canResume, ::choose, ::resume) }
            Box(Modifier.weight(1f).nestedScroll(watch)) {
                CompositionLocalProvider(LocalDock provides if (compact && stack.size == 1) 80.dp else 0.dp) { pages() }
            }
        }
        AnimatedVisibility(
            dock, Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(motion.defaultSpatialSpec()) { it } + fadeIn(motion.defaultEffectsSpec()),
            exit = slideOutVertically(motion.defaultSpatialSpec()) { it } + fadeOut(motion.fastEffectsSpec()),
        ) { Dock(shown, tab, canResume, ::choose, ::resume) }
    }
}

@Composable
private fun Rail(shown: List<Tab>, tab: Tab, canResume: Boolean, choose: (Tab) -> Unit, resume: () -> Unit) = WideNavigationRail(
    header = {
        if (canResume) FloatingActionButton(resume, Modifier.padding(start = 20.dp)) { Symbol(R.drawable.ic_auto_stories, "Continue reading") }
    },
) {
    shown.forEach { t ->
        WideNavigationRailItem(
            t == tab, { choose(t) }, railExpanded = false, icon = { Symbol(if (t == tab) t.active else t.icon) }, label = { Text(t.label) },
        )
    }
}

/** Five places and the way back into the story, floating over the page. */
@Composable
private fun Dock(shown: List<Tab>, tab: Tab, canResume: Boolean, choose: (Tab) -> Unit, resume: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val surface = scheme.surface
    // Five places share the width, so labels stop growing before they push one out.
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.15f))) {
        Box(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to surface.copy(alpha = 0f), 0.7f to surface.copy(alpha = 0.9f)))
                .navigationBarsPadding().padding(8.dp, 12.dp, 8.dp, 8.dp),
            Alignment.Center,
        ) {
            // The button next to the dock takes room that the smallest phones do not have to spare.
            val tight = canResume && LocalConfiguration.current.screenWidthDp < 400
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(Modifier.weight(1f, fill = false), shape = CircleShape, color = scheme.surfaceContainerHighest, shadowElevation = 6.dp) {
                    Row(Modifier.height(64.dp).padding(horizontal = 6.dp), Arrangement.spacedBy(0.dp), Alignment.CenterVertically) {
                        shown.forEach { t -> DockItem(t, t == tab, tight) { choose(t) } }
                    }
                }
                if (canResume) {
                    FloatingActionButton(resume, containerColor = scheme.tertiaryContainer, contentColor = scheme.onTertiaryContainer) {
                        Symbol(R.drawable.ic_auto_stories, "Continue reading")
                    }
                }
            }
        }
    }
}

@Composable
private fun DockItem(tab: Tab, on: Boolean, tight: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val back by animateColorAsState(if (on) scheme.primary else scheme.primary.copy(alpha = 0f), motion.fastEffectsSpec(), label = "dock")
    val ink by animateColorAsState(if (on) scheme.onPrimary else scheme.onSurfaceVariant, motion.fastEffectsSpec(), label = "ink")
    // Exact widths: five of these and the button next to them have to fit the narrowest phones.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides if (tight) 40.dp else 46.dp) { Surface(
        selected = on, onClick = onClick, shape = CircleShape, color = back, contentColor = ink,
        modifier = Modifier.height(48.dp).semantics { role = Role.Tab },
    ) {
        Row(Modifier.padding(horizontal = if (tight) 8.dp else 11.dp).widthIn(min = 24.dp), Arrangement.Center, Alignment.CenterVertically) {
            Symbol(if (on) tab.active else tab.icon, if (on && LocalSettings.current.dockLabels) null else tab.label)
            AnimatedVisibility(
                on && LocalSettings.current.dockLabels, enter = expandHorizontally(motion.fastSpatialSpec()) + fadeIn(motion.fastEffectsSpec()),
                exit = shrinkHorizontally(motion.fastSpatialSpec()) + fadeOut(motion.fastEffectsSpec()),
            ) { Text(tab.label, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLargeEmphasized, maxLines = 1, softWrap = false) }
        }
    } }
}

private fun navigator(tab: Tab, stack: NavBackStack<NavKey>, window: (NavKey) -> Boolean, home: () -> Unit) = Go(
    to = { if (!((it is ReaderKey || it is NovelKey) && window(it)) && stack.lastOrNull() != it) stack.add(it) },
    open = { manga, origin ->
        // On two panes a new selection replaces the open one instead of stacking. Similar titles stack.
        if (stack.lastOrNull() is DetailKey && origin != "similar") stack.removeAt(stack.lastIndex)
        stack.add(DetailKey(manga.id, tab.name, origin))
    },
    read = { chapter, manga ->
        val key = if (manga.novel) NovelKey(chapter.id, manga.seed) else ReaderKey(chapter.id, manga.seed)
        if (!window(key) && stack.lastOrNull().let { it !is ReaderKey && it !is NovelKey }) stack.add(key)
    },
    back = { if (stack.size > 1) stack.removeAt(stack.lastIndex) else home() },
)

@Composable
private fun tabEntries(tab: Tab, stack: NavBackStack<NavKey>, go: Go): List<NavEntry<NavKey>> {
    val list = ListDetailSceneStrategy.listPane(sceneKey = tab.name) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Message(R.drawable.ic_auto_stories, "Pick a title", "Its details and chapters show up here.")
        }
    }
    val detail = ListDetailSceneStrategy.detailPane(sceneKey = tab.name)
    return rememberDecoratedNavEntries(
        backStack = stack,
        entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()),
        entryProvider = entryProvider {
            entry<HomeKey>(metadata = list) { Scoped { HomeScreen(go) } }
            entry<LibraryKey>(metadata = list) { Scoped { LibraryScreen(go) } }
            entry<ActivityKey>(metadata = list) { Scoped { ActivityScreen(go) } }
            entry<BrowseKey>(metadata = list) { Scoped { BrowseScreen(go) } }
            entry<YouKey> { Scoped { YouScreen(go) } }
            entry<SourceKey>(metadata = list) { key -> Scoped { SourceScreen(key.id, key.query, key.genre, go) } }
            entry<SearchKey>(metadata = list) { key -> Scoped { SearchScreen(key.query, go) } }
            entry<GenreKey>(metadata = list) { key -> Scoped { GenreScreen(key, go) } }
            entry<GenresKey>(metadata = list) { Scoped { GenresScreen(go) } }
            entry<DownloadsKey>(metadata = list) { Scoped { DownloadsScreen(go) } }
            entry<SourcesKey> { SourcesScreen(go) }
            entry<StatsKey> { StatsScreen(go) }
            entry<AboutKey> { AboutScreen(go) }
            entry<SettingsKey> { SettingsScreen(go) }
            entry<SettingsPageKey> { key -> SettingsPage(key.page, go) }
            entry<CategoriesKey> { CategoriesScreen(go.back) }
            entry<UpdateKey> { UpdateScreen(go.back) }
            entry<StoresKey> { StoresScreen(go.back) }
            entry<ExtensionKey> { key -> ExtensionScreen(key.pkg, go) }
            entry<SourceSettingsKey> { key -> SourceSettingsScreen(key.id, go) }
            entry<WebKey> { key -> WebScreen(key.url, key.source, go.back) }
            entry<DetailKey>(metadata = detail) { key -> Scoped { DetailScreen(key.id, coverKey(key.origin, key.id), go) } }
            entry<ReaderKey> { key -> ReaderScreen(key.chapterId, key.seed, key.page, go) }
            more(go)
        },
    )
}

@Composable
private fun Scoped(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalEntryScope provides LocalNavAnimatedContentScope.current, content = content)
