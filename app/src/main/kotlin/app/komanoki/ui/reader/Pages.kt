package app.komanoki.ui.reader

import androidx.compose.runtime.setValue
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.komanoki.R
import app.komanoki.ui.components.Symbol
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Size
import eu.kanade.tachiyomi.source.model.Page
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.zoomable.zoomable

/** A row of the long strip: a band of a page, or the break after a chapter. */
sealed interface Cell {
    val key: String
}

/** [bottom] is 0 until the page has arrived. */
data class Band(val page: ReaderPage, val slice: Int, val top: Int, val bottom: Int, val width: Int) : Cell {
    override val key get() = "${page.key}:$slice"
}

data class Break(val part: Part) : Cell {
    override val key get() = "break:${part.chapter.id}"
}

/** Cuts tall pages into bands about one screen high. */
fun cellsOf(parts: List<Part>): List<Cell> = buildList {
    for (part in parts) {
        for (page in part.pages) {
            val state = page.state
            if (state !is PageState.Ready) {
                add(Band(page, 0, 0, 0, 0))
                continue
            }
            val target = (state.width * 1.6f).coerceAtLeast(1f)
            val count = ceil(state.height / target).toInt().coerceAtLeast(1)
            val step = state.height / count.toFloat()
            repeat(count) { i ->
                add(Band(page, i, (i * step).roundToInt(), ((i + 1) * step).roundToInt(), state.width))
            }
        }
        add(Break(part))
    }
}

@Composable
fun LongStrip(
    cells: List<Cell>,
    list: LazyListState,
    onPage: (ReaderPage) -> Unit,
    onRetry: (ReaderPage) -> Unit,
    onTap: (Offset) -> Unit,
    chapterBreak: @Composable (Part) -> Unit,
) {
    val latest by rememberUpdatedState(cells)
    LaunchedEffect(list) {
        snapshotFlow {
            val info = list.layoutInfo
            val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
            when (val cell = info.visibleItemsInfo.lastOrNull { it.offset <= middle }?.let { latest.getOrNull(it.index) }) {
                is Band -> cell.page
                is Break -> cell.part.pages.last()
                null -> null
            }
        }.collect { if (it != null) onPage(it) }
    }
    val zoom = rememberZoomableState(ZoomSpec(maxZoomFactor = 3f))
    LazyColumn(
        state = list,
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize().zoomable(zoom, onClick = onTap),
    ) {
        items(cells, key = { it.key }, contentType = { if (it is Band) it.bottom > 0 else null }) { cell ->
            // On tablets a strip at full width would be enormous.
            Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                when {
                    cell is Break -> Box(Modifier.fillMaxWidth().heightIn(min = 320.dp), Alignment.Center) { chapterBreak(cell.part) }
                    cell is Band && cell.bottom > 0 -> BandImage(cell)
                    cell is Band -> Arriving(
                        cell.page, onRetry, Modifier.fillMaxWidth().aspectRatio(1f / (cell.page.ratio ?: 1.45f).coerceIn(0.2f, 12f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun BandImage(band: Band) {
    val context = LocalContext.current
    BoxWithConstraints {
        val width = constraints.maxWidth
        val request = remember(band, width) {
            ImageRequest.Builder(context)
                .data(band.page.image.copy(top = band.top, bottom = band.bottom))
                .size(Size(width, Int.MAX_VALUE / 2))
                .precision(Precision.INEXACT)
                .crossfade(false)
                .build()
        }
        AsyncImage(
            model = request,
            contentDescription = if (band.slice == 0) "Page ${band.page.index + 1}" else null,
            contentScale = ContentScale.FillBounds,
            // Snap both edges to whole pixels so neighbouring bands never show a seam.
            modifier = Modifier.layout { measurable, _ ->
                val scale = width / band.width.toFloat()
                val h = (band.bottom * scale).roundToInt() - (band.top * scale).roundToInt()
                val placeable = measurable.measure(Constraints.fixed(width, h.coerceAtLeast(1)))
                layout(width, placeable.height) { placeable.place(0, 0) }
            },
        )
    }
}

/** What one swipe shows: one page, two facing pages, or the break after a chapter ([pages] is empty). */
data class Leaf(val part: Part, val pages: List<ReaderPage>) {
    val key get() = pages.firstOrNull()?.key ?: "break:${part.chapter.id}"
}

/** The first page of a chapter stands alone so facing pages line up as in print. */
fun leavesOf(parts: List<Part>, double: Boolean): List<Leaf> = parts.flatMap { part ->
    val groups = if (!double) part.pages.map(::listOf) else listOf(part.pages.take(1)) + part.pages.drop(1).chunked(2)
    groups.map { Leaf(part, it) } + Leaf(part, emptyList())
}

@Composable
fun Paged(
    leaves: List<Leaf>,
    pager: PagerState,
    rightToLeft: Boolean,
    onPage: (ReaderPage) -> Unit,
    onRetry: (ReaderPage) -> Unit,
    onTap: (Offset) -> Unit,
    chapterBreak: @Composable (Part) -> Unit,
) {
    val latest by rememberUpdatedState(leaves)
    LaunchedEffect(pager) {
        snapshotFlow { latest.getOrNull(pager.currentPage) }.collect { leaf ->
            if (leaf != null) onPage(leaf.pages.lastOrNull() ?: leaf.part.pages.last())
        }
    }
    HorizontalPager(
        state = pager,
        reverseLayout = rightToLeft,
        beyondViewportPageCount = 1,
        key = { leaves.getOrNull(it)?.key ?: it },
        modifier = Modifier.fillMaxSize(),
    ) { i ->
        val leaf = leaves.getOrNull(i) ?: return@HorizontalPager
        when (leaf.pages.size) {
            0 -> Box(Modifier.fillMaxSize(), Alignment.Center) { chapterBreak(leaf.part) }
            1 -> SinglePage(leaf.pages[0], onRetry, onTap)
            else -> DoublePage(if (rightToLeft) leaf.pages.reversed() else leaf.pages, onRetry, onTap)
        }
    }
}

@Composable
private fun SinglePage(page: ReaderPage, onRetry: (ReaderPage) -> Unit, onTap: (Offset) -> Unit) {
    if (page.state is PageState.Ready) {
        ZoomableAsyncImage(
            model = page.image,
            contentDescription = "Page ${page.index + 1}",
            state = rememberZoomableImageState(rememberZoomableState(ZoomSpec(maxZoomFactor = 4f))),
            onClick = onTap,
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        Box(Modifier.fillMaxSize().zoomable(rememberZoomableState(), onClick = onTap), Alignment.Center) {
            Arriving(page, onRetry, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun DoublePage(pages: List<ReaderPage>, onRetry: (ReaderPage) -> Unit, onTap: (Offset) -> Unit) {
    val context = LocalContext.current
    BoxWithConstraints {
        val target = Size((constraints.maxWidth * 0.8f).toInt(), Int.MAX_VALUE / 2)
        Row(Modifier.fillMaxSize().zoomable(rememberZoomableState(ZoomSpec(maxZoomFactor = 3f)), onClick = onTap)) {
            pages.forEachIndexed { i, page ->
                Box(Modifier.weight(1f).fillMaxHeight(), Alignment.Center) {
                    if (page.state is PageState.Ready) {
                        AsyncImage(
                            model = remember(page, target) {
                                ImageRequest.Builder(context).data(page.image).size(target).build()
                            },
                            contentDescription = "Page ${page.index + 1}",
                            // Pages meet at the spine.
                            alignment = if (i == 0) Alignment.CenterEnd else Alignment.CenterStart,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Arriving(page, onRetry, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

/** A page on its way: the rows that have arrived, and a ring that says how much is left. */
@Composable
private fun Arriving(page: ReaderPage, onRetry: (ReaderPage) -> Unit, modifier: Modifier) {
    Box(modifier, Alignment.Center) {
        page.preview?.let { image ->
            Image(
                image, null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
        when (val state = page.state) {
            is PageState.Failed -> Column(
                Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Page ${page.index + 1} did not load", style = MaterialTheme.typography.titleMediumEmphasized)
                Text(
                    state.reason, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(onClick = { onRetry(page) }, shapes = ButtonDefaults.shapes()) { Text("Try again") }
            }
            else -> if (page.progress > 0f) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f)) {
                    Box(Modifier.padding(10.dp), Alignment.Center) {
                        CircularWavyProgressIndicator(progress = { page.progress }, Modifier.size(56.dp))
                        Text("${(page.progress * 100).toInt()}", style = MaterialTheme.typography.labelMediumEmphasized)
                    }
                }
            } else {
                LoadingIndicator(Modifier.size(56.dp))
            }
        }
    }
}

/** Sits between two chapters while the next one is already on its way. */
@Composable
fun ChapterBreak(part: Part, attached: Boolean, error: String?, onRetry: () -> Unit, onClose: () -> Unit) {
    Column(
        Modifier.padding(32.dp).widthIn(max = 420.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Finished", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(
            part.chapter.name, style = MaterialTheme.typography.titleLargeEmphasized,
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(20.dp))
        val next = part.next
        if (next != null) {
            Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
                Row(
                    Modifier.padding(20.dp, 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f, fill = false)) {
                        Text("Next", style = MaterialTheme.typography.labelMedium)
                        Text(
                            next.name, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    when {
                        attached -> Symbol(R.drawable.ic_swipe_down)
                        error == null -> LoadingIndicator(Modifier.size(36.dp))
                    }
                }
            }
            if (!attached && error != null) {
                Text(
                    error, Modifier.padding(12.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onRetry, shapes = ButtonDefaults.shapes()) { Text("Try again") }
            }
        } else {
            Text("You are all caught up.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            FilledTonalButton(onClick = onClose, shapes = ButtonDefaults.shapes()) { Text("Back to chapters") }
        }
    }
}
