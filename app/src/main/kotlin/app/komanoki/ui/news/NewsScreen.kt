package app.komanoki.ui.news

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.News
import app.komanoki.data.friendly
import app.komanoki.ui.Go
import app.komanoki.ui.WebKey
import app.komanoki.ui.components.Artwork
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SubPage
import app.komanoki.ui.components.Tool
import kotlinx.coroutines.CancellationException

@Composable
fun NewsScreen(go: Go) {
    val c = LocalContainer.current
    var items by remember { mutableStateOf(c.news.cached()) }
    var error by remember { mutableStateOf<String?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    LaunchedEffect(turn) { error = null; try { items = c.news.load() } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.friendly() } }
    SubPage("News", go.back, { Tool(R.drawable.ic_refresh, "Reload") { turn++ } }) {
        if (items.isEmpty()) item { if (error != null) Message(R.drawable.ic_cloud_off, "No news arrived", error!!, action = "Try again", onAction = { turn++ }) else Loading(Modifier.height(320.dp)) }
        itemsIndexed(items, key = { _, n -> n.url }) { i, n ->
            Surface({ go.to(WebKey(n.url)) }, Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
                val meta = "${n.from} · ${DateUtils.getRelativeTimeSpanString(n.at)}"
                if (i == 0 && n.image != null) Column {
                    Artwork(0, n.image, Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                    Column(Modifier.padding(20.dp)) {
                        Text(n.title, style = MaterialTheme.typography.headlineSmallEmphasized)
                        Text(n.summary, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text(meta, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                } else Row(Modifier.padding(12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    if (n.image != null) Artwork(0, n.image, Modifier.size(88.dp).clip(MaterialTheme.shapes.large))
                    Column(Modifier.weight(1f)) {
                        Text(n.title, style = MaterialTheme.typography.titleSmallEmphasized, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text(meta, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
