package app.komanoki.ui.reader

import androidx.compose.material3.SliderDefaults
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.ReaderMode
import app.komanoki.data.enumOr
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.theme.CoverTheme
import app.komanoki.ui.theme.LocalSettings
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** How the chrome moves the content, whichever layout is active. */
private class Mover(val step: (Int) -> Unit, val jump: (Int) -> Unit)

@Composable
fun ReaderScreen(chapterId: Long, seed: Int?, back: () -> Unit) {
    val container = LocalContainer.current
    val vm = viewModel(key = "reader") { ReaderViewModel(container, createSavedStateHandle(), chapterId) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val settings = LocalSettings.current
    var chrome by rememberSaveable { mutableStateOf(true) }
    var sheet by remember { mutableStateOf(false) }
    var mover by remember { mutableStateOf<Mover?>(null) }
    val focus = remember { FocusRequester() }

    Immersive(hideBars = !chrome, keepOn = settings.keepScreenOn)
    LaunchedEffect(Unit) { focus.requestFocus() }
    // Get out of the way as soon as the pages arrive.
    LaunchedEffect(ui.chapter?.id, ui.loading) {
        if (!ui.loading && ui.error == null) {
            kotlinx.coroutines.delay(1_400)
            chrome = false
        }
    }

    CoverTheme(seed) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .focusRequester(focus)
                    .focusable()
                    .onPreviewKeyEvent { event ->
                        val rtl = ui.mode == ReaderMode.RightToLeft
                        val step = when (event.key) {
                            Key.VolumeDown, Key.PageDown, Key.Spacebar, Key.DirectionDown -> 1
                            Key.VolumeUp, Key.PageUp, Key.DirectionUp -> -1
                            Key.DirectionRight -> if (rtl) -1 else 1
                            Key.DirectionLeft -> if (rtl) 1 else -1
                            else -> return@onPreviewKeyEvent false
                        }
                        // While the controls are up, volume keys change the volume and arrows move focus.
                        if (chrome) return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyDown) mover?.step?.invoke(step)
                        true
                    },
            ) {
                val double = settings.twoPages && maxWidth >= 840.dp && maxWidth > maxHeight
                val widthPx = constraints.maxWidth
                when {
                    ui.error != null -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                        Message(
                            R.drawable.ic_cloud_off, "This chapter did not open", ui.error!!,
                            action = "Try again", onAction = { ui.chapter?.let { vm.load(it.id) } ?: vm.load(chapterId) },
                        )
                    }
                    ui.loading || ui.pages.isEmpty() -> Loading()
                    else -> key(ui.chapter?.id, ui.mode, double) {
                        Content(ui, vm, double, widthPx, { mover = it }, { chrome = !chrome }, back)
                    }
                }
                Chrome(chrome || ui.loading || ui.error != null, ui, vm, { mover }, { sheet = true }, back)
            }
        }
        if (sheet) ModeSheet(ui, vm::setMode) { sheet = false }
    }
}

@Composable
private fun Content(
    ui: ReaderUi,
    vm: ReaderViewModel,
    double: Boolean,
    widthPx: Int,
    setMover: (Mover) -> Unit,
    toggleChrome: () -> Unit,
    back: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    // Where the reader is now, not where the chapter opened: this runs again after a rotation,
    // an unfold or a mode change.
    val start = remember { Snapshot.withoutReadObservation { vm.page } }
    val end: @Composable () -> Unit = { ChapterEnd(ui, { vm.next() }, back) }

    if (ui.mode == ReaderMode.LongStrip) {
        // Not saveable on purpose. Rows are bands, and how many there are depends on which pages have
        // loaded, so a restored row number could point at a different page.
        val list = remember {
            LazyListState(Snapshot.withoutReadObservation { bandsOf(ui.pages).indexOfFirst { it.page.index == start } }.coerceAtLeast(0))
        }
        DisposableEffect(list) {
            setMover(
                Mover(
                    step = { scope.launch { list.animateScrollBy(it * list.layoutInfo.viewportSize.height * 0.8f) } },
                    jump = { page ->
                        // Pages before this one may already be split, so look the band up by page.
                        val index = bandsOf(ui.pages).indexOfFirst { it.page.index == page }
                        scope.launch { list.scrollToItem(index.coerceAtLeast(0)) }
                    },
                ),
            )
            onDispose {}
        }
        LongStrip(ui.pages, list, vm::onPage, vm::retry, { toggleChrome() }, end)
    } else {
        val spreads = remember(ui.pages, double) { spreads(ui.pages.size, double) }
        val pager = rememberPagerState(
            initialPage = spreads.indexOfFirst { start in it }.coerceAtLeast(0),
        ) { spreads.size + 1 }
        val rtl = ui.mode == ReaderMode.RightToLeft
        val step: (Int) -> Unit = {
            scope.launch { pager.animateScrollToPage((pager.currentPage + it).coerceIn(0, spreads.size)) }
        }
        DisposableEffect(pager) {
            setMover(
                Mover(
                    step = step,
                    jump = { page -> scope.launch { pager.scrollToPage(spreads.indexOfFirst { page in it }.coerceAtLeast(0)) } },
                ),
            )
            onDispose {}
        }
        Paged(
            ui.pages, spreads, pager, rtl, vm::onPage, vm::retry,
            onTap = { at ->
                val zone = at.x / widthPx
                when {
                    zone < 0.28f -> step(if (rtl) 1 else -1)
                    zone > 0.72f -> step(if (rtl) -1 else 1)
                    else -> toggleChrome()
                }
            },
            end = end,
        )
    }
}

@Composable
private fun Chrome(
    visible: Boolean,
    ui: ReaderUi,
    vm: ReaderViewModel,
    mover: () -> Mover?,
    openModes: () -> Unit,
    back: () -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible,
            Modifier.align(Alignment.TopCenter),
            enter = slideInVertically(motion.defaultSpatialSpec()) { -it } + fadeIn(motion.defaultEffectsSpec()),
            exit = slideOutVertically(motion.defaultSpatialSpec()) { -it } + fadeOut(motion.fastEffectsSpec()),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 3.dp,
                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp, 8.dp)
                    .widthIn(max = 640.dp).fillMaxWidth(),
            ) {
                Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = back, shapes = IconButtonDefaults.shapes()) {
                        Symbol(R.drawable.ic_arrow_back, "Close reader")
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        Text(
                            ui.chapter?.name.orEmpty(), style = MaterialTheme.typography.titleSmallEmphasized,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            ui.manga?.title.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = openModes, shapes = IconButtonDefaults.shapes()) {
                        Symbol(modeIcon(ui.mode), "Reading mode")
                    }
                }
            }
        }
        AnimatedVisibility(
            visible,
            Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(motion.defaultSpatialSpec()) { it } + fadeIn(motion.defaultEffectsSpec()),
            exit = slideOutVertically(motion.defaultSpatialSpec()) { it } + fadeOut(motion.fastEffectsSpec()),
        ) {
            HorizontalFloatingToolbar(
                expanded = true,
                colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
                modifier = Modifier.navigationBarsPadding().padding(12.dp, 16.dp).widthIn(max = 640.dp),
            ) {
                IconButton(onClick = vm::previous, enabled = ui.hasPrevious, shapes = IconButtonDefaults.shapes()) {
                    Symbol(R.drawable.ic_skip_previous, "Previous chapter")
                }
                PageSlider(ui, vm, mover, Modifier.weight(1f))
                IconButton(onClick = { vm.next() }, enabled = ui.next != null, shapes = IconButtonDefaults.shapes()) {
                    Symbol(R.drawable.ic_skip_next, "Next chapter")
                }
            }
        }
    }
}

@Composable
private fun PageSlider(ui: ReaderUi, vm: ReaderViewModel, mover: () -> Mover?, modifier: Modifier) {
    val count = ui.pages.size
    // While dragging, the thumb follows the finger; the reader jumps on release.
    var drag by remember(ui.chapter?.id) { mutableStateOf<Float?>(null) }
    val shown = drag?.roundToInt() ?: vm.page
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val direction = if (ui.mode == ReaderMode.RightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            Slider(
                value = (drag ?: vm.page.toFloat()).coerceIn(0f, (count - 1).coerceAtLeast(1).toFloat()),
                onValueChange = { drag = it },
                onValueChangeFinished = {
                    drag?.let { mover()?.jump?.invoke(it.roundToInt()) }
                    drag = null
                },
                valueRange = 0f..(count - 1).coerceAtLeast(1).toFloat(),
                enabled = count > 1,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    activeTrackColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    inactiveTrackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.24f),
                ),
                modifier = Modifier.weight(1f).semantics { contentDescription = "Page" },
            )
        }
        Text(
            if (count == 0) "–" else "${shown + 1}/$count",
            style = MaterialTheme.typography.labelLargeEmphasized,
            modifier = Modifier.semantics { contentDescription = "Page ${shown + 1} of $count" },
        )
    }
}

private fun modeIcon(mode: ReaderMode) = when (mode) {
    ReaderMode.LongStrip -> R.drawable.ic_view_day
    ReaderMode.LeftToRight -> R.drawable.ic_auto_stories
    ReaderMode.RightToLeft -> R.drawable.ic_menu_book
    ReaderMode.Auto -> R.drawable.ic_tune
}

@Composable
private fun ModeSheet(ui: ReaderUi, onSelect: (ReaderMode) -> Unit, onClose: () -> Unit) {
    val own = enumOr(ui.manga?.readerMode, ReaderMode.Auto)
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(
            Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            Text(
                "Reading mode", style = MaterialTheme.typography.headlineSmallEmphasized,
                modifier = Modifier.padding(start = 8.dp, bottom = 12.dp),
            )
            ReaderMode.entries.forEachIndexed { i, mode ->
                SegmentedListItem(
                    selected = mode == own,
                    onClick = { onSelect(mode); onClose() },
                    shapes = ListItemDefaults.segmentedShapes(i, ReaderMode.entries.size),
                    leadingContent = { Symbol(modeIcon(mode)) },
                    supportingContent = if (mode == ReaderMode.Auto) {
                        { Text("Uses your default, or picks from the genre") }
                    } else null,
                ) { Text(mode.label) }
            }
        }
    }
}

@Composable
private fun Immersive(hideBars: Boolean, keepOn: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val controller = remember(window) { WindowCompat.getInsetsController(window, window.decorView) }
    LaunchedEffect(hideBars) {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hideBars) controller.hide(WindowInsetsCompat.Type.systemBars())
        else controller.show(WindowInsetsCompat.Type.systemBars())
    }
    DisposableEffect(window, keepOn) {
        if (keepOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    DisposableEffect(window) { onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) } }
}
