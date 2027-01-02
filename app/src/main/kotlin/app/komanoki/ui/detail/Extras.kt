package app.komanoki.ui.detail

import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.komanoki.Container
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Chapter
import app.komanoki.data.Manga
import app.komanoki.data.MarkItem
import app.komanoki.image.Cover
import app.komanoki.image.PageImage
import app.komanoki.source.Origin
import app.komanoki.ui.Go
import app.komanoki.ui.ReaderKey
import app.komanoki.ui.components.Artwork
import app.komanoki.ui.components.FitLabel
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.TileCells
import app.komanoki.ui.marks.MarkTile
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Size
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/** "about 2 h 40 min", from how long the chapters read so far were and how fast this reader goes. */
fun estimate(chapters: List<Chapter>, secondsPerPage: Float?): String? {
    val left = chapters.filter { !it.read }
    if (left.isEmpty()) return null
    val known = chapters.filter { it.pageCount > 0 }.map { it.pageCount }
    if (known.isEmpty() || secondsPerPage == null) return null
    val minutes = (left.size * known.average() * secondsPerPage / 60).toInt()
    return when { minutes < 1 -> "under a minute"; minutes < 60 -> "about $minutes min"; minutes < 600 -> "about ${minutes / 60} h ${minutes % 60} min"; else -> "about ${minutes / 60} hours" }
}

/** The one thing most people come for, in the page itself so it never covers the list. */
@Composable
fun ResumeBar(resume: Chapter, started: Boolean, unread: Int, time: String?, read: () -> Unit) {
    Surface(read, Modifier.fillMaxWidth().padding(top = 12.dp), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primary) {
        Row(Modifier.heightIn(min = 64.dp).padding(20.dp, 10.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Symbol(R.drawable.ic_play_arrow)
            Column(Modifier.weight(1f)) {
                Text(if (started) "Continue ${resume.name}" else "Start reading", style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val parts = listOfNotNull(
                    if (!resume.read && resume.lastPage > 0 && resume.pageCount > 0) "Page ${resume.lastPage + 1} of ${resume.pageCount}" else null,
                    when (unread) { 0 -> "All read"; 1 -> "1 left"; else -> "$unread left" }, time,
                )
                Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, maxLines = 2)
            }
        }
    }
}

/** Chapters as small tiles, for titles with hundreds of them. */
fun LazyListScope.chapterGrid(chapters: List<Chapter>, perRow: Int, selected: Set<Long>, click: (Chapter) -> Unit, long: (Chapter) -> Unit) {
    val rows = chapters.chunked(perRow)
    items(rows.size, key = { "row${rows[it].first().id}" }, contentType = { "chapters" }) { r ->
        Row(Modifier.padding(vertical = 2.dp), Arrangement.spacedBy(6.dp)) {
            rows[r].forEach { c ->
                val scheme = MaterialTheme.colorScheme
                val on = c.id in selected
                Surface(
                    Modifier.weight(1f).clip(if (on) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.medium)
                        .combined({ click(c) }, { long(c) }).semantics { contentDescription = c.name + if (c.read) ", read" else "" },
                    color = when { on -> scheme.primary; c.read -> scheme.surfaceContainerLow; c.lastPage > 0 -> scheme.tertiaryContainer; else -> scheme.surfaceContainerHigh },
                ) {
                    Box(Modifier.height(52.dp).padding(4.dp).alpha(if (c.read && !on) 0.55f else 1f), Alignment.Center) {
                        FitLabel(if (c.number >= 0) "%s".format(if (c.number % 1f == 0f) "${c.number.toInt()}" else "${c.number}") else c.name, style = MaterialTheme.typography.titleMedium)
                        if (c.downloaded) Symbol(R.drawable.ic_download_done, null, Modifier.align(Alignment.TopEnd).height(12.dp))
                        if (c.bookmarked) Symbol(R.drawable.ic_bookmark_fill, null, Modifier.align(Alignment.TopStart).height(12.dp))
                    }
                }
            }
            repeat(perRow - rows[r].size) { Box(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun Modifier.combined(click: () -> Unit, long: () -> Unit) = combinedClickable(onClick = click, onLongClick = long, onLongClickLabel = "Select")

/** Bookmarked pages, then the chapter the user is in at a glance. */
fun LazyListScope.pages(picked: Set<Int>, pick: (Int) -> Unit, savePicked: () -> Unit, marks: List<MarkItem>, pages: List<PageImage>?, chapter: Chapter?, error: String?, seed: Int?, perRow: Int, go: Go, unmark: (MarkItem) -> Unit, retry: () -> Unit) {
    if (marks.isNotEmpty()) {
        item(key = "marks-title") { SectionTitle("Bookmarks") }
        val rows = marks.chunked(perRow)
        items(rows.size, key = { "marks${rows[it].first().mark.id}" }) { r ->
            Row(Modifier.padding(vertical = 4.dp), Arrangement.spacedBy(10.dp)) {
                rows[r].forEach { MarkTile(it, go, Modifier.weight(1f)) { unmark(it) } }
                repeat(perRow - rows[r].size) { Box(Modifier.weight(1f)) }
            }
        }
    }
    if (chapter == null) {
        if (marks.isEmpty()) item(key = "pages-none") { Message(R.drawable.ic_image, "No pages yet", "Once this title has chapters, the pages of the one you are in show up here.") }
        return
    }
    item(key = "pages-title") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(chapter.name, Modifier.weight(1f))
            if (picked.isNotEmpty()) FilledTonalButton(savePicked, shapes = ButtonDefaults.shapes()) { Text(if (picked.size == 1) "Save 1 page" else "Save ${picked.size} pages") }
        }
    }
    when {
        error != null -> item(key = "pages-error") { Message(R.drawable.ic_cloud_off, "Could not load the pages", error, action = "Try again", onAction = retry) }
        pages == null -> item(key = "pages-loading") { Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) { LoadingIndicator() } }
        else -> {
            val rows = pages.chunked(perRow)
            items(rows.size, key = { "pages$it" }, contentType = { "pages" }) { r ->
                Row(Modifier.padding(vertical = 4.dp), Arrangement.spacedBy(10.dp)) {
                    rows[r].forEach { page ->
                        val context = LocalContext.current
                        Column(Modifier.weight(1f).clip(MaterialTheme.shapes.large).background(if (page.index in picked) MaterialTheme.colorScheme.primaryContainer else Color.Transparent).combinedClickable(onClickLabel = if (picked.isEmpty()) "Read from page ${page.index + 1}" else "Select", onLongClickLabel = "Select", onLongClick = { pick(page.index) }) { if (picked.isEmpty()) go.to(ReaderKey(chapter.id, seed, page.index)) else pick(page.index) }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(Modifier.fillMaxWidth().aspectRatio(0.7f), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                                AsyncImage(remember(page) { ImageRequest.Builder(context).data(page).size(Size(240, 340)).build() }, null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                            }
                            val here = !chapter.read && page.index == chapter.lastPage && chapter.lastReadAt > 0
                            Text("${page.index + 1}", Modifier.padding(4.dp), style = if (here) MaterialTheme.typography.labelLargeEmphasized else MaterialTheme.typography.labelLarge, color = if (here) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    repeat(perRow - rows[r].size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
fun ScoreDialog(now: Int, close: () -> Unit, set: (Int) -> Unit) = AlertDialog(
    close, title = { Text("Your score") },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Stays on this device. Titles you score well shape your suggestions.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), maxItemsInEachRow = 5) {
                (1..10).forEach { n -> ToggleButton(n == now, { set(n); close() }, Modifier.weight(1f).semantics { contentDescription = "$n of 10" }, contentPadding = PaddingValues(0.dp)) { Text("$n") } }
            }
        }
    },
    confirmButton = { TextButton(close, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
    dismissButton = { if (now > 0) TextButton({ set(0); close() }, shapes = ButtonDefaults.shapes()) { Text("No score") } },
)

/** Covers other sources have for the same title. */
@Composable
fun CoverFinder(manga: Manga, close: () -> Unit, use: (Cover) -> Unit) {
    val c = LocalContainer.current
    val found = remember { mutableStateListOf<Pair<Cover, String>>() }
    var busy by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { covers(c, manga) { cover, source -> if (found.none { it.first == cover }) found += cover to source }; busy = false }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text("Pick a cover", Modifier.padding(24.dp, 0.dp, 24.dp, 12.dp), style = MaterialTheme.typography.headlineSmallEmphasized)
        LazyVerticalGrid(TileCells, contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(found, key = { it.first.key + it.first.source }) { (cover, source) ->
                Column(Modifier.animateItem().clip(MaterialTheme.shapes.large).clickable(onClickLabel = "Use this cover") { use(cover); close() }) {
                    Artwork(cover.source, cover.url, Modifier.fillMaxWidth().aspectRatio(0.7f).clip(MaterialTheme.shapes.large))
                    Text(source, Modifier.padding(4.dp), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            item("end", { GridItemSpan(maxLineSpan) }) {
                if (busy) Box(Modifier.fillMaxWidth().height(120.dp), Alignment.Center) { LoadingIndicator() }
                else if (found.isEmpty()) Message(R.drawable.ic_image, "No other covers", "None of your sources knows this title by this name.")
            }
        }
    }
}

private suspend fun covers(c: Container, manga: Manga, found: (Cover, String) -> Unit) = coroutineScope {
    fun String.plain() = lowercase().filter { it.isLetterOrDigit() }
    val names = (listOf(manga.title) + manga.altTitles?.lines().orEmpty()).map { it.plain() }.filter { it.isNotEmpty() }.toSet()
    val gate = Semaphore(5)
    c.catalogs.enabled.value.filter { it.novel == manga.novel && it.origin != Origin.Local }.forEach { s ->
        launch {
            gate.withPermit {
                val hits = try { withTimeoutOrNull(15_000) { c.library.search(s.id, manga.title) }?.items.orEmpty() } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyList() }
                hits.filter { it.title.plain() in names || names.any { n -> it.title.plain().startsWith(n) } }.take(3).forEach { m -> m.cover?.let { found(Cover(m.source, it), s.name) } }
            }
        }
    }
}
