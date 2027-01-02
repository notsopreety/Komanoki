package app.komanoki.ui.reader

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import me.saket.telephoto.zoomable.ZoomableState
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
import androidx.compose.foundation.pager.VerticalPager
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
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.komanoki.R
import androidx.compose.ui.AbsoluteAlignment
import app.komanoki.data.Fit
import app.komanoki.data.PageTurn
import app.komanoki.ui.components.Symbol
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import coil3.size.Size
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.add
import me.saket.telephoto.zoomable.ZoomSpec
import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage
import me.saket.telephoto.zoomable.rememberZoomableImageState
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.zoomable.zoomable
import uy.kohesive.injekt.api.get

/** The picture the zoom buttons act on. */
class ZoomTarget { var state: ZoomableState? by mutableStateOf(null) }
val LocalZoomTarget = staticCompositionLocalOf { ZoomTarget() }

@Composable
private fun Aimed(state: ZoomableState, active: Boolean) {
    val target = LocalZoomTarget.current
    DisposableEffect(state, active) {
        if (active) target.state = state
        onDispose { if (target.state === state) target.state = null }
    }
}

/** Rubbing sideways over a picture, back and forth, asks to be rid of it. */
private fun Modifier.rubbed(onRub: () -> Unit) = pointerInput(onRub) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val reach = 36.dp.toPx()
        var edge = down.position.x
        var way = 0
        var turns = 0
        var drift = 0f
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.size > 1) return@awaitEachGesture
            val p = event.changes.first()
            if (!p.pressed) return@awaitEachGesture
            drift = maxOf(drift, kotlin.math.abs(p.position.y - down.position.y))
            if (drift > reach * 3) return@awaitEachGesture
            val d = p.position.x - edge
            when {
                way >= 0 && d > 0 || way <= 0 && d < 0 -> if (way != 0 || kotlin.math.abs(d) > reach) { edge = p.position.x; if (way == 0) way = if (d > 0) 1 else -1 }
                kotlin.math.abs(d) > reach -> { way = -way; edge = p.position.x; turns++ }
            }
            // From the second turn on this is no scroll any more.
            if (turns >= 2) p.consume()
            if (turns >= 4) { onRub(); return@awaitEachGesture }
        }
    }
}

/** A row of the long strip: a band of a page, or the break after a chapter. */
sealed interface Cell {
    val key: String
}

/** [bottom] is 0 until the page has arrived. */
data class Band(val page: ReaderPage, val slice: Int, val top: Int, val bottom: Int, val width: Int, val left: Int = 0) : Cell {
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
            if (state is PageState.Hidden) continue
            if (state !is PageState.Ready) {
                add(Band(page, 0, 0, 0, 0))
                continue
            }
            val x = state.crop?.left ?: 0
            val y = state.crop?.top ?: 0
            val width = state.crop?.width() ?: state.width
            val height = state.crop?.height() ?: state.height
            val target = (width * 1.6f).coerceAtLeast(1f)
            val count = ceil(height / target).toInt().coerceAtLeast(1)
            val step = height / count.toFloat()
            repeat(count) { i ->
                add(Band(page, i, y + (i * step).roundToInt(), y + ((i + 1) * step).roundToInt(), width, x))
            }
        }
        add(Break(part))
    }
}

@Composable
fun LongStrip(
    cells: List<Cell>,
    list: LazyListState,
    sidePadding: Int,
    gaps: Boolean,
    canZoom: Boolean,
    onRub: ((ReaderPage) -> Unit)?,
    onHold: (Offset) -> Unit,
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
    val zoom = rememberZoomableState(ZoomSpec(maxZoomFactor = if (canZoom) 3f else 1f))
    Aimed(zoom, canZoom)
    LazyColumn(
        state = list,
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxSize().zoomable(zoom, onClick = onTap, onLongClick = onHold),
    ) {
        items(cells, key = { it.key }, contentType = { if (it is Band) it.bottom > 0 else null }) { cell ->
            // On tablets a strip at full width would be enormous.
            val gap = if (gaps && cell is Band && cell.slice == 0) 12.dp else 0.dp
            Box(Modifier.padding(top = gap).widthIn(max = 720.dp).fillMaxWidth(1f - sidePadding / 50f)) {
                when {
                    cell is Break -> Box(Modifier.fillMaxWidth().heightIn(min = 320.dp), Alignment.Center) { chapterBreak(cell.part) }
                    cell is Band && cell.bottom > 0 -> if (onRub == null) BandImage(cell) else Box(Modifier.rubbed(remember(cell.page) { { onRub(cell.page) } })) { BandImage(cell) }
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
                .data(band.page.image.copy(top = band.top, bottom = band.bottom, left = band.left, right = band.left + band.width))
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
data class Leaf(val part: Part, val pages: List<ReaderPage>, val half: Int = 0) {
    val key get() = pages.firstOrNull()?.let { it.key + if (half == 2) ":2" else "" } ?: "break:${part.chapter.id}"
}

/** The first page of a chapter stands alone so facing pages line up as in print. */
fun leavesOf(parts: List<Part>, double: Boolean, split: Boolean = false): List<Leaf> = parts.flatMap { part ->
    val shown = part.pages.filter { it.state !is PageState.Hidden }
    if (split && !double) return@flatMap shown.flatMap { page ->
        val s = page.state
        // A double page read on a narrow screen becomes two, in reading order.
        if (s is PageState.Ready && s.width > s.height * 1.1f) listOf(Leaf(part, listOf(page), 1), Leaf(part, listOf(page), 2)) else listOf(Leaf(part, listOf(page)))
    } + Leaf(part, emptyList())
    val groups = if (!double) shown.map(::listOf) else (listOf(shown.take(1)) + shown.drop(1).chunked(2)).filter { it.isNotEmpty() }
    groups.map { Leaf(part, it) } + Leaf(part, emptyList())
}

@Composable
fun Paged(
    leaves: List<Leaf>,
    pager: PagerState,
    rightToLeft: Boolean,
    vertical: Boolean,
    turn: PageTurn,
    fit: Fit,
    onHold: (Offset) -> Unit,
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
    val content: @Composable (Int) -> Unit = { i ->
        val leaf = leaves.getOrNull(i)
        if (leaf != null) Box(if (vertical) Modifier else Modifier.turned(pager, i, turn, rightToLeft)) { when (leaf.pages.size) {
            0 -> Box(Modifier.fillMaxSize(), Alignment.Center) { chapterBreak(leaf.part) }
            1 -> SinglePage(pager.settledPage == i, leaf.pages[0], leaf.half, rightToLeft, fit, onHold, onRetry, onTap)
            else -> DoublePage(pager.settledPage == i, if (rightToLeft) leaf.pages.reversed() else leaf.pages, onHold, onRetry, onTap)
        } }
    }
    val name: (Int) -> Any = { leaves.getOrNull(it)?.key ?: it }
    if (vertical) VerticalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = name) { content(it) }
    else HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, reverseLayout = rightToLeft, key = name) { i ->
        // The page being turned lies on top of the one it uncovers.
        Box(Modifier.zIndex(if (turn == PageTurn.Slide || turn == PageTurn.None) 0f else -i.toFloat())) { content(i) }
    }
}

/** Page turns other than sliding: pages stay put, and the leaving one folds over or fades. */
private fun Modifier.turned(pager: PagerState, index: Int, turn: PageTurn, rtl: Boolean): Modifier {
    if (turn != PageTurn.Curl && turn != PageTurn.Fade) return this
    val dir = if (rtl) -1 else 1
    fun away() = (pager.currentPage - index) + pager.currentPageOffsetFraction
    return graphicsLayer {
        translationX = away().coerceIn(-1f, 1f) * size.width * dir
        if (turn == PageTurn.Fade) alpha = (1f - away()).coerceIn(0f, 1f)
    }.then(
        if (turn == PageTurn.Fade) Modifier else Modifier.drawWithContent {
            val f = away()
            if (f <= 0f || f >= 1f) { if (f < 1f) drawContent(); return@drawWithContent }
            val w = size.width
            // The fold runs from the free edge to the spine; the flap behind it shows the page's back.
            val fold = if (rtl) w * f else w * (1f - f)
            val flap = (w * f * 0.55f).coerceAtMost(if (rtl) w - fold else fold)
            if (rtl) clipRect(left = fold) { this@drawWithContent.drawContent() } else clipRect(right = fold) { this@drawWithContent.drawContent() }
            val left = if (rtl) fold else fold - flap
            clipRect(left = left, right = left + flap) {
                scale(-1f, 1f, Offset(fold, 0f)) { this@drawWithContent.drawContent() }
                // Paper is not glass: only a hint of the print shows through.
                drawRect(Color(0xFFF4F1EA).copy(alpha = 0.82f), Offset(left, 0f), size.copy(width = flap))
                val shade = listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent, Color.Black.copy(alpha = 0.12f))
                drawRect(Brush.horizontalGradient(if (rtl) shade.reversed() else shade, left, left + flap), Offset(left, 0f), size.copy(width = flap))
            }
            // Shadow the flap casts on the page beside it, and on the page below.
            val cast = w * 0.05f
            if (rtl) {
                drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.25f), Color.Transparent), left + flap, left + flap + cast), Offset(left + flap, 0f), size.copy(width = cast))
                drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.3f)), fold - cast, fold), Offset(fold - cast, 0f), size.copy(width = cast))
            } else {
                drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.25f)), left - cast, left), Offset(left - cast, 0f), size.copy(width = cast))
                drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.3f), Color.Transparent), fold, fold + cast), Offset(fold, 0f), size.copy(width = cast))
            }
        },
    )
}

@Composable
private fun SinglePage(active: Boolean, page: ReaderPage, half: Int, rtl: Boolean, fit: Fit, onHold: (Offset) -> Unit, onRetry: (ReaderPage) -> Unit, onTap: (Offset) -> Unit) {
    val state = page.state
    if (state is PageState.Ready) {
        val crop = state.crop ?: android.graphics.Rect(0, 0, state.width, state.height)
        val image = when {
            half == 0 && state.crop == null -> page.image
            half == 0 -> page.image.copy(left = crop.left, right = crop.right, top = crop.top, bottom = crop.bottom)
            else -> {
                val middle = crop.centerX()
                val first = (half == 1) != rtl
                page.image.copy(left = if (first) crop.left else middle, right = if (first) middle else crop.right, top = crop.top, bottom = crop.bottom)
            }
        }
        val zoom = rememberZoomableState(ZoomSpec(maxZoomFactor = 4f))
        Aimed(zoom, active)
        ZoomableAsyncImage(
            model = image,
            contentDescription = "Page ${page.index + 1}",
            state = rememberZoomableImageState(zoom),
            onClick = onTap,
            onLongClick = onHold,
            // A page larger than the screen starts where reading starts.
            alignment = if (fit == Fit.Whole) Alignment.Center else AbsoluteAlignment.TopRight.takeIf { rtl } ?: AbsoluteAlignment.TopLeft,
            contentScale = when (fit) { Fit.Whole -> ContentScale.Fit; Fit.Width -> ContentScale.FillWidth; Fit.Height -> ContentScale.FillHeight },
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        Box(Modifier.fillMaxSize().zoomable(rememberZoomableState(), onClick = onTap, onLongClick = onHold), Alignment.Center) {
            Arriving(page, onRetry, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun DoublePage(active: Boolean, pages: List<ReaderPage>, onHold: (Offset) -> Unit, onRetry: (ReaderPage) -> Unit, onTap: (Offset) -> Unit) {
    val context = LocalContext.current
    BoxWithConstraints {
        val zoom = rememberZoomableState(ZoomSpec(maxZoomFactor = 3f))
        Aimed(zoom, active)
        val target = Size((constraints.maxWidth * 0.8f).toInt(), Int.MAX_VALUE / 2)
        Row(Modifier.fillMaxSize().zoomable(zoom, onClick = onTap, onLongClick = onHold)) {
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
