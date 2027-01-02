package app.komanoki.ui.track

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Manga
import app.komanoki.data.Track
import app.komanoki.data.TrackStatus
import app.komanoki.ui.Go
import app.komanoki.ui.TrackersKey
import app.komanoki.ui.components.ChoiceStrip
import app.komanoki.ui.components.CoverImage
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SearchField
import app.komanoki.ui.components.SubPage
import app.komanoki.ui.components.Tool
import kotlinx.coroutines.flow.combine

/** Every title that is followed on some service, in one list. */
@Composable
fun TrackedScreen(go: Go) {
    val c = LocalContainer.current
    val links = LocalUriHandler.current
    val rows by remember {
        combine(c.db.tracks().all(), c.db.manga().tracked()) { tracks, titles ->
            val by = titles.associateBy { it.id }
            tracks.mapNotNull { t -> by[t.mangaId]?.let { it to t } }.sortedBy { it.first.title.lowercase() }
        }
    }.collectAsStateWithLifecycle(null)
    var find by rememberSaveable { mutableStateOf("") }
    var service by rememberSaveable { mutableStateOf(0) }
    var status by rememberSaveable { mutableStateOf<TrackStatus?>(null) }
    SubPage("Tracked titles", go.back) {
        val all: List<Pair<Manga, Track>> = rows ?: run { item { Loading(Modifier.height(320.dp)) }; return@SubPage }
        if (all.isEmpty()) {
            item { Message(R.drawable.ic_sync, "Nothing tracked yet", "Connect a service, then add a title from its page or your whole library at once.", action = "Trackers", onAction = { go.to(TrackersKey) }) }
            return@SubPage
        }
        item { SearchField(find, { find = it }, "Find a title") }
        val services = all.map { it.second.service }.distinct().sorted()
        if (services.size > 1) item { ChoiceStrip(listOf(0) + services, service, { service = it }, { if (it == 0) "All" else c.trackers.get(it).name }, Modifier.padding(top = 8.dp)) }
        item { ChoiceStrip(listOf<TrackStatus?>(null) + TrackStatus.entries, status, { status = it }, { it?.label ?: "Any status" }, Modifier.padding(vertical = 8.dp)) }
        val shown = all.filter { (m, t) -> m.title.contains(find.trim(), true) && (service == 0 || t.service == service) && (status == null || t.status == status) }
        itemsIndexed(shown, key = { _, r -> "${r.first.id}-${r.second.service}" }) { i, (m, t) ->
            val progress = if (t.progress % 1f == 0f) "${t.progress.toInt()}" else "${t.progress}"
            Line(
                m.title, i, shown.size,
                body = listOfNotNull(c.trackers.get(t.service).name, t.status.label, "chapter $progress", "waiting to be sent".takeIf { t.pending }).joinToString(" · "),
                lead = { CoverImage(m, Modifier.width(44.dp).aspectRatio(0.7f).clip(MaterialTheme.shapes.medium)) },
                trail = { Row { Tool(R.drawable.ic_open_in_new, "Open ${m.title} on ${c.trackers.get(t.service).name}") { runCatching { links.openUri(t.url) } } } },
            ) { go.open(m, "tracked") }
        }
        if (shown.isEmpty()) item { Message(R.drawable.ic_search, "No match", "No tracked title fits.") }
    }
}
