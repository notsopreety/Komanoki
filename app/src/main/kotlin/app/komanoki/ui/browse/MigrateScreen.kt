package app.komanoki.ui.browse

import app.komanoki.data.MoveOrder
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.komanoki.Container
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Candidate
import app.komanoki.data.Download
import app.komanoki.data.Manga
import app.komanoki.data.MoveOptions
import app.komanoki.source.SourceInfo
import app.komanoki.track.Trackers
import app.komanoki.ui.Go
import app.komanoki.ui.SearchKey
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.ChoiceStrip
import app.komanoki.ui.components.Confirm
import app.komanoki.ui.components.CoverImage
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.SubPage
import app.komanoki.ui.components.SwitchLine
import app.komanoki.ui.components.Symbol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uy.kohesive.injekt.api.get

sealed interface MoveState {
    data object Waiting : MoveState
    data object Searching : MoveState
    data class Found(val all: List<Candidate>, val pick: Int = 0) : MoveState
    data object NotFound : MoveState
    data object Moved : MoveState
}

class MigrateViewModel(private val c: Container, ids: List<Long>) : ViewModel() {
    val rows = MutableStateFlow<List<Manga>>(emptyList())
    val states = MutableStateFlow<Map<Long, MoveState>>(emptyMap())
    val options = MutableStateFlow(MoveOptions())
    val sources = MutableStateFlow<List<SourceInfo>>(emptyList())
    val chosen = MutableStateFlow<List<Long>>(emptyList())
    val started = MutableStateFlow(false)
    private var job: Job? = null

    init {
        viewModelScope.launch {
            rows.value = ids.mapNotNull { c.db.manga().get(it) }
            sources.value = withContext(Dispatchers.Default) { c.catalogs.enabled.value }.filter { s -> rows.value.any { it.novel == s.novel } }
            chosen.value = sources.value.map { it.id }
        }
    }

    fun start() {
        started.value = true
        val order = chosen.value.mapNotNull { id -> sources.value.firstOrNull { it.id == id } }
        job = viewModelScope.launch {
            rows.value.forEach { row ->
                states.update { it + (row.id to MoveState.Searching) }
                val found = c.mover.find(row, order, options.value)
                states.update { it + (row.id to if (found.isEmpty()) MoveState.NotFound else MoveState.Found(found)) }
            }
        }
    }

    fun pick(id: Long, i: Int) = states.update { m -> m + (id to (m[id] as MoveState.Found).copy(pick = i)) }
    fun drop(id: Long) = rows.update { l -> l.filterNot { it.id == id } }

    fun move(id: Long) {
        val found = states.value[id] as? MoveState.Found ?: return
        val from = rows.value.first { it.id == id }
        states.update { it + (id to MoveState.Moved) }
        // The app scope: half a move is worse than none.
        c.scope.launch { c.mover.move(from, found.all[found.pick].manga, options.value) }
    }

    fun moveAll() = states.value.filterValues { it is MoveState.Found }.keys.forEach(::move)
}

@Composable
fun MigrateScreen(ids: List<Long>, go: Go) {
    val c = LocalContainer.current
    val vm = viewModel { MigrateViewModel(c, ids) }
    val rows by vm.rows.collectAsStateWithLifecycle()
    val states by vm.states.collectAsStateWithLifecycle()
    val o by vm.options.collectAsStateWithLifecycle()
    val sources by vm.sources.collectAsStateWithLifecycle()
    val chosen by vm.chosen.collectAsStateWithLifecycle()
    val started by vm.started.collectAsStateWithLifecycle()
    var all by remember { mutableStateOf(false) }
    val ready = states.count { it.value is MoveState.Found }
    SubPage(
        if (rows.size == 1) "Move title" else "Move ${rows.size} titles", go.back,
        floating = {
            if (!started) ExtendedFloatingActionButton(onClick = { if (chosen.isNotEmpty()) vm.start() }, icon = { Symbol(R.drawable.ic_search, "Find matches") }, text = { Text("Find matches") })
            else if (ready > 1) ExtendedFloatingActionButton(onClick = { all = true }, icon = { Symbol(R.drawable.ic_done_all, "Move all $ready") }, text = { Text("Move all $ready") })
        },
    ) {
        if (!started) {
            item { SectionTitle("Look in") }
            itemsIndexed(sources, key = { _, s -> s.id }) { i, s ->
                val at = chosen.indexOf(s.id)
                SwitchLine(s.name, at >= 0, i, sources.size, body = if (at >= 0) "Choice ${at + 1}" else null) { on -> vm.chosen.value = if (on) chosen + s.id else chosen - s.id }
            }
            item { SectionTitle("Best match first by") }
            item { ChoiceStrip(MoveOrder.entries, o.order, { vm.options.value = o.copy(order = it) }, { it.label }) }
            item { SectionTitle("Take along") }
            val flags = listOf(
                Triple("Reading progress", o.chapters) { v: Boolean -> o.copy(chapters = v) }, Triple("Shelves", o.shelves) { v: Boolean -> o.copy(shelves = v) },
                Triple("Trackers", o.tracking) { v: Boolean -> o.copy(tracking = v) }, Triple("Notes", o.notes) { v: Boolean -> o.copy(notes = v) },
                Triple("Download again what was saved", o.downloads) { v: Boolean -> o.copy(downloads = v) }, Triple("Keep the old entry too", o.keepOld) { v: Boolean -> o.copy(keepOld = v) },
                Triple("Only the same language", o.sameLanguage) { v: Boolean -> o.copy(sameLanguage = v) }, Triple("Only the same kind of source", o.sameKind) { v: Boolean -> o.copy(sameKind = v) },
            )
            itemsIndexed(flags) { i, (name, on, set) -> SwitchLine(name, on, i, flags.size) { vm.options.value = set(it) } }
            item { Box(Modifier.height(72.dp)) }
        } else {
            items(rows, key = { it.id }) { row -> MoveRow(row, states[row.id] ?: MoveState.Waiting, vm, go) }
            item { Box(Modifier.height(72.dp)) }
        }
    }
    if (all) Confirm("Move $ready titles?", if (o.keepOld) "The old entries stay." else "Each old entry is replaced by the match shown, and its saved files are deleted.", "Move", R.drawable.ic_swap_horiz, { all = false }) { vm.moveAll() }
}

@Composable
private fun MoveRow(row: Manga, state: MoveState, vm: MigrateViewModel, go: Go) = Surface(
    shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
) {
    val found = state as? MoveState.Found
    val match = found?.let { it.all[it.pick] }
    Column(Modifier.padding(12.dp)) {
        Row(Modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            CoverImage(row, Modifier.width(72.dp).aspectRatio(0.7f).clip(MaterialTheme.shapes.large))
            Symbol(R.drawable.ic_arrow_forward)
            Box(Modifier.width(72.dp).aspectRatio(0.7f).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHighest), Alignment.Center) {
                when {
                    match != null -> CoverImage(match.manga, Modifier.fillMaxSize().clickable(onClickLabel = "Look at it") { go.open(match.manga, "similar") })
                    state is MoveState.NotFound -> Symbol(R.drawable.ic_mood_bad)
                    state is MoveState.Moved -> Symbol(R.drawable.ic_check)
                    state is MoveState.Searching -> LoadingIndicator(Modifier.size(40.dp))
                }
            }
            Column(Modifier.weight(1f)) {
                Text(match?.manga?.title ?: row.title, style = MaterialTheme.typography.titleSmallEmphasized, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(
                    when (state) {
                        is MoveState.Found -> "${match!!.sourceName} · ${match.chapters} chapters"
                        MoveState.NotFound -> "No match found"
                        MoveState.Moved -> "Moved"
                        MoveState.Searching -> "Searching"
                        MoveState.Waiting -> "Waiting"
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (found != null) {
            if (found.all.size > 1) ChoiceStrip(found.all.indices.toList(), found.pick, { vm.pick(row.id, it) }, { found.all[it].sourceName }, Modifier.padding(top = 8.dp))
            Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
                Button({ vm.move(row.id) }, ButtonDefaults.shapes(), Modifier.weight(1f)) { Text("Move") }
                OutlinedButton({ vm.drop(row.id) }, ButtonDefaults.shapes()) { Text("Skip") }
            }
        } else if (state is MoveState.NotFound) {
            TextButton({ go.to(SearchKey(row.title)) }, shapes = ButtonDefaults.shapes()) { Text("Search by hand") }
        }
    }
}

@Composable
fun DuplicatesScreen(go: Go) {
    val c = LocalContainer.current
    var turn by remember { mutableIntStateOf(0) }
    val groups by produceState<List<List<Manga>>?>(null, turn) { value = c.mover.duplicates() }
    val scope = rememberCoroutineScope()
    SubPage("Duplicates", go.back) {
        val list = groups
        if (list == null) item { Loading(Modifier.height(320.dp)) }
        else if (list.isEmpty()) item { Message(R.drawable.ic_check, "No duplicates", "Every title in your library is there once.") }
        list?.forEach { group ->
            item(key = "g${group.first().id}") { SectionTitle(group.first().title) }
            itemsIndexed(group, key = { _, m -> m.id }) { i, m ->
                val count by produceState(0, m.id) { value = c.db.chapters().list(m.id).size }
                Line(
                    c.catalogs.info(m.source)?.name ?: "Missing source", i, group.size, body = "$count chapters" + if (m.lastReadAt > 0) " · started" else "",
                    lead = { CoverImage(m, Modifier.width(44.dp).aspectRatio(0.7f).clip(MaterialTheme.shapes.medium)) },
                    trail = {
                        TextButton({
                            scope.launch {
                                // Keeping one means its siblings hand over their progress first.
                                group.filter { it.id != m.id }.forEach { c.mover.move(it, m, MoveOptions()) }
                                turn++
                            }
                        }, shapes = ButtonDefaults.shapes()) { Text("Keep this") }
                    },
                ) { go.open(m, "similar") }
            }
        }
    }
}
