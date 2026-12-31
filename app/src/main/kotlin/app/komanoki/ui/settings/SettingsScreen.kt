package app.komanoki.ui.settings

import app.komanoki.ui.components.rowColors
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.LocalTextStyle
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.ReaderMode
import app.komanoki.data.ThemeMode
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.SourceIcon
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.theme.LocalSettings
import app.komanoki.ui.theme.SeedChoices
import app.komanoki.ui.theme.supportsWallpaperColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Toggle(
    val icon: Int,
    val title: String,
    val body: String,
    val checked: Boolean,
    val set: (Boolean) -> Unit,
)

@Composable
fun SettingsScreen() {
    val c = LocalContainer.current
    val s = LocalSettings.current
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val enabled by c.sources.builtinSources.collectAsStateWithLifecycle()
    val records = remember { c.sources.records() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var cacheSize by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(Unit) { cacheSize = withContext(Dispatchers.IO) { c.diskCache.size } }

    val look = buildList {
        if (supportsWallpaperColor) {
            add(Toggle(R.drawable.ic_wallpaper, "Wallpaper colors", "Material You palette from your home screen", s.dynamicColor) {
                c.settings.update { copy(dynamicColor = it) }
            })
        }
        add(Toggle(R.drawable.ic_palette, "Colors from covers", "Each title tints its own pages", s.coverColors) {
            c.settings.update { copy(coverColors = it) }
        })
        add(Toggle(R.drawable.ic_contrast, "Pure black", "Saves power on OLED screens in dark theme", s.pureBlack) {
            c.settings.update { copy(pureBlack = it) }
        })
    }
    val reading = listOf(
        Toggle(R.drawable.ic_auto_stories, "Two pages side by side", "On wide windows, in page-by-page modes", s.twoPages) {
            c.settings.update { copy(twoPages = it) }
        },
        Toggle(R.drawable.ic_screen_lock_portrait, "Keep screen on", "While the reader is open", s.keepScreenOn) {
            c.settings.update { copy(keepScreenOn = it) }
        },
    )

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = { LargeFlexibleTopAppBar(title = { Text("Settings", style = LocalTextStyle.current.copy(fontWeight = FontWeight.ExtraBold)) }, scrollBehavior = scroll) },
    ) { padding ->
        Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
                contentPadding = PaddingValues(
                    16.dp, padding.calculateTopPadding(), 16.dp, padding.calculateBottomPadding() + 32.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                item { SectionTitle("Look") }
                item {
                    Choice(
                        ThemeMode.entries, s.theme, { c.settings.update { copy(theme = it) } }, { it.name },
                        Modifier.padding(bottom = 12.dp),
                    )
                }
                if (!s.dynamicColor || !supportsWallpaperColor) {
                    item { Seeds(s.seed) { c.settings.update { copy(seed = it) } } }
                }
                toggles(look)

                item { SectionTitle("Reader") }
                itemsIndexed(ReaderMode.entries) { i, mode ->
                    SegmentedListItem(
                        selected = mode == s.readerMode,
                        onClick = { c.settings.update { copy(readerMode = mode) } },
                        shapes = ListItemDefaults.segmentedShapes(i, ReaderMode.entries.size),
                        colors = rowColors(),
                        supportingContent = if (mode == ReaderMode.Auto) {
                            { Text("Long strip for webtoons, right to left for manga") }
                        } else null,
                        trailingContent = { if (mode == s.readerMode) Symbol(R.drawable.ic_check) },
                    ) { Text(mode.label) }
                }
                item { Box(Modifier.size(12.dp)) }
                toggles(reading)

                item { SectionTitle("Sources") }
                itemsIndexed(records, key = { _, r -> r.id }) { i, record ->
                    val on = enabled.any { it.id == record.id }
                    SegmentedListItem(
                        checked = on,
                        // At least one source must stay on for Discover to have something to show.
                        onCheckedChange = { if (it || enabled.size > 1) c.sources.toggleSource(record.id, it) },
                        shapes = ListItemDefaults.segmentedShapes(i, records.size),
                        colors = rowColors(tintSelected = false),
                        leadingContent = { SourceIcon(record.id, record.name, Modifier.size(36.dp)) },
                        supportingContent = { Text(record.baseUrl.substringAfter("://").removePrefix("www.")) },
                        trailingContent = { Switch(on, null) },
                    ) { Text(record.name) }
                }

                item { SectionTitle("Storage") }
                item {
                    SegmentedListItem(
                        onClick = {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    c.diskCache.clear()
                                    c.imageLoader.memoryCache?.clear()
                                }
                                cacheSize = 0
                            }
                        },
                        shapes = ListItemDefaults.segmentedShapes(0, 1),
                        colors = rowColors(),
                        leadingContent = { Symbol(R.drawable.ic_storage) },
                        supportingContent = {
                            Text(if (cacheSize < 0) "Measuring" else Formatter.formatShortFileSize(context, cacheSize))
                        },
                    ) { Text("Clear cached images") }
                }
            }
        }
    }
}

private fun LazyListScope.toggles(items: List<Toggle>) = itemsIndexed(items) { i, t ->
    SegmentedListItem(
        checked = t.checked,
        onCheckedChange = t.set,
        shapes = ListItemDefaults.segmentedShapes(i, items.size),
        colors = rowColors(tintSelected = false),
        leadingContent = { Symbol(t.icon) },
        supportingContent = { Text(t.body) },
        trailingContent = { Switch(t.checked, null) },
    ) { Text(t.title) }
}

/** The chosen seed turns from a circle into a cookie, so selection does not rely on colour alone. */
@Composable
private fun Seeds(selected: Int, onSelect: (Int) -> Unit) {
    FlowRow(
        Modifier.padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SeedChoices.forEachIndexed { i, seed ->
            val on = seed == selected
            Box(
                Modifier
                    .size(52.dp)
                    .clip((if (on) MaterialShapes.Cookie9Sided else MaterialShapes.Circle).toShape())
                    .background(Color(seed))
                    .selectable(on, role = Role.RadioButton) { onSelect(seed) }
                    .semantics { contentDescription = "Accent color ${i + 1}" },
                contentAlignment = Alignment.Center,
            ) {
                if (on) androidx.compose.material3.Icon(
                    androidx.compose.ui.res.painterResource(R.drawable.ic_check), null, tint = Color.White,
                )
            }
        }
    }
}
