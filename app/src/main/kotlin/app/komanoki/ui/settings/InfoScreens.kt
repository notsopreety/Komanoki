package app.komanoki.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.komanoki.BuildConfig
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.ui.Go
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.SubPage
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.rowColors
import app.komanoki.ui.detail.Number
import eu.kanade.tachiyomi.source.Source
import java.time.LocalDate
import java.time.format.TextStyle
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first

@Composable
fun AboutScreen(go: Go) {
    val links = LocalUriHandler.current
    val rows = listOf(
        Triple(R.drawable.ic_public, "Source code", "github.com/notsopreety/Komanoki" to "https://github.com/notsopreety/Komanoki"),
        Triple(R.drawable.ic_menu_book, "Licence", "GNU General Public License v3" to "https://github.com/notsopreety/Komanoki/blob/main/LICENSE"),
        Triple(R.drawable.ic_group, "Built with", "Open-source work by others, listed in NOTICE" to "https://github.com/notsopreety/Komanoki/blob/main/NOTICE"),
    )
    SubPage("About", go.back) {
        item {
            Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.logo), null, Modifier.size(136.dp))
                Text("Komanoki", Modifier.padding(top = 20.dp), style = MaterialTheme.typography.displaySmallEmphasized)
                Text("コマの木", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text("Every panel is a leaf.", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLargeEmphasized)
                Text(
                    "Koma is a manga panel, no ki means tree of. Every series is a branch, and your library is the tree that grows as you read.",
                    Modifier.padding(top = 12.dp).widthIn(max = 420.dp), textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("Version ${BuildConfig.VERSION_NAME}", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge)
            }
        }
        itemsIndexed(rows) { i, (icon, title, link) ->
            SegmentedListItem(
                onClick = { links.openUri(link.second) }, shapes = ListItemDefaults.segmentedShapes(i, rows.size), colors = rowColors(),
                leadingContent = { Symbol(icon) }, supportingContent = { Text(link.first) },
                trailingContent = { Symbol(R.drawable.ic_open_in_new) },
            ) { Text(title) }
        }
        item {
            Text(
                "Komanoki hosts nothing. Titles come from public websites it is not affiliated with.",
                Modifier.padding(8.dp, 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
