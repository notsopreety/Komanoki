package app.komanoki.ui

import app.komanoki.opds.ServerScreen
import app.komanoki.opds.ServersScreen
import androidx.compose.runtime.key
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import app.komanoki.ui.browse.DuplicatesScreen
import app.komanoki.ui.browse.MigrateScreen
import app.komanoki.ui.discover.DiscoverScreen
import app.komanoki.ui.marks.MarksScreen
import app.komanoki.ui.stats.WrapScreen
import app.komanoki.ui.news.ArticleScreen
import app.komanoki.ui.news.NewsScreen
import app.komanoki.ui.novel.NovelScreen
import app.komanoki.ui.track.TrackersScreen

/** Pages that arrived after the first set. */
fun EntryProviderScope<NavKey>.more(go: Go) {
    entry<TrackersKey> { TrackersScreen(go) }
    entry<ArticleKey> { key -> ArticleScreen(key.url, go) }
    entry<NewsKey> { NewsScreen(go) }
    entry<NovelKey> { key -> NovelScreen(key.chapterId, key.seed, go.back, key.block) }
    entry<MigrateKey> { key -> MigrateScreen(key.ids, go) }
    entry<DiscoverKey> { DiscoverScreen(go) }
    entry<ServersKey> { ServersScreen(go) }
    entry<ServerKey> { ServerScreen(it.id, go) }
    entry<WrapKey> { WrapScreen(go) }
    entry<MarksKey> { MarksScreen(go) }
    entry<TrackedKey> { app.komanoki.ui.track.TrackedScreen(go) }
    entry<ChangesKey> { app.komanoki.ui.you.ChangesScreen(go.back) }
    entry<DuplicatesKey> { DuplicatesScreen(go) }
}
