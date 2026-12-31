package app.komanoki.ui

import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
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
import app.komanoki.R
import app.komanoki.data.Library
import app.komanoki.data.Manga
import app.komanoki.data.Settings
import app.komanoki.ui.components.LocalEntryScope
import app.komanoki.ui.components.LocalSharedScope
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.detail.DetailScreen
import app.komanoki.ui.detail.details
import app.komanoki.ui.detail.similar
import app.komanoki.ui.discover.DiscoverScreen
import app.komanoki.ui.discover.SearchScreen
import app.komanoki.ui.downloads.DownloadsScreen
import app.komanoki.ui.history.HistoryScreen
import app.komanoki.ui.library.LibraryScreen
import app.komanoki.ui.reader.ReaderScreen
import app.komanoki.ui.settings.AboutScreen
import app.komanoki.ui.settings.SettingsScreen
import app.komanoki.ui.settings.StatsScreen
import app.komanoki.ui.sources.SourcesScreen
import app.komanoki.work.Downloads
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable

@Serializable data object LibraryKey : NavKey
@Serializable data object DiscoverKey : NavKey
@Serializable data object HistoryKey : NavKey
@Serializable data object SettingsKey : NavKey
@Serializable data object SourcesKey : NavKey
@Serializable data object DownloadsKey : NavKey
@Serializable data object StatsKey : NavKey
@Serializable data object AboutKey : NavKey
@Serializable data class SearchKey(val query: String = "") : NavKey

/** [origin] says which tile the cover flies from, and keeps keys unique between tabs. */
@Serializable data class DetailKey(val id: Long, val tab: String, val origin: String) : NavKey
@Serializable data class ReaderKey(val chapterId: Long, val seed: Int?) : NavKey

/** Where a notification leads. */
sealed interface Link {
    data object Downloads : Link
    data class Title(val id: Long) : Link
}

private enum class Tab(val key: NavKey, val label: String, @DrawableRes val icon: Int, @DrawableRes val active: Int) {
    Library(LibraryKey, "Library", R.drawable.ic_collections_bookmark, R.drawable.ic_collections_bookmark_fill),
    Discover(DiscoverKey, "Discover", R.drawable.ic_explore, R.drawable.ic_explore_fill),
    History(HistoryKey, "History", R.drawable.ic_history, R.drawable.ic_history_fill),
    Settings(SettingsKey, "Settings", R.drawable.ic_settings, R.drawable.ic_settings_fill),
}

fun coverKey(origin: String, id: Long) = "cover-$origin-$id"

@Composable
fun Shell(link: MutableStateFlow<Link?>) {
    var tab by rememberSaveable { mutableStateOf(Tab.Library) }
    val stacks = Tab.entries.associateWith { rememberNavBackStack(it.key) }
    val stack = stacks.getValue(tab)
    val activity = LocalActivity.current
    val target by link.collectAsStateWithLifecycle()
    LaunchedEffect(target) {
        val to = target ?: return@LaunchedEffect
        link.value = null
        tab = Tab.Library
        val library = stacks.getValue(Tab.Library)
        while (library.size > 1) library.removeAt(library.lastIndex)
        library.add(
            when (to) {
                Link.Downloads -> DownloadsKey
                is Link.Title -> DetailKey(to.id, Tab.Library.name, "link")
            },
        )
    }

    val adaptive = currentWindowAdaptiveInfoV2()
    val directive = calculatePaneScaffoldDirective(adaptive)
    val listDetail = rememberListDetailSceneStrategy<NavKey>(directive = directive)
    val twoPane = directive.maxHorizontalPartitions > 1

    val reading = stack.lastOrNull() is ReaderKey
    val suite = rememberNavigationSuiteScaffoldState()
    LaunchedEffect(reading) { if (reading) suite.hide() else suite.show() }

    val entries = Tab.entries.associateWith { t -> tabEntries(t, stacks.getValue(t)) }
    // Leaving any other tab goes back to Library first, then out of the app.
    val visible = if (tab == Tab.Library) entries.getValue(tab) else entries.getValue(Tab.Library).take(1) + entries.getValue(tab)

    NavigationSuiteScaffold(
        state = suite,
        navigationItems = {
            Tab.entries.forEach { t ->
                NavigationSuiteItem(
                    selected = t == tab,
                    onClick = {
                        // Tapping the current tab returns to its root.
                        if (t == tab) while (stack.size > 1) stack.removeAt(stack.lastIndex) else tab = t
                    },
                    icon = { Symbol(if (t == tab) t.active else t.icon) },
                    label = { NavLabel(t.label) },
                )
            }
        },
    ) {
        SharedTransitionLayout {
            CompositionLocalProvider(LocalSharedScope provides if (twoPane) null else this) {
                val motion = MaterialTheme.motionScheme
                val forward = ContentTransform(
                    fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), 0.94f),
                    fadeOut(motion.fastEffectsSpec()),
                )
                val back = ContentTransform(
                    fadeIn(motion.defaultEffectsSpec()),
                    fadeOut(motion.fastEffectsSpec()) + scaleOut(motion.defaultSpatialSpec(), 0.94f),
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
                            tab != Tab.Library -> tab = Tab.Library
                            else -> activity?.finish()
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun tabEntries(tab: Tab, stack: NavBackStack<NavKey>): List<NavEntry<NavKey>> {
    fun open(manga: Manga, origin: String) {
        // On two panes a new selection replaces the open one instead of stacking.
        if (stack.lastOrNull() is DetailKey) stack.removeAt(stack.lastIndex)
        stack.add(DetailKey(manga.id, tab.name, origin))
    }
    fun read(chapterId: Long, seed: Int?) {
        if (stack.lastOrNull() !is ReaderKey) stack.add(ReaderKey(chapterId, seed))
    }
    fun back() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
    }

    val list = ListDetailSceneStrategy.listPane(sceneKey = tab.name) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Message(R.drawable.ic_auto_stories, "Pick a title", "Its details and chapters show up here.")
        }
    }
    val detail = ListDetailSceneStrategy.detailPane(sceneKey = tab.name)

    return rememberDecoratedNavEntries(
        backStack = stack,
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<LibraryKey>(metadata = list) {
                Scoped { LibraryScreen(::open, ::read, downloads = { stack.add(DownloadsKey) }, search = { stack.add(SearchKey(it)) }) }
            }
            entry<DiscoverKey>(metadata = list) {
                Scoped { DiscoverScreen(open = ::open, search = { stack.add(SearchKey()) }, sources = { stack.add(SourcesKey) }) }
            }
            entry<SearchKey>(metadata = list) { key ->
                Scoped { SearchScreen(key.query, open = ::open, back = ::back) }
            }
            entry<HistoryKey>(metadata = list) {
                Scoped { HistoryScreen(open = ::open, read = ::read) }
            }
            entry<SettingsKey> { SettingsScreen(go = { stack.add(it) }) }
            entry<SourcesKey> { SourcesScreen(::back) }
            entry<DownloadsKey>(metadata = list) { Scoped { DownloadsScreen(::open, ::back) } }
            entry<StatsKey> { StatsScreen(::back) }
            entry<AboutKey> { AboutScreen(::back) }
            entry<DetailKey>(metadata = detail) { key ->
                Scoped {
                    DetailScreen(
                        key.id, coverKey(key.origin, key.id), read = ::read, back = ::back,
                        search = { stack.add(SearchKey(it)) },
                        // Similar titles stack, so Back returns to the one that led here.
                        openSimilar = { stack.add(DetailKey(it.id, tab.name, "similar")) },
                    )
                }
            }
            entry<ReaderKey> { key -> ReaderScreen(key.chapterId, key.seed, back = ::back) }
        },
    )
}

@Composable
private fun Scoped(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalEntryScope provides LocalNavAnimatedContentScope.current, content = content)

/** Four labels share the bar, so they stop growing before they would break mid-word. */
@Composable
private fun NavLabel(text: String) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.2f))) {
        Text(text, maxLines = 1, softWrap = false)
    }
}
