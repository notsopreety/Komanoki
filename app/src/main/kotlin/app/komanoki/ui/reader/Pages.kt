package app.komanoki.ui.reader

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.layout
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.komanoki.R
import app.komanoki.ui.components.Symbol
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Size
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.zoomable.zoomable
import kotlin.math.ceil
import kotlin.math.roundToInt

/** A band of a page in the long strip. [bottom] is 0 until the page size is known. */
data class Band(val page: ReaderPage, val part: Int, val top: Int, val bottom: Int, val width: Int) {
    val key get() = "${page.index}:$part"
}

/** Cuts tall pages into bands about one screen high. */
fun bandsOf(pages: List<ReaderPage>): List<Band> = buildList {
    for (page in pages) {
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
}

@Composable
fun LongStrip(
    pages: List<ReaderPage>,
    list: LazyListState,
    onPage: (Int) -> Unit,
    onRetry: (ReaderPage) -> Unit,
    onTap: (Offset) -> Unit,
    end: @Composable () -> Unit,
) {
    val bands by remember(pages) { derivedStateOf { bandsOf(pages) } }
    LaunchedEffect(pages, list) {
        snapshotFlow {
            val info = list.layoutInfo
            val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
            val last = info.visibleItemsInfo.lastOrNull()
            if (last?.key == "end") return@snapshotFlow pages.lastIndex
            info.visibleItemsInfo.lastOrNull { it.offset <= middle }?.key?.toString()?.substringBefore(':')?.toIntOrNull()
        }.collect { if (it != null) onPage(it) }
    }
    val zoom = rememberZoomableState(ZoomSpec(maxZoomFactor = 3f))
    LazyColumn(
        state = list,
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize().zoomable(zoom, onClick = onTap),
    ) {
        items(bands, key = { it.key }, contentType = { it.bottom > 0 }) { band ->
            // On tablets a strip at full width would be enormous.
            Box(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                if (band.bottom > 0) {
                    BandImage(band)
                } else {
                    PagePlaceholder(band.page, onRetry, Modifier.fillMaxWidth().aspectRatio(0.7f))
                }
            }
        }
        item(key = "end", contentType = "end") { Box(Modifier.fillMaxWidth().heightIn(min = 420.dp), Alignment.Center) { end() } }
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
            contentDescription = if (band.part == 0) "Page ${band.page.index + 1}" else null,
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

/** Groups pages into spreads. The first page stands alone so facing pages line up as in print. */
fun spreads(count: Int, double: Boolean): List<List<Int>> =
    if (!double) List(count) { listOf(it) }
    else if (count == 0) emptyList()
    else listOf(listOf(0)) + (1 until count).chunked(2)

@Composable
fun Paged(
    pages: List<ReaderPage>,
    spreads: List<List<Int>>,
    pager: PagerState,
    rightToLeft: Boolean,
    onPage: (Int) -> Unit,
    onRetry: (ReaderPage) -> Unit,
    onTap: (Offset) -> Unit,
    end: @Composable () -> Unit,
) {
    LaunchedEffect(pager, spreads) {
        snapshotFlow { pager.currentPage }.collect { onPage(spreads.getOrNull(it)?.last() ?: pages.lastIndex) }
    }
    HorizontalPager(
        state = pager,
        reverseLayout = rightToLeft,
        beyondViewportPageCount = 1,
        key = { if (it < spreads.size) spreads[it].first() else -1 },
        modifier = Modifier.fillMaxSize(),
    ) { i ->
        val spread = spreads.getOrNull(i)
        when {
            spread == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { end() }
            spread.size == 1 -> SinglePage(pages[spread[0]], onRetry, onTap)
            else -> DoublePage(spread.map { pages[it] }.let { if (rightToLeft) it.reversed() else it }, onRetry, onTap)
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
        val zoom = rememberZoomableState()
        Box(Modifier.fillMaxSize().zoomable(zoom, onClick = onTap), Alignment.Center) {
            PagePlaceholder(page, onRetry, Modifier.fillMaxSize())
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
                        PagePlaceholder(page, onRetry, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

@Composable
private fun PagePlaceholder(page: ReaderPage, onRetry: (ReaderPage) -> Unit, modifier: Modifier) {
    Box(modifier, Alignment.Center) {
        when (val state = page.state) {
            is PageState.Failed -> Column(
                Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    "Page ${page.index + 1} did not load", style = MaterialTheme.typography.titleMediumEmphasized,
                )
                Text(
                    state.reason, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(onClick = { onRetry(page) }, shapes = ButtonDefaults.shapes()) { Text("Try again") }
            }
            else -> {
                val progress by page.source.progressFlow.collectAsStateWithLifecycle()
                if (progress > 0) CircularWavyProgressIndicator(progress = { progress / 100f }, Modifier.size(56.dp))
                else LoadingIndicator(Modifier.size(56.dp))
            }
        }
    }
}

@Composable
fun ChapterEnd(ui: ReaderUi, onNext: () -> Unit, onClose: () -> Unit) {
    Column(
        Modifier.padding(32.dp).widthIn(max = 420.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Finished", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(
            ui.chapter?.name.orEmpty(), style = MaterialTheme.typography.headlineMediumEmphasized,
            textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(24.dp))
        val size = ButtonDefaults.LargeContainerHeight
        if (ui.next != null) {
            Button(
                onClick = onNext,
                shapes = ButtonDefaults.shapesFor(size),
                contentPadding = ButtonDefaults.contentPaddingFor(size),
                modifier = Modifier.heightIn(min = size),
            ) {
                Text(ui.next.name, style = ButtonDefaults.textStyleFor(size), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Symbol(R.drawable.ic_skip_next, "Next chapter", Modifier.padding(start = 12.dp).size(ButtonDefaults.iconSizeFor(size)))
            }
        } else {
            Text(
                "You are all caught up.", style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            FilledTonalButton(onClick = onClose, shapes = ButtonDefaults.shapes()) { Text("Back to chapters") }
        }
    }
}
