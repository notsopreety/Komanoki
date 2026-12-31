package app.komanoki.ui.settings

import java.time.format.TextStyle
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.rowColors
import app.komanoki.ui.detail.Number
import java.time.LocalDate
import androidx.compose.ui.platform.LocalConfiguration
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first

@Composable
private fun Page(title: String, back: () -> Unit, content: LazyListScope.() -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = back, shapes = IconButtonDefaults.shapes()) { Symbol(R.drawable.ic_arrow_back, "Back") }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                contentPadding = PaddingValues(16.dp, padding.calculateTopPadding(), 16.dp, padding.calculateBottomPadding() + 32.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                content = content,
            )
        }
    }
}

@Composable
fun StatsScreen(back: () -> Unit) {
    val c = LocalContainer.current
    val days by c.db.stats().days().collectAsStateWithLifecycle(null)
    val chapters by c.db.chapters().readCount().collectAsStateWithLifecycle(0)
    val list = days ?: return
    val today = LocalDate.now().toEpochDay()
    val read = remember(list) { list.filter { it.pages > 0 }.associateBy { it.day } }
    // Today not read yet does not break the streak; it is still going until midnight.
    val streak = generateSequence(if (today in read) today else today - 1) { it - 1 }.takeWhile { it in read }.count()
    Page("Reading stats", back) {
        item {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Number("$streak", if (streak == 1) "Day in a row" else "Days in a row", Modifier.weight(1f))
                    Number(duration(list.sumOf { it.seconds }), "Time reading", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Number("${list.sumOf { it.pages }}", "Pages", Modifier.weight(1f))
                    Number("$chapters", "Chapters finished", Modifier.weight(1f))
                }
            }
        }
        item { SectionTitle("Last two weeks") }
        itemsIndexed(listOf(today - 13..today - 7, today - 6..today)) { _, week ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                week.forEach { day ->
                    val pages = read[day]?.pages ?: 0
                    val date = LocalDate.ofEpochDay(day)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.fillMaxWidth().aspectRatio(1f)
                                .clip((if (pages > 0) MaterialShapes.Cookie9Sided else MaterialShapes.Circle).toShape())
                                .background(if (pages > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh)
                                .semantics { contentDescription = "$date: $pages pages" },
                            Alignment.Center,
                        ) {
                            if (pages > 0) Text("$pages", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMediumEmphasized)
                        }
                        Text(date.dayOfWeek.getDisplayName(TextStyle.NARROW, LocalConfiguration.current.locales[0]), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        if (list.isEmpty()) item { Text("Read a few pages and they will be counted here. Nothing leaves this device.", Modifier.padding(8.dp)) }
    }
}

private fun duration(seconds: Int) = if (seconds < 3600) "${seconds / 60} min" else "${seconds / 3600} h ${seconds % 3600 / 60} min"

@Composable
fun AboutScreen(back: () -> Unit) {
    val links = LocalUriHandler.current
    val rows = listOf(
        Triple(R.drawable.ic_public, "Source code", "github.com/notsopreety/Komanoki" to "https://github.com/notsopreety/Komanoki"),
        Triple(R.drawable.ic_menu_book, "Licence", "GNU General Public License v3" to "https://github.com/notsopreety/Komanoki/blob/main/LICENSE"),
        Triple(R.drawable.ic_group, "Built with", "Open-source work by others, listed in NOTICE" to "https://github.com/notsopreety/Komanoki/blob/main/NOTICE"),
    )
    Page("About", back) {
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
