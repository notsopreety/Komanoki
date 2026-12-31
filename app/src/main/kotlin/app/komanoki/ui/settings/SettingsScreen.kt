package app.komanoki.ui.settings

import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import app.komanoki.BuildConfig
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Download
import app.komanoki.data.Library
import app.komanoki.data.Quality
import app.komanoki.data.ReaderMode
import app.komanoki.data.Settings
import app.komanoki.data.ThemeMode
import app.komanoki.data.friendly
import app.komanoki.ui.AboutKey
import app.komanoki.ui.DownloadsKey
import app.komanoki.ui.SourcesKey
import app.komanoki.ui.StatsKey
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.rowColors
import app.komanoki.ui.detail.details
import app.komanoki.ui.detail.rememberNotifyRequest
import app.komanoki.ui.theme.LocalSettings
import app.komanoki.ui.theme.SeedChoices
import app.komanoki.ui.theme.supportsWallpaperColor
import app.komanoki.work.Downloads
import app.komanoki.work.UpdateWorker
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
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
fun SettingsScreen(go: (NavKey) -> Unit) {
    val c = LocalContainer.current
    val s = LocalSettings.current
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val enabled by produceState(-1) { withContext(Dispatchers.Default) { c.catalogs.enabled }.collect { value = it.size } }
    val snackbar = remember { SnackbarHostState() }
    val ask = rememberNotifyRequest()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var cacheSize by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(Unit) { cacheSize = withContext(Dispatchers.IO) { c.diskCache.size } }

    fun attempt(block: suspend () -> String) = scope.launch {
        snackbar.showSnackbar(
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.friendly()
            },
        )
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) attempt {
            "Saved ${c.backup.write(context.contentResolver.openOutputStream(uri, "wt") ?: error("Could not write to that file"))} titles"
        }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) attempt {
            "Restored ${c.backup.read(context.contentResolver.openInputStream(uri) ?: error("Could not open that file"))} titles"
        }
    }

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
        Toggle(R.drawable.ic_visibility_off, "Incognito", "Keep nothing about what you read from now on", s.incognito) {
            c.settings.update { copy(incognito = it) }
        },
    )
    val network = listOf(
        Toggle(R.drawable.ic_wifi, "Download on Wi-Fi only", "Mobile data stays untouched", s.wifiOnly) {
            c.settings.update { copy(wifiOnly = it) }
            // The waiting job carries the old rule, so queue it again.
            scope.launch { if (c.db.downloads().waiting() > 0 && !s.downloadsPaused) c.downloads.start() }
        },
        Toggle(R.drawable.ic_notifications, "Look for new chapters", "A few times a day, with a notification", s.checkUpdates) {
            if (it) ask()
            c.settings.update { copy(checkUpdates = it) }
            UpdateWorker.schedule(context, it)
        },
    )
    val finding = listOf(
        Toggle(R.drawable.ic_auto_awesome, "Extra details from AniList", "Scores, characters and recommendations. Sends the title's name", s.insights) {
            c.settings.update { copy(insights = it) }
        },
        Toggle(R.drawable.ic_visibility_off, "Show adult titles", "Off hides adult sources and titles marked as such", s.showAdult) {
            c.settings.update { copy(showAdult = it) }
        },
    )

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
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
                rows(
                    Row(R.drawable.ic_translate, "Choose sources", if (enabled < 0) "" else "$enabled on") { go(SourcesKey) },
                )
                item { Box(Modifier.size(12.dp)) }
                toggles(finding)

                item { SectionTitle("Images on slow connections") }
                itemsIndexed(Quality.entries) { i, quality ->
                    SegmentedListItem(
                        selected = quality == s.quality,
                        onClick = { c.settings.update { copy(quality = quality) } },
                        shapes = ListItemDefaults.segmentedShapes(i, Quality.entries.size),
                        colors = rowColors(),
                        supportingContent = { Text(quality.hint) },
                        trailingContent = { if (quality == s.quality) Symbol(R.drawable.ic_check) },
                    ) { Text(quality.label) }
                }
                item {
                    Text(
                        "Smaller images are made by wsrv.nl, a free image service. It sees the address of each page it shrinks, but not who you are beyond your IP address.",
                        Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                toggles(network)

                item { SectionTitle("Your data") }
                rows(
                    Row(R.drawable.ic_download, "Downloads", "Queue and saved chapters") { go(DownloadsKey) },
                    Row(R.drawable.ic_local_library, "Reading stats", "Pages, time and streak") { go(StatsKey) },
                    Row(R.drawable.ic_save, "Back up", "Library, history and sources in one file") { save.launch("komanoki-${LocalDate.now()}.json") },
                    Row(R.drawable.ic_upload_file, "Restore", "Adds to what is already here") { restore.launch(arrayOf("application/json", "application/octet-stream")) },
                )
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
                item { Box(Modifier.size(12.dp)) }
                rows(Row(R.drawable.ic_auto_stories, "About Komanoki", "Version ${BuildConfig.VERSION_NAME}") { go(AboutKey) })
            }
        }
    }
}

private class Row(val icon: Int, val title: String, val body: String, val onClick: () -> Unit)

private fun LazyListScope.rows(vararg items: Row) = itemsIndexed(items.asList()) { i, row ->
    SegmentedListItem(
        onClick = row.onClick, shapes = ListItemDefaults.segmentedShapes(i, items.size), colors = rowColors(),
        leadingContent = { Symbol(row.icon) }, supportingContent = { Text(row.body) },
    ) { Text(row.title) }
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
