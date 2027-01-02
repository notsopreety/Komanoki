package app.komanoki.ui.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.runtime.rememberCoroutineScope
import app.komanoki.ui.theme.LocalSettings
import kotlinx.coroutines.launch
import android.content.Context
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.komanoki.R
import app.komanoki.data.AppSettings
import app.komanoki.data.ReaderMode
import app.komanoki.ui.components.Symbol
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop

/** Chapter, page, clock and battery in one thin line. */
@Composable
fun InfoBar(vm: ReaderViewModel, modifier: Modifier) {
    val context = LocalContext.current
    val now by produceState("" to 0) {
        val battery = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        while (true) {
            value = DateFormat.getTimeFormat(context).format(Date()) to battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            delay(20_000)
        }
    }
    val part = vm.part ?: return
    val page = (vm.current?.index ?: 0) + 1
    Row(modifier.fillMaxWidth().background(Color.Black.copy(alpha = if (LocalSettings.current.infoBarClear) 0f else 0.55f)).padding(16.dp, 3.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        val style = MaterialTheme.typography.labelSmall
        Text(part.chapter.name, Modifier.weight(1f), Color.White, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("$page / ${part.pages.size}", color = Color.White, style = style)
        Text("${page * 100 / part.pages.size.coerceAtLeast(1)} %", color = Color.White, style = style)
        Text(now.first, color = Color.White, style = style)
        if (now.second in 1..100) Text("${now.second} %", Modifier.semantics { contentDescription = "Battery ${now.second} percent" }, Color.White, style = style)
    }
}

/** Names the chapter for a moment when another one begins. */
@Composable
fun ChapterPopup(vm: ReaderViewModel, hidden: Boolean, modifier: Modifier) {
    val now = vm.part?.chapter
    var last by remember { mutableStateOf(now?.id) }
    var show by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(now?.id) {
        if (now != null && last != null && last != now.id) {
            show = now.name
            last = now.id
            delay(2_200)
            show = null
        } else if (now != null) last = now.id
    }
    val text = remember { mutableStateOf("") }
    show?.let { text.value = it }
    AnimatedVisibility(show != null && !hidden, modifier, enter = fadeIn() + scaleIn(initialScale = 0.9f), exit = fadeOut()) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface) {
            Text(text.value, Modifier.padding(20.dp, 10.dp), style = MaterialTheme.typography.titleSmallEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Zooming with one thumb. */
@Composable
fun ZoomButtons(target: ZoomTarget, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val state = target.state ?: return
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        FilledTonalIconButton({ scope.launch { state.zoomBy(1.5f) } }, shapes = IconButtonDefaults.shapes()) { Symbol(R.drawable.ic_add, "Zoom in") }
        FilledTonalIconButton({ scope.launch { state.zoomBy(1 / 1.5f) } }, shapes = IconButtonDefaults.shapes()) { Symbol(R.drawable.ic_remove, "Zoom out") }
    }
}

/** Blanks the screen for a moment every few pages, which clears the shadows e-ink leaves behind. */
@Composable
fun Flash(s: AppSettings, vm: ReaderViewModel) {
    if (s.flashEvery <= 0) return
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(s.flashEvery) {
        var turns = 0
        snapshotFlow { vm.current?.key }.drop(1).collect {
            if (++turns % s.flashEvery == 0) { on = true; delay(140); on = false }
        }
    }
    if (on) Box(Modifier.fillMaxSize().background(if (s.flashWhite) Color.White else Color.Black))
}

/** All pages of the chapter at a glance. */
@Composable
fun Overview(vm: ReaderViewModel, close: () -> Unit, jump: (ReaderPage) -> Unit) {
    val part = vm.part ?: return
    val marks by vm.marks.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val here = vm.current
    ModalBottomSheet(close) {
        Text(part.chapter.name, Modifier.padding(24.dp, 0.dp, 24.dp, 12.dp), style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
        LazyVerticalGrid(
            GridCells.Adaptive(96.dp), state = rememberLazyGridState(((here?.index ?: 0) - 3).coerceAtLeast(0)),
            contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(part.pages.filter { it.state !is PageState.Hidden }, key = { it.index }) { page ->
                val current = page === here
                Surface(
                    { close(); jump(page) }, Modifier.semantics { contentDescription = "Page ${page.index + 1}" }, shape = MaterialTheme.shapes.medium,
                    color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    Column(Modifier.padding(if (current) 4.dp else 0.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.aspectRatio(0.7f).clip(MaterialTheme.shapes.medium)) {
                            AsyncImage(remember(page) { ImageRequest.Builder(context).data(page.image).size(coil3.size.Size(240, 340)).build() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                            if (page.index in marks) Symbol(R.drawable.ic_bookmark_fill, "Bookmarked", Modifier.align(Alignment.TopEnd).padding(4.dp).background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.small).size(20.dp))
                        }
                        Text("${page.index + 1}", Modifier.padding(2.dp), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

/** Pulling on past the first page opens the chapter before it, at its end. */
fun Modifier.pullBack(mode: ReaderMode, vm: ReaderViewModel): Modifier = composed {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val previous by rememberUpdatedState(vm.part?.previous.takeIf { vm.part === ui.parts.firstOrNull() })
    var pulled by remember { mutableFloatStateOf(0f) }
    val need = with(androidx.compose.ui.platform.LocalDensity.current) { 110.dp.toPx() }
    val touch = LocalHapticFeedback.current
    val sideways = mode == ReaderMode.LeftToRight || mode == ReaderMode.RightToLeft
    val way = if (mode == ReaderMode.RightToLeft) -1 else 1
    val connection = remember(mode) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val d = if (sideways) available.x * way else available.y
                // Pushing back gives up the pull before anything scrolls.
                if (pulled <= 0f || d >= 0f) return Offset.Zero
                val used = maxOf(d, -pulled)
                pulled += used
                return if (sideways) Offset(used * way, 0f) else Offset(0f, used)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val d = if (sideways) available.x * way else available.y
                if (source != NestedScrollSource.UserInput || d <= 0f || previous == null) return Offset.Zero
                val was = pulled
                pulled += d * 0.6f
                if (was < need && pulled >= need) touch.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                return available
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val enough = pulled >= need
                val any = pulled > 0f
                pulled = 0f
                if (enough) vm.pulledBack()
                return if (any) available else Velocity.Zero
            }
        }
    }
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    val paper = MaterialTheme.colorScheme.primaryContainer
    val style = MaterialTheme.typography.labelLargeEmphasized
    val measurer = rememberTextMeasurer()
    nestedScroll(connection).drawWithContent {
        drawContent()
        if (pulled > 8f) previous?.let { chapter ->
            val text = measurer.measure((if (pulled >= need) "Let go for " else "Pull for ") + chapter.name, style, TextOverflow.Ellipsis, maxLines = 1, constraints = androidx.compose.ui.unit.Constraints(maxWidth = (size.width * 0.7f).toInt()))
            val pad = 20.dp.toPx()
            val box = Size(text.size.width + pad * 2, text.size.height + pad)
            val at = Offset((size.width - box.width) / 2, -box.height + (pulled / need).coerceAtMost(1f) * (box.height + 48.dp.toPx()))
            drawRoundRect(paper, at, box, CornerRadius(box.height / 2))
            drawText(text, ink, at + Offset(pad, pad / 2))
        }
    }
}
