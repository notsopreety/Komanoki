package app.komanoki.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Mover
import app.komanoki.ui.components.Line
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Adds many titles at once: one name or address per line. */
@Composable
fun ImportList(say: (String) -> Unit) {
    val c = LocalContainer.current
    var open by remember { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    var progress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var missed by remember { mutableStateOf<List<String>>(emptyList()) }
    Line("Import from a list", icon = R.drawable.ic_format_list, body = progress?.let { "${it.first} of ${it.second}" } ?: if (missed.isEmpty()) "One title per line; the first good match is saved" else "${missed.size} not found. Tap to see them") {
        if (missed.isNotEmpty()) text = missed.joinToString("\n")
        open = true
    }
    if (open) AlertDialog(
        { open = false }, title = { Text("Import from a list") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Each line is searched in your sources, in their order.")
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 320.dp), placeholder = { Text("One title per line") }, shape = MaterialTheme.shapes.large)
            }
        },
        confirmButton = {
            Button({
                open = false
                val names = text.lines().map { it.trim().removePrefix("- ") }.filter { it.length > 1 }.distinct()
                c.scope.launch {
                    val lost = ArrayList<String>()
                    val sources = c.catalogs.enabled.value.filter { it.novel == c.settings.state.value.homeNovels }
                    names.forEachIndexed { i, name ->
                        progress = i to names.size
                        val hit = sources.firstNotNullOfOrNull { s ->
                            runCatching { withTimeout(20_000) { c.library.search(s.id, name).items.maxByOrNull { Mover.similarity(name, it.title) }?.takeIf { Mover.similarity(name, it.title) > 0.8 } } }.getOrNull()
                        }
                        if (hit == null) lost += name else c.db.manga().setInLibrary(hit.id, true, System.currentTimeMillis())
                    }
                    progress = null
                    missed = lost
                    say("${names.size - lost.size} of ${names.size} titles added")
                }
            }, ButtonDefaults.shapes(), enabled = text.isNotBlank() && progress == null) { Text("Add them") }
        },
        dismissButton = { TextButton({ open = false }, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
    )
}
