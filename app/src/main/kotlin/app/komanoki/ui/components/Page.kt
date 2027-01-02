package app.komanoki.ui.components

import app.komanoki.ui.theme.LocalSettings
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.add
import android.os.Build
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.room.Room
import app.komanoki.R
import app.komanoki.data.Manga
import app.komanoki.image.Cover
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade

/** Room the floating dock takes at the bottom of a page. 0 where there is no dock. */
val LocalDock = staticCompositionLocalOf { 0.dp }

/** Every full page sits in this frame, which leaves room for the dock. */
@Composable
fun Page(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    snackbar: SnackbarHostState? = null,
    floating: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    /** For pages without a bar: fades what scrolls behind the clock once this turns true. */
    veil: () -> Boolean = { false },
    content: @Composable (PaddingValues) -> Unit,
) {
    val dock = LocalDock.current
    Scaffold(
        modifier = modifier,
        topBar = topBar,
        bottomBar = bottomBar,
        floatingActionButton = { Box(Modifier.padding(bottom = dock)) { floating() } },
        snackbarHost = { if (snackbar != null) SnackbarHost(snackbar, Modifier.padding(bottom = dock)) },
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets.add(WindowInsets(bottom = dock)),
    ) { padding ->
        content(padding)
        Veil(veil)
    }
}

@Composable
private fun Veil(shown: () -> Boolean) {
    val alpha by animateFloatAsState(if (shown()) 1f else 0f, MaterialTheme.motionScheme.defaultEffectsSpec())
    val surface = MaterialTheme.colorScheme.surface
    Box(
        Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars.add(WindowInsets(top = 12.dp))).graphicsLayer { this.alpha = alpha }
            .background(Brush.verticalGradient(0f to surface, 0.7f to surface.copy(alpha = 0.9f), 1f to surface.copy(alpha = 0f))),
    )
}

/** A page one step in: small bar, way back, a column that stays readable on wide windows. */
@Composable
fun SubPage(
    title: String,
    back: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    snackbar: SnackbarHostState? = null,
    floating: @Composable () -> Unit = {},
    state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Page(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) }, actions = actions, scrollBehavior = scroll,
                navigationIcon = { BackButton(back) },
            )
        },
        snackbar = snackbar, floating = floating,
    ) { padding ->
        Column720 {
            LazyColumn(
                state = state, modifier = Modifier.fillMaxSize().imePadding(),
                contentPadding = PaddingValues(16.dp, padding.calculateTopPadding(), 16.dp, padding.calculateBottomPadding() + 24.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap), content = content,
            )
        }
    }
}

@Composable
fun Column720(content: @Composable () -> Unit) =
    Box(Modifier.fillMaxSize(), Alignment.TopCenter) { Box(Modifier.widthIn(max = 720.dp).fillMaxSize()) { content() } }

@Composable
fun BackButton(back: () -> Unit) = IconButton(onClick = back, shapes = IconButtonDefaults.shapes()) { Symbol(R.drawable.ic_arrow_back, "Back") }

@Composable
fun Tool(icon: Int, label: String, enabled: Boolean = true, onClick: () -> Unit) =
    IconButton(onClick = onClick, enabled = enabled, shapes = IconButtonDefaults.shapes()) { Symbol(icon, label) }

/** The big round-cornered title every root page starts with. */
@Composable
fun BigBar(title: String, scroll: TopAppBarScrollBehavior, actions: @Composable RowScope.() -> Unit = {}) = LargeFlexibleTopAppBar(
    title = { Text(title, style = LocalTextStyle.current.copy(fontWeight = FontWeight.ExtraBold)) }, actions = actions, scrollBehavior = scroll,
)

/** One row of a segmented list. */
@Composable
fun Line(
    title: String,
    index: Int = 0,
    count: Int = 1,
    icon: Int? = null,
    body: String? = null,
    lead: (@Composable () -> Unit)? = null,
    trail: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    onLong: (() -> Unit)? = null,
    onClick: () -> Unit,
) = SegmentedListItem(
    onClick = onClick, onLongClick = onLong, enabled = enabled, shapes = ListItemDefaults.segmentedShapes(index, count), colors = rowColors(),
    leadingContent = lead ?: icon?.let { { Symbol(it) } }, supportingContent = body?.let { { Text(it) } }, trailingContent = trail,
) { Text(title) }

@Composable
fun SwitchLine(title: String, on: Boolean, index: Int = 0, count: Int = 1, icon: Int? = null, body: String? = null, enabled: Boolean = true, set: (Boolean) -> Unit) =
    SegmentedListItem(
        checked = on, onCheckedChange = set, enabled = enabled, shapes = ListItemDefaults.segmentedShapes(index, count), colors = rowColors(tintSelected = false),
        leadingContent = icon?.let { { Symbol(it) } }, supportingContent = body?.let { { Text(it) } }, trailingContent = { Switch(on, null) },
    ) { Text(title) }

@Composable
fun Confirm(title: String, body: String, action: String, icon: Int? = null, close: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = close, icon = icon?.let { { Symbol(it) } }, title = { Text(title) }, text = { Text(body) },
    confirmButton = { Button({ close(); onConfirm() }, shapes = ButtonDefaults.shapes()) { Text(action) } },
    dismissButton = { TextButton(close, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
)

/** Asks for a line of text. */
@Composable
fun Ask(title: String, label: String, initial: String = "", action: String = "Save", body: String? = null, close: () -> Unit, onText: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = close, title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (body != null) Text(body)
                OutlinedTextField(text, { text = it }, label = { Text(label) }, singleLine = true, shape = MaterialTheme.shapes.large)
            }
        },
        confirmButton = { Button({ close(); onText(text.trim()) }, ButtonDefaults.shapes(), enabled = text.isNotBlank()) { Text(action) } },
        dismissButton = { TextButton(close, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
    )
}

@Composable
fun SearchField(text: String, onText: (String) -> Unit, hint: String, modifier: Modifier = Modifier, onSearch: () -> Unit = {}, lead: @Composable () -> Unit = { Symbol(R.drawable.ic_search) }) = TextField(
    text, onText, modifier.fillMaxWidth(), singleLine = true, shape = CircleShape, placeholder = { Text(hint) }, leadingIcon = lead,
    trailingIcon = { if (text.isNotEmpty()) Tool(R.drawable.ic_close, "Clear") { onText("") } },
    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = LocalSoftwareKeyboardController.current.let { keyboard -> KeyboardActions(onSearch = { keyboard?.hide(); onSearch() }) },
    colors = TextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
    ),
)

/** A blurred, darkened cover behind a header. Falls back to a tiny enlarged copy before Android 12. */
@Composable
fun Backdrop(manga: Manga?, modifier: Modifier = Modifier) {
    val surface = MaterialTheme.colorScheme.surface
    val s = LocalSettings.current
    if (s.backdrop <= 0f) return
    Crossfade(manga, modifier, animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(), label = "backdrop") { m ->
        Box(Modifier.fillMaxSize()) {
            if (m?.cover != null) {
                val context = LocalContext.current
                val request = remember(m.cover, s.backdropBlur < 8) {
                    ImageRequest.Builder(context).data(Cover(m.source, m.cover)).size(if (s.backdropBlur < 8) 720 else if (Build.VERSION.SDK_INT >= 31) 160 else 24).crossfade(true).build()
                }
                AsyncImage(request, null, Modifier.fillMaxSize().blur(s.backdropBlur.dp), contentScale = ContentScale.Crop, alpha = s.backdrop)
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to surface.copy(alpha = 0.25f), 0.6f to surface.copy(alpha = 0.6f), 1f to surface)))
        }
    }
}

@Composable
fun Pill(text: String, icon: Int? = null, color: Color = MaterialTheme.colorScheme.secondaryContainer) {
    Surface(color = color, shape = CircleShape) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            if (icon != null) Symbol(icon, modifier = Modifier.size(14.dp))
            Text(text, style = MaterialTheme.typography.labelMediumEmphasized, maxLines = 1)
        }
    }
}

/** A one-word label in a fixed space: shrinks at large text sizes instead of losing letters. */
@Composable
fun FitLabel(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.labelMedium) = Text(
    text, modifier, style = style, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(8.sp, style.fontSize, 0.5.sp),
)
