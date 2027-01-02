package app.komanoki.ui.you

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Markdown
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.SubPage
import app.komanoki.data.friendly

/** The notes of every version, from GitHub. */
@Composable
fun ChangesScreen(back: () -> Unit) {
    val c = LocalContainer.current
    var turn by remember { mutableIntStateOf(0) }
    val all by produceState<Result<List<Pair<String, String>>>?>(null, turn) { value = null; value = runCatching { c.updater.history() } }
    SubPage("What changed", back) {
        val result = all
        if (result == null) { item { Loading(Modifier.height(320.dp)) }; return@SubPage }
        result.onFailure { item { Message(R.drawable.ic_cloud_off, "Could not load the list", (it as? Exception)?.friendly().orEmpty(), action = "Try again", onAction = { turn++ }) } }
        items(result.getOrDefault(emptyList())) { (version, notes) ->
            SectionTitle("Komanoki $version")
            Markdown(notes, Modifier.padding(horizontal = 8.dp))
        }
    }
}
