package app.komanoki.ui.detail

import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.komanoki.R
import app.komanoki.data.Insight
import app.komanoki.data.Manga
import app.komanoki.data.Person
import app.komanoki.data.Suggestion
import app.komanoki.source.Status
import app.komanoki.ui.components.FitLabel
import app.komanoki.ui.components.Artwork
import app.komanoki.ui.components.MangaTile
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.SuggestionTile
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.rowColors
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** The facts behind a title: from its source, and from AniList when it knows the title. */
fun LazyListScope.details(manga: Manga, insight: Insight?, genre: (String) -> Unit, search: (String) -> Unit) {
    val facts = buildList {
        insight?.format?.let { add("Format" to it) }
        insight?.origin?.let { add("Origin" to it) }
        val years = listOfNotNull(insight?.started, insight?.ended).distinct()
        if (years.isNotEmpty()) add("Published" to if (years.size == 2) "${years[0]} to ${years[1]}" else "Since ${years[0]}".takeIf { insight?.ended == null } ?: "${years[0]}")
        if (manga.state != Status.Unknown) add("Status" to manga.state.label)
        insight?.volumes?.let { add("Volumes" to "$it") }
        insight?.chapters?.let { add("Chapters" to "$it") }
        manga.author?.let { add("Author" to it) }
    }
    if (insight != null && (insight.score != null || insight.readers != null)) {
        item(key = "numbers") {
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                insight.score?.let { Number("$it%", "Score", Modifier.weight(1f)) }
                insight.readers?.let { Number(short(it), "Readers", Modifier.weight(1f)) }
                insight.favourites?.let { Number(short(it), "Favourites", Modifier.weight(1f)) }
            }
        }
        insight.rank?.let { item(key = "rank") { Text(it, Modifier.padding(8.dp), style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.primary) } }
    }
    if (facts.isNotEmpty()) {
        item(key = "facts-title") { SectionTitle("At a glance") }
        itemsIndexed(facts, key = { _, f -> "fact-${f.first}" }) { i, (label, value) ->
            SegmentedListItem(
                onClick = { if (label == "Author") search(value) },
                enabled = true,
                shapes = ListItemDefaults.segmentedShapes(i, facts.size), colors = rowColors(),
                overlineContent = { Text(label) },
            ) { Text(value) }
        }
    }
    val names = (manga.altTitles?.lines().orEmpty() + insight?.titles.orEmpty()).filter { it.isNotBlank() && it != manga.title }.distinct()
    if (names.isNotEmpty()) {
        item(key = "names") {
            Column {
                SectionTitle("Also known as")
                Text(names.take(10).joinToString("\n"), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (insight == null) return
    if (insight.tags.isNotEmpty()) {
        item(key = "tags") {
            Column {
                SectionTitle("Themes")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    insight.tags.forEach { SuggestionChip({ genre(it) }, { Text(it) }) }
                }
            }
        }
    }
    people("Characters", insight.characters)
    people("Made by", insight.staff)
    if (insight.url.isNotEmpty()) {
        item(key = "credit") {
            val links = LocalUriHandler.current
            TextButton({ links.openUri(insight.url) }, ButtonDefaults.shapes(), Modifier.padding(top = 16.dp)) {
                Text("More on AniList")
                Symbol(R.drawable.ic_open_in_new, modifier = Modifier.padding(start = 8.dp).size(18.dp))
            }
        }
    }
}

private fun LazyListScope.people(title: String, list: List<Person>) {
    if (list.isEmpty()) return
    item(key = "people-$title") {
        Column {
            SectionTitle(title)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(list) { person ->
                    Column(Modifier.width(88.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Artwork(0, person.image, Modifier.size(80.dp).clip(MaterialShapes.Cookie9Sided.toShape()))
                        Text(person.name, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                        Text(person.role, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** What to read after this one. */
fun LazyListScope.similar(related: List<Manga>?, insight: Insight?, open: (Manga) -> Unit, search: (String) -> Unit) {
    if (!related.isNullOrEmpty()) {
        item(key = "related") {
            Column {
                SectionTitle("From this source")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(related.take(30), key = { it.id }) { MangaTile(it, { open(it) }, Modifier.width(116.dp)) }
                }
            }
        }
    }
    shelf("Readers also liked", insight?.similar.orEmpty(), search)
    shelf("Same story", insight?.relations.orEmpty().map { Suggestion("${it.name}\n${it.role}", it.image) }) { search(it.substringBefore('\n')) }
    if (related == null) {
        item(key = "similar-loading") {
            Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) { LoadingIndicator(Modifier.size(56.dp)) }
        }
    } else if (related.isEmpty() && insight?.similar.isNullOrEmpty() && insight?.relations.isNullOrEmpty()) {
        item(key = "similar-empty") { Message(R.drawable.ic_auto_awesome, "Nothing similar found", "Neither the source nor AniList suggests anything for this title.") }
    }
}

private fun LazyListScope.shelf(title: String, list: List<Suggestion>, onClick: (String) -> Unit) {
    if (list.isEmpty()) return
    item(key = "shelf-$title") {
        Column {
            SectionTitle(title)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(list) { SuggestionTile(it, { onClick(it.title) }, Modifier.width(116.dp)) }
            }
        }
    }
}

@Composable
fun Number(value: String, label: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(16.dp, 14.dp)) {
            Text(value, style = MaterialTheme.typography.headlineSmallEmphasized, maxLines = 1)
            FitLabel(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun short(n: Int) = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1_000_000f)
    n >= 10_000 -> "${n / 1000}K"
    n >= 1000 -> "%.1fK".format(n / 1000f)
    else -> "$n"
}
