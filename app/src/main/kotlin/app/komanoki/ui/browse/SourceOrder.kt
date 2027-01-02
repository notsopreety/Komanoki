package app.komanoki.ui.browse

import app.komanoki.ui.components.SwitchLine
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Health
import app.komanoki.data.SourceSort
import app.komanoki.source.SourceInfo
import app.komanoki.ui.components.Ask
import app.komanoki.ui.components.ChoiceStrip
import app.komanoki.ui.components.Confirm
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.Tool
import app.komanoki.ui.components.languageName
import app.komanoki.ui.theme.LocalSettings

fun List<SourceInfo>.ordered(by: SourceSort, last: Long, health: Map<Long, Health>): List<SourceInfo> = when (by) {
    SourceSort.Mine -> sortedBy { it.id != last }
    SourceSort.Name -> sortedBy { it.name.lowercase() }
    SourceSort.Language -> sortedWith(compareBy({ languageName(it.lang) }, { it.name.lowercase() }))
    // Unknown ones stand between those that answer and those that do not.
    SourceSort.Reliable -> sortedByDescending { health[it.id]?.score ?: 0.6f }
    SourceSort.Fast -> sortedBy { health[it.id]?.takeIf { h -> (h.score ?: 0f) > 0.5f }?.millis ?: Int.MAX_VALUE }
}

/** The order of sources, and sets of them to switch between. */
@Composable
fun SourceOrder(close: () -> Unit) {
    val c = LocalContainer.current
    val s = LocalSettings.current
    val sets by c.catalogs.sets.collectAsStateWithLifecycle()
    val enabled by c.catalogs.enabled.collectAsStateWithLifecycle()
    var naming by remember { mutableStateOf(false) }
    var drop by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            SectionTitle("Order")
            ChoiceStrip(SourceSort.entries, s.sourceSort, { v -> c.settings.update { copy(sourceSort = v) } }, { it.label })
            SwitchLine("Show as tiles", s.sourceGrid, icon = R.drawable.ic_view_day, body = "Hold a source to put it on your home screen") { v -> c.settings.update { copy(sourceGrid = v) } }
            SectionTitle("Source sets")
            Text("Keep the sources you use now under a name, such as Novels only or Travel, and switch with one tap.", Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            val now = enabled.mapTo(HashSet()) { it.id }
            val n = sets.size + 1
            sets.entries.forEachIndexed { i, (name, ids) ->
                val on = ids.toHashSet() == now
                Line(name, i, n, if (on) R.drawable.ic_check else R.drawable.ic_hub, if (ids.size == 1) "1 source" else "${ids.size} sources", trail = { Tool(R.drawable.ic_delete, "Delete $name") { drop = name } }) { c.catalogs.useSet(name); close() }
            }
            Line("Keep the current sources as a set", n - 1, n, R.drawable.ic_add) { naming = true }
        }
    }
    if (naming) Ask("Name this set", "Name", close = { naming = false }) { c.catalogs.saveSet(it) }
    drop?.let { name -> Confirm("Delete $name?", "Your sources stay as they are.", "Delete", close = { drop = null }) { c.catalogs.deleteSet(name) } }
}
