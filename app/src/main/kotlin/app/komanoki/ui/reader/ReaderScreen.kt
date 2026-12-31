package app.komanoki.ui.reader

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.komanoki.Container
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.AppSettings
import app.komanoki.data.Manga
import app.komanoki.data.PageBackground
import app.komanoki.data.PageTint
import app.komanoki.data.PageTurn
import app.komanoki.data.ReaderMode
import app.komanoki.data.TapZones
import app.komanoki.data.Turn
import app.komanoki.data.enumOr
import app.komanoki.data.friendly
import app.komanoki.image.PageImage
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.ChoiceStrip
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SwitchLine
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.rowColors
import app.komanoki.ui.theme.CoverTheme
import app.komanoki.ui.theme.LocalSettings
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.put
import uy.kohesive.injekt.api.get

/** How the chrome moves the content, whichever layout is active. */
private class Mover(val step: (Int) -> Unit, val jump: (ReaderPage) -> Unit)

@Composable
fun ReaderScreen(chapterId: Long, seed: Int?, back: () -> Unit) {
    val container = LocalContainer.current
    val vm = viewModel(key = "reader") { ReaderViewModel(container, createSavedStateHandle(), chapterId) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val settings = LocalSettings.current
    var chrome by rememberSaveable { mutableStateOf(true) }
    var sheet by remember { mutableStateOf(false) }
    var rolling by remember { mutableStateOf(false) }
    var mover by remember { mutableStateOf<Mover?>(null) }
    val focus = remember { FocusRequester() }

    Immersive(hideBars = !chrome, keepOn = settings.keepScreenOn || rolling, turn = settings.turn)
    LaunchedEffect(Unit) { focus.requestFocus() }
    // Get out of the way as soon as the pages arrive.
    LaunchedEffect(ui.loading) {
        if (!ui.loading && ui.error == null) {
            delay(1_400)
            chrome = false
        }
    }

    CoverTheme(seed) {
        val back0 = when (settings.background) {
            PageBackground.Theme -> MaterialTheme.colorScheme.surfaceContainerLowest
            PageBackground.Black -> Color.Black
            PageBackground.Grey -> Color(0xFF26272B)
            PageBackground.White -> Color.White
        }
        Surface(Modifier.fillMaxSize(), color = back0, contentColor = if (back0.luminance() > 0.5f) Color(0xFF1B1B1B) else Color(0xFFE8E8EC)) {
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
                        if (!settings.volumeKeys && (event.key == Key.VolumeDown || event.key == Key.VolumeUp)) return@onPreviewKeyEvent false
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
                            action = "Try again", onAction = vm::reopen,
                        )
                    }
                    ui.loading || ui.parts.isEmpty() -> Loading()
                    // Opening another chapter starts a new flow; attaching one does not.
                    else -> key(ui.parts.first().chapter.id, ui.mode, double) {
                        Box(Modifier.fillMaxSize().tinted(settings.tint)) {
                            Content(ui, vm, double, widthPx, rolling, settings.scrollSpeed, { mover = it }, {
                                if (rolling) rolling = false else chrome = !chrome
                            }, back)
                        }
                    }
                }
                if (settings.dim > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = settings.dim * 0.8f)))
                if (!chrome && settings.pageNumber && !ui.loading) vm.part?.let { p ->
                    Text(
                        "${(vm.current?.index ?: 0) + 1} / ${p.pages.size}", Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape).padding(10.dp, 2.dp),
                        color = Color.White, style = MaterialTheme.typography.labelSmall,
                    )
                }
                Chrome(
                    chrome || ui.loading || ui.error != null, ui, vm, { mover }, { sheet = true }, back,
                    rolling = rolling, roll = { rolling = it; if (it) chrome = false },
                )
            }
        }
        if (sheet) ReaderSheet(ui, vm, container) { sheet = false }
    }
}

@Composable
private fun Content(
    ui: ReaderUi,
    vm: ReaderViewModel,
    double: Boolean,
    widthPx: Int,
    rolling: Boolean,
    speed: Float,
    setMover: (Mover) -> Unit,
    toggleChrome: () -> Unit,
    back: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    // Where the reader is now, not where the chapter opened: this runs again after a rotation,
    // an unfold or a mode change.
    val start = remember { Snapshot.withoutReadObservation { vm.current } }
    val chapterBreak: @Composable (Part) -> Unit = { part ->
        ChapterBreak(part, attached = part !== ui.parts.last(), error = ui.nextError, onRetry = vm::attachNext, onClose = back)
    }

    if (ui.mode == ReaderMode.LongStrip) {
        val cells by remember(ui.parts) { derivedStateOf { cellsOf(ui.parts) } }
        val latest by rememberUpdatedState(cells)
        // Not saveable on purpose. Rows are bands, and how many there are depends on which pages have
        // loaded, so a restored row number could point at a different page.
        val list = remember {
            LazyListState(Snapshot.withoutReadObservation { cells.indexOfFirst { it is Band && it.page === start } }.coerceAtLeast(0))
        }
        DisposableEffect(list) {
            setMover(
                Mover(
                    step = { scope.launch { list.animateScrollBy(it * list.layoutInfo.viewportSize.height * 0.8f) } },
                    jump = { page ->
                        scope.launch { list.scrollToItem(latest.indexOfFirst { it is Band && it.page === page }.coerceAtLeast(0)) }
                    },
                ),
            )
            onDispose {}
        }
        val pace = with(LocalDensity.current) { (20 + 260 * speed).dp.toPx() }
        LaunchedEffect(rolling, pace) {
            if (!rolling) return@LaunchedEffect
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                // Hold still while the page on screen is still loading.
                if (vm.current?.state is PageState.Ready) list.scrollBy(pace * (now - last) / 1_000_000_000f)
                last = now
            }
        }
        val s = LocalSettings.current
        LongStrip(cells, list, s.sidePadding, s.stripGaps, vm::onPage, vm::retry, { at ->
            // On a strip, taps only turn when the user picked zones that reach over the middle.
            val by = if (rolling || s.tapZones == TapZones.Sides || s.tapZones == TapZones.Edges) 0 else zone(s, at, widthPx, list.layoutInfo.viewportSize.height, false)
            if (by == 0) toggleChrome() else scope.launch { list.animateScrollBy(by * list.layoutInfo.viewportSize.height * 0.8f) }
        }, chapterBreak)
    } else {
        val s = LocalSettings.current
        val leaves by remember(ui.parts, double, s.splitWide) { derivedStateOf { leavesOf(ui.parts, double, s.splitWide) } }
        val latest by rememberUpdatedState(leaves)
        val pager = rememberPagerState(initialPage = leaves.indexOfFirst { start in it.pages }.coerceAtLeast(0)) { latest.size }
        val rtl = ui.mode == ReaderMode.RightToLeft
        val step: (Int) -> Unit = {
            val to = (pager.currentPage + it).coerceIn(0, latest.lastIndex)
            scope.launch { if (s.pageTurn == PageTurn.None) pager.scrollToPage(to) else pager.animateScrollToPage(to, animationSpec = if (s.pageTurn == PageTurn.Curl) tween(420) else spring(stiffness = Spring.StiffnessMediumLow)) }
        }
        DisposableEffect(pager) {
            setMover(
                Mover(step) { page -> scope.launch { pager.scrollToPage(latest.indexOfFirst { page in it.pages }.coerceAtLeast(0)) } },
            )
            onDispose {}
        }
        LaunchedEffect(rolling, speed) {
            while (rolling) {
                delay((14_000 - 12_000 * speed).toLong())
                if (vm.current?.state is PageState.Ready) step(1)
            }
        }
        Paged(
            leaves, pager, rtl, ui.mode == ReaderMode.Vertical, s.pageTurn, vm::onPage, vm::retry,
            onTap = { at ->
                val by = if (rolling) 0 else zone(s, at, widthPx, pager.layoutInfo.viewportSize.height, rtl)
                if (by == 0) toggleChrome() else step(by)
            },
            chapterBreak = chapterBreak,
        )
    }
}

@Composable
private fun Chrome(
    visible: Boolean,
    ui: ReaderUi,
    vm: ReaderViewModel,
    mover: () -> Mover?,
    openSheet: () -> Unit,
    back: () -> Unit,
    rolling: Boolean,
    roll: (Boolean) -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    val part = vm.part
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
                            part?.chapter?.name.orEmpty(), style = MaterialTheme.typography.titleSmallEmphasized,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            ui.manga?.title.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconToggleButton(rolling, roll, shapes = IconButtonDefaults.toggleableShapes()) {
                        Symbol(R.drawable.ic_swipe_down, "Scroll by itself")
                    }
                    IconButton(onClick = openSheet, shapes = IconButtonDefaults.shapes()) {
                        Symbol(R.drawable.ic_tune, "Reader options")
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
                IconButton(onClick = { vm.previous() }, enabled = part?.previous != null, shapes = IconButtonDefaults.shapes()) {
                    Symbol(R.drawable.ic_skip_previous, "Previous chapter")
                }
                PageSlider(part, ui.mode == ReaderMode.RightToLeft, vm, mover, Modifier.weight(1f))
                IconButton(onClick = { vm.next() }, enabled = part?.next != null, shapes = IconButtonDefaults.shapes()) {
                    Symbol(R.drawable.ic_skip_next, "Next chapter")
                }
            }
        }
    }
}

/** Works like a video's seek bar: the lighter stretch shows what is already on the device. */
@Composable
private fun PageSlider(part: Part?, rtl: Boolean, vm: ReaderViewModel, mover: () -> Mover?, modifier: Modifier) {
    val pages = part?.pages.orEmpty()
    val last = pages.lastIndex.coerceAtLeast(1)
    val here = vm.current?.index ?: 0
    // While dragging, the thumb follows the finger; the reader jumps on release.
    var drag by remember(part) { mutableStateOf<Float?>(null) }
    val shown = drag?.roundToInt() ?: here
    val ink = MaterialTheme.colorScheme.onPrimaryContainer
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            val slider = remember(last) { SliderState(here.toFloat(), trackRange = 0f..last.toFloat()) }
            slider.value = (drag ?: here.toFloat()).coerceIn(0f, last.toFloat())
            Slider(
                state = slider,
                onValueChange = { drag = it },
                onValueChangeFinished = {
                    drag?.let { pages.getOrNull(it.roundToInt())?.let { page -> mover()?.jump?.invoke(page) } }
                    drag = null
                },
                enabled = pages.size > 1,
                colors = SliderDefaults.colors(thumbColor = ink),
                track = { state ->
                    Canvas(Modifier.fillMaxWidth().height(12.dp)) {
                        val done = (state.value / last).coerceIn(0f, 1f)
                        val gap = 6.dp.toPx()
                        val flip = layoutDirection == LayoutDirection.Rtl
                        fun bar(from: Float, to: Float, alpha: Float) {
                            if (to <= from) return
                            val x = if (flip) size.width - to else from
                            drawRoundRect(ink, Offset(x, 0f), Size(to - from, size.height), CornerRadius(size.height / 2), alpha = alpha)
                        }
                        val thumb = size.width * done
                        bar(thumb + gap, size.width, 0.16f)
                        val cell = size.width / pages.size.coerceAtLeast(1)
                        var run = -1
                        for (i in 0..pages.size) {
                            val loaded = pages.getOrNull(i)?.state is PageState.Ready
                            if (loaded && run < 0) run = i
                            if (!loaded && run >= 0) {
                                bar(maxOf(run * cell, thumb + gap), i * cell, 0.32f)
                                run = -1
                            }
                        }
                        bar(0f, thumb - gap, 1f)
                    }
                },
                modifier = Modifier.weight(1f).semantics { contentDescription = "Page" },
            )
        }
        Text(
            if (pages.isEmpty()) "–" else "${shown + 1}/${pages.size}",
            style = MaterialTheme.typography.labelLargeEmphasized,
            modifier = Modifier.semantics { contentDescription = "Page ${shown + 1} of ${pages.size}" },
        )
    }
}

/** What a tap means: 1 goes on, -1 goes back, 0 shows the controls. */
private fun zone(s: AppSettings, at: Offset, width: Int, height: Int, rtl: Boolean): Int {
    val x = at.x / width.coerceAtLeast(1)
    val y = at.y / height.coerceAtLeast(1)
    // Sides follow the reading direction; zones that mean "on" by themselves do not.
    val sides = if (rtl) -1 else 1
    val by = when (s.tapZones) {
        TapZones.Off -> 0
        TapZones.Sides -> if (x < 0.28f) -sides else if (x > 0.72f) sides else 0
        TapZones.LShape -> if (y < 0.28f || (x < 0.28f && y < 0.72f)) -1 else if (y > 0.72f || x > 0.72f) 1 else 0
        TapZones.Kindle -> if (y < 0.15f) 0 else if (x < 0.3f) -1 else 1
        TapZones.Edges -> if (x < 0.28f || x > 0.72f) 1 else if (y > 0.72f) -1 else 0
    }
    return if (s.invertTaps) -by else by
}

private fun modeIcon(mode: ReaderMode) = when (mode) {
    ReaderMode.Vertical -> R.drawable.ic_swap_vert
    ReaderMode.LongStrip -> R.drawable.ic_view_day
    ReaderMode.LeftToRight -> R.drawable.ic_auto_stories
    ReaderMode.RightToLeft -> R.drawable.ic_menu_book
    ReaderMode.Auto -> R.drawable.ic_auto_awesome
}

@Composable
private fun ReaderSheet(ui: ReaderUi, vm: ReaderViewModel, c: Container, onClose: () -> Unit) {
    val own = enumOr(ui.manga?.readerMode, ReaderMode.Auto)
    val s = LocalSettings.current
    val context = LocalContext.current
    val page = vm.current
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Heading("Reading mode")
            Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                ReaderMode.entries.forEachIndexed { i, mode ->
                    SegmentedListItem(
                        selected = mode == own,
                        onClick = { vm.setMode(mode) },
                        shapes = ListItemDefaults.segmentedShapes(i, ReaderMode.entries.size),
                        colors = rowColors(),
                        leadingContent = { Symbol(modeIcon(mode)) },
                        supportingContent = if (mode == ReaderMode.Auto) {
                            { Text("Uses your default, or picks from the genre") }
                        } else null,
                    ) { Text(mode.label) }
                }
            }
            Heading("This device")
            ChoiceStrip(Turn.entries, s.turn, { c.settings.update { copy(turn = it) } }, { it.label })
            Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                SwitchLine("Crop borders", s.cropBorders, 0, 2) { v -> c.settings.update { copy(cropBorders = v) }; vm.reopen() }
                SwitchLine("Split wide pages", s.splitWide, 1, 2) { v -> c.settings.update { copy(splitWide = v) } }
            }
            Heading("Page turn")
            Choice(PageTurn.entries, s.pageTurn, { c.settings.update { copy(pageTurn = it) } }, { it.label })
            Heading("Background")
            Choice(PageBackground.entries, s.background, { c.settings.update { copy(background = it) } }, { it.label })
            Heading("Page colours")
            Choice(PageTint.entries, s.tint, { c.settings.update { copy(tint = it) } }, { it.label })
            Heading("Dim")
            Slider(s.dim, { c.settings.update { copy(dim = it) } }, Modifier.semantics { contentDescription = "Dim the page" })
            Heading("Self-scrolling speed")
            Slider(
                s.scrollSpeed, { c.settings.update { copy(scrollSpeed = it) } },
                Modifier.semantics { contentDescription = "Self-scrolling speed" },
            )
            if (page != null) {
                Heading("Page ${page.index + 1}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // The app scope: the file is written even if the sheet closes first.
                    FilledTonalButton({ onClose(); c.scope.launch { share(context, c, page.image) } }, shapes = ButtonDefaults.shapes()) {
                        Symbol(R.drawable.ic_share)
                        Text("Share", Modifier.padding(start = 8.dp))
                    }
                    FilledTonalButton({ onClose(); c.scope.launch { ui.manga?.let { m -> useAsCover(context, c, m, page.image) } } }, shapes = ButtonDefaults.shapes()) { Text("As cover") }
                    if (Build.VERSION.SDK_INT >= 29) {
                        FilledTonalButton({ onClose(); c.scope.launch { savePicture(context, c, page.image) } }, shapes = ButtonDefaults.shapes()) {
                            Symbol(R.drawable.ic_save)
                            Text("Save image", Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) = Text(
    text, style = MaterialTheme.typography.titleMediumEmphasized, modifier = Modifier.padding(start = 8.dp, top = 20.dp, bottom = 10.dp),
)

private suspend fun share(context: Context, c: Container, image: PageImage) = attempt(context) {
    val file = context.cacheDir.resolve("shared").apply { mkdirs() }.resolve("page-${image.index + 1}.jpg")
    c.images.page(image).use { held -> java.io.File(held.path).copyTo(file, overwrite = true) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).setType("image/*").putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

@androidx.annotation.RequiresApi(29)
private suspend fun savePicture(context: Context, c: Container, image: PageImage) = attempt(context) {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "komanoki-${image.chapterId}-${image.index + 1}")
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Komanoki")
    }
    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: error("Could not save")
    c.images.page(image).use { held ->
        val bitmap = android.graphics.BitmapFactory.decodeFile(held.path) ?: error("Could not decode this page")
        context.contentResolver.openOutputStream(uri)!!.use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, it) }
    }
    withContext(Dispatchers.Main) { Toast.makeText(context, "Saved to Pictures/Komanoki", Toast.LENGTH_SHORT).show() }
}

private suspend fun useAsCover(context: Context, c: Container, manga: Manga, image: PageImage) = attempt(context) {
    val file = context.filesDir.resolve("covers").apply { mkdirs() }.resolve("${manga.id}-${System.currentTimeMillis()}")
    c.images.page(image).use { java.io.File(it.path).copyTo(file, true) }
    c.db.manga().get(manga.id)?.let { row -> c.db.manga().update(row.copy(cover = file.toURI().toString(), seed = null, locked = (row.locked.orEmpty().split(',') + "cover").filter { it.isNotEmpty() }.distinct().joinToString(","))) }
    withContext(Dispatchers.Main) { Toast.makeText(context, "This page is the cover now", Toast.LENGTH_SHORT).show() }
}

private suspend fun attempt(context: Context, block: suspend () -> Unit) = withContext(Dispatchers.IO) {
    try {
        block()
    } catch (e: Exception) {
        withContext(Dispatchers.Main) { Toast.makeText(context, e.friendly(), Toast.LENGTH_SHORT).show() }
    }
}

private fun Modifier.tinted(tint: PageTint): Modifier {
    val matrix = when (tint) {
        PageTint.None -> return this
        PageTint.Grey -> ColorMatrix().apply { setToSaturation(0f) }
        PageTint.Warm -> ColorMatrix().apply { setToScale(1f, 0.93f, 0.78f, 1f) }
        PageTint.Invert -> ColorMatrix(
            floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f),
        )
    }
    val paint = Paint().apply { colorFilter = ColorFilter.colorMatrix(matrix) }
    return drawWithContent {
        drawIntoCanvas { canvas ->
            canvas.saveLayer(Rect(Offset.Zero, size), paint)
            drawContent()
            canvas.restore()
        }
    }
}

@Composable
fun Immersive(hideBars: Boolean, keepOn: Boolean, turn: Turn = Turn.Free) {
    val activity = LocalActivity.current
    DisposableEffect(turn) {
        activity?.requestedOrientation = when (turn) {
            Turn.Free -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            Turn.Portrait -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            Turn.Landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            Turn.LockedPortrait -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            Turn.LockedLandscape -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        onDispose { if (activity?.isChangingConfigurations != true) activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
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
