package app.komanoki.ui.settings

import android.provider.Settings as AndroidSettings
import android.webkit.WebStorage
import androidx.core.net.toUri
import app.komanoki.data.Hint
import app.komanoki.ui.TrackedKey
import app.komanoki.ui.ChangesKey
import app.komanoki.work.CheckLog
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import app.komanoki.work.BackupWorker
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.komanoki.work.SuggestWorker
import app.komanoki.widget.ReadingWidget
import app.komanoki.ui.DockPlaces
import app.komanoki.data.Insights
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.style.TextAlign
import app.komanoki.data.TapAction
import app.komanoki.data.TapZones
import app.komanoki.data.ReaderButton
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.Symbol
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.selection.toggleable
import app.komanoki.source.live.ActiveParsers
import app.komanoki.ui.components.Tool
import app.komanoki.data.Swap
import app.komanoki.ui.theme.supportsWallpaperColor
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Network
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.View
import android.webkit.CookieManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.room.Update
import app.komanoki.App
import app.komanoki.BuildConfig
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.AppSettings
import app.komanoki.data.Backup
import app.komanoki.data.Download
import app.komanoki.data.Library
import app.komanoki.data.Manga
import app.komanoki.data.Settings
import app.komanoki.data.Sync
import app.komanoki.data.friendly
import app.komanoki.extension.Extensions
import app.komanoki.extension.Offer
import app.komanoki.novel.Narration
import app.komanoki.novel.Translation
import app.komanoki.novel.TranslatorDetails
import app.komanoki.novel.Translators
import app.komanoki.ui.AboutKey
import app.komanoki.ui.DownloadsKey
import app.komanoki.ui.Go
import app.komanoki.ui.SettingsPageKey
import app.komanoki.ui.SourcesKey
import app.komanoki.ui.StoresKey
import app.komanoki.ui.TrackersKey
import app.komanoki.ui.UpdateKey
import app.komanoki.ui.Welcome
import app.komanoki.ui.browse.Pick
import app.komanoki.ui.canLock
import app.komanoki.ui.components.Ask
import app.komanoki.ui.components.Confirm
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Page
import app.komanoki.ui.components.SearchField
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.SubPage
import app.komanoki.ui.components.SwitchLine
import app.komanoki.ui.components.languageName
import app.komanoki.ui.detail.rememberNotifyRequest
import app.komanoki.ui.library.Shelf
import app.komanoki.ui.theme.LocalSettings
import app.komanoki.ui.theme.SeedChoices
import app.komanoki.work.Downloads
import app.komanoki.work.Reports
import app.komanoki.work.SyncWorker
import app.komanoki.work.UpdateWorker
import eu.kanade.tachiyomi.source.Source
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.add

/** One thing to adjust. Kept as data so pages and search draw from the same list. */
sealed class Item(val title: String, val body: String?, val icon: Int?) {
    class Toggle(title: String, body: String? = null, icon: Int? = null, val on: Boolean, val enabled: Boolean = true, val set: (Boolean) -> Unit) : Item(title, body, icon)
    class Choice(title: String, val options: List<String>, val chosen: Int, icon: Int? = null, val hints: List<String>? = null, val set: (Int) -> Unit) : Item(title, null, icon)
    class Amount(title: String, val value: Float, val range: ClosedFloatingPointRange<Float>, val steps: Int, val label: String, icon: Int? = null, val set: (Float) -> Unit) : Item(title, null, icon)
    class Action(title: String, body: String? = null, icon: Int? = null, val enabled: Boolean = true, val run: () -> Unit) : Item(title, body, icon)
    class Custom(title: String, val draw: @Composable () -> Unit) : Item(title, null, null)
}

class Group(val title: String, val items: List<Item>)
class SettingsDef(val id: String, val title: String, val body: String, val icon: Int, val groups: List<Group>)

private inline fun <reified T : Enum<T>> choice(title: String, now: T, noinline label: (T) -> String, icon: Int? = null, noinline hint: ((T) -> String)? = null, crossinline set: (T) -> Unit): Item {
    val all = enumValues<T>()
    return Item.Choice(title, all.map(label), now.ordinal, icon, hint?.let { h -> all.map(h) }) { set(all[it]) }
}

@Composable
private fun rememberPages(go: Go, say: (String) -> Unit): List<SettingsDef> {
    val c = LocalContainer.current
    val s = LocalSettings.current
    val context = LocalContext.current
    val ask = rememberNotifyRequest()
    val set: (AppSettings.() -> AppSettings) -> Unit = { c.settings.update(it) }
    var sizes by remember { mutableStateOf(-1L to -1L) }
    LaunchedEffect(Unit) { sizes = withContext(Dispatchers.IO) { c.diskCache.size to c.files.size() } }
    fun attempt(block: suspend () -> String) = c.scope.launch { say(try { block() } catch (e: Exception) { e.friendly() }) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) attempt { "Saved ${c.backup.write(context.contentResolver.openOutputStream(uri, "wt") ?: error("Could not write to that file"))} titles" }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) attempt { "Restored ${c.backup.read(context.contentResolver.openInputStream(uri) ?: error("Could not open that file"))} titles" }
    }
    val folder = rememberFolderPicker { uri ->
        set { copy(syncFolder = uri) }
        SyncWorker.schedule(context)
        attempt { c.sync.run() }
    }
    val backupFolder = rememberFolderPicker { uri ->
        set { copy(backupFolder = uri, backupEvery = backupEvery.takeIf { it > 0 } ?: 7) }
        BackupWorker.schedule(context)
    }
    val pageFolder = rememberFolderPicker { uri -> set { copy(pageFolder = uri) } }
    val copyFolder = rememberFolderPicker { uri -> set { copy(copyFolder = uri) } }
    var round by remember { mutableIntStateOf(0) }
    val kept by produceState(emptyList<Store>(), round) { value = stores(c) }
    var clear by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    clear?.let { (what, run) -> Confirm("Are you sure?", what, "Clear", R.drawable.ic_delete_sweep, { clear = null }, run) }

    return listOf(
        SettingsDef("look", "Look", "Theme, colours, text", R.drawable.ic_palette, listOf(
            Group("Theme", buildList {
                add(choice("Theme", s.theme, { it.name }) { v -> set { copy(theme = v) } })
                if (supportsWallpaperColor) add(Item.Toggle("Wallpaper colours", "Material You palette from your home screen", R.drawable.ic_wallpaper, s.dynamicColor) { v -> set { copy(dynamicColor = v) } })
                if (!s.dynamicColor || !supportsWallpaperColor) add(Item.Custom("Accent colour") { Seeds(s.seed) { v -> set { copy(seed = v) } } })
                add(choice("Palette", s.palette, { it.label }, R.drawable.ic_palette) { v -> set { copy(palette = v) } })
                add(Item.Toggle("Colours from covers", "Each title tints its own pages", R.drawable.ic_palette, s.coverColors) { v -> set { copy(coverColors = v) } })
                add(Item.Toggle("Pure black", "Saves power on OLED screens in dark theme", R.drawable.ic_contrast, s.pureBlack) { v -> set { copy(pureBlack = v) } })
            }),
            Group("Lists", listOf(
                choice("View", s.libraryView, { it.label }) { v -> set { copy(libraryView = v) } },
                Item.Amount("Tiles per row", s.columns.toFloat(), 0f..8f, 7, if (s.columns == 0) "As many as fit" else "${s.columns}") { v -> set { copy(columns = v.roundToInt()) } },
                choice("Progress on covers", s.progress, { it.label }, R.drawable.ic_done_all) { v -> set { copy(progress = v) } },
                Item.Toggle("Sources as tiles", "In Browse, instead of a list", R.drawable.ic_view_day, s.sourceGrid) { v -> set { copy(sourceGrid = v) } },
                Item.Toggle("Start with novels", "Home opens on novels", R.drawable.ic_text_fields, s.homeNovels) { v -> set { copy(homeNovels = v) } },
            )),
        )),
        SettingsDef("title", "Title pages", "Backdrop, tabs, what loads early", R.drawable.ic_menu_book, listOf(
            Group("Backdrop", listOf(
                Item.Amount("Strength", s.backdrop, 0f..1f, 19, if (s.backdrop == 0f) "Off" else "${(s.backdrop * 100).roundToInt()} %") { v -> set { copy(backdrop = v) } },
                Item.Amount("Blur", s.backdropBlur.toFloat(), 0f..60f, 14, if (s.backdropBlur == 0) "Sharp" else "${s.backdropBlur}") { v -> set { copy(backdropBlur = v.roundToInt()) } },
            )),
            Group("On the page", listOf(
                Item.Choice("Opens on", DetailTabs, DetailTabs.indexOf(s.detailTab).coerceAtLeast(0), R.drawable.ic_format_list) { i -> set { copy(detailTab = DetailTabs[i]) } },
                Item.Toggle("Pages tab", "Small pictures of a chapter's pages, and your bookmarks", R.drawable.ic_image, s.pagesTab) { v -> set { copy(pagesTab = v) } },
                Item.Toggle("Similar tab", null, R.drawable.ic_auto_awesome, s.similarTab) { v -> set { copy(similarTab = v) } },
                Item.Toggle("Shorten long descriptions", null, R.drawable.ic_text_fields, s.shortAbout) { v -> set { copy(shortAbout = v) } },
                Item.Toggle("Reading time left", "Worked out from how fast you read", R.drawable.ic_schedule, s.readingTime) { v -> set { copy(readingTime = v) } },
            )),
            Group("Speed", listOf(choice("Load the next chapter early", s.fetchEarly, { it.label }, R.drawable.ic_fast_forward) { v -> set { copy(fetchEarly = v) } })),
        )),
        SettingsDef("places", "Dock and start", "Which places, which one first", R.drawable.ic_home, listOf(
            Group("In the dock", listOf(Item.Custom("Places in the dock") { Places(s.tabs) { v -> set { copy(tabs = v, startTab = if (startTab in v) startTab else "Home") } } })),
            Group("How it behaves", listOf(
                Item.Toggle("Names in the dock", "Off shows only symbols", R.drawable.ic_label, s.dockLabels) { v -> set { copy(dockLabels = v) } },
                Item.Toggle("Hide the dock while scrolling", "It comes back when you scroll up", R.drawable.ic_swipe_down, s.dockHides) { v -> set { copy(dockHides = v) } },
                Item.Toggle("Continue button", "In the dock and on title pages", R.drawable.ic_play_arrow, s.continueButton) { v -> set { copy(continueButton = v) } },
                Item.Toggle("Recent titles on the app icon", "Hold the icon on your home screen to see them", R.drawable.ic_touch_app, s.recentShortcuts) { v -> set { copy(recentShortcuts = v) }; c.scope.launch { ReadingWidget.refresh(context) } },
            )),
            Group("Coming and going", listOf(
                Item.Choice("Open on", s.tabs.map { n -> DockPlaces.firstOrNull { it.first == n }?.second ?: n }, s.tabs.indexOf(s.startTab).coerceAtLeast(0), R.drawable.ic_home) { i -> set { copy(startTab = tabs[i]) } },
                Item.Toggle("Ask before leaving", "Go back twice to close the app", R.drawable.ic_arrow_back, s.confirmExit) { v -> set { copy(confirmExit = v) } },
            )),
            Group("Home screen widget", listOf(Item.Custom("Shelf in the library widget") { WidgetShelf(s.widgetShelf) { v -> set { copy(widgetShelf = v) }; c.scope.launch { ReadingWidget.refresh(context) } } })),
        )),
        SettingsDef("suggestions", "Suggestions", "Genres to leave out, notifications", R.drawable.ic_auto_awesome, listOf(
            Group("Suggestions", listOf(
                Item.Toggle("Suggest a title now and then", "A notification every few days, from what you read", R.drawable.ic_notifications, s.suggestNotify) { v -> if (v) ask(); set { copy(suggestNotify = v) }; SuggestWorker.schedule(context, v) },
                Item.Toggle("Only on Wi-Fi", "Looks for suggestions without using mobile data", R.drawable.ic_wifi, s.suggestOnWifi, s.suggestNotify) { v -> set { copy(suggestOnWifi = v) }; SuggestWorker.schedule(context, c.settings.state.value.suggestNotify) },
                Item.Custom("Genres never suggested") {
                    var open by remember { mutableStateOf(false) }
                    Line("Genres never suggested", 2, 4, R.drawable.ic_visibility_off, s.excludedGenres.joinToString().ifEmpty { "None" }) { open = true }
                    if (open) Pick("Never suggest", Insights.Genres, s.excludedGenres.map { Insights.Genres.indexOf(it) }.toSet(), true, { open = false }) { v -> set { copy(excludedGenres = v.sorted().map { Insights.Genres[it] }) } }
                },
                Item.Action("Forget what I was not interested in", "Dismissed titles may be suggested again", R.drawable.ic_refresh) { attempt { c.db.taste().dismissed().first().forEach { c.db.taste().forgive(it.name) }; "Done" } },
            )),
        )),
        SettingsDef("library", "Library and chapters", "Checks, badges, swipes", R.drawable.ic_collections_bookmark, listOf(
            Group("New chapters", listOf(
                Item.Toggle("Look for new chapters", "In the background, with a notification", R.drawable.ic_notifications, s.checkUpdates) { v -> if (v) ask(); set { copy(checkUpdates = v) }; UpdateWorker.schedule(context, c.settings.state.value) },
                Item.Choice("How often", Hours.map { if (it < 24) "Every $it hours" else if (it == 24) "Once a day" else "Every ${it / 24} days" }, Hours.indexOf(s.checkEveryHours).coerceAtLeast(0), R.drawable.ic_schedule) { i -> set { copy(checkEveryHours = Hours[i]) }; UpdateWorker.schedule(context, c.settings.state.value) },
                Item.Toggle("Only on Wi-Fi", null, R.drawable.ic_wifi, s.checkOnWifi) { v -> set { copy(checkOnWifi = v) }; UpdateWorker.schedule(context, c.settings.state.value) },
                Item.Toggle("Skip completed titles", null, R.drawable.ic_check, s.skipFinished) { v -> set { copy(skipFinished = v) } },
                Item.Toggle("Skip titles you have not started", null, R.drawable.ic_play_arrow, s.skipUnstarted) { v -> set { copy(skipUnstarted = v) } },
                Item.Toggle("Also titles you read but did not save", "Those opened in the last three months", R.drawable.ic_history, s.checkHistory) { v -> set { copy(checkHistory = v) } },
                Item.Custom("What the checks did") { ChecksLine() },
                Item.Action("Notifications in Android", "Sounds and which ones may appear", R.drawable.ic_notifications) { context.startActivity(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
                Item.Action("Battery limits in Android", "If checks come late, let Komanoki run without limits", R.drawable.ic_bolt) { runCatching { context.startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { say("This device has no such page") } },
                Item.Action("Check everything now", "Shelves can be left out under Shelves", R.drawable.ic_refresh) { attempt { val n = c.library.refreshLibrary {}; if (n == 0) "Everything is up to date" else "$n titles could not be checked" } },
            )),
            Group("Chapters", listOf(
                choice("Swipe right", s.swipeRight, { it.label }, R.drawable.ic_arrow_forward) { v -> set { copy(swipeRight = v) } },
                choice("Swipe left", s.swipeLeft, { it.label }, R.drawable.ic_arrow_back) { v -> set { copy(swipeLeft = v) } },
            )),
            Group("On the covers", listOf(
                Item.Toggle("Unread chapters", null, null, s.badgeUnread) { v -> set { copy(badgeUnread = v) } },
                Item.Toggle("Saved chapters", null, null, s.badgeSaved) { v -> set { copy(badgeSaved = v) } },
                Item.Toggle("Source", null, null, s.badgeSource) { v -> set { copy(badgeSource = v) } },
                Item.Toggle("Shelf tabs", null, null, s.showCategoryTabs) { v -> set { copy(showCategoryTabs = v) } },
            )),
        )),
        SettingsDef("reader", "Manga reader", "Mode, taps, page turning", R.drawable.ic_auto_stories, listOf(
            Group("Reading", listOf(
                choice("Default mode", s.readerMode, { it.label }, R.drawable.ic_auto_stories) { v -> set { copy(readerMode = v) } },
                choice("Page turn", s.pageTurn, { it.label }, R.drawable.ic_menu_book) { v -> set { copy(pageTurn = v) } },
                choice("Tap zones", s.tapZones, { it.label }, R.drawable.ic_touch_app, { it.hint }) { v -> set { copy(tapZones = v) } },
                Item.Custom("Tap grid") { if (s.tapZones == TapZones.Custom) TapGrid(s) { block -> set(block) } },
                Item.Toggle("Pull past the start for the chapter before", null, R.drawable.ic_swipe_down, s.pullBack) { v -> set { copy(pullBack = v) } },
                Item.Toggle("Swap tap sides", null, R.drawable.ic_swap_horiz, s.invertTaps) { v -> set { copy(invertTaps = v) } },
                Item.Toggle("Same sides in every mode", "Right is always onward, also when reading right to left", R.drawable.ic_swap_horiz, s.fixedSides) { v -> set { copy(fixedSides = v) } },
                Item.Toggle("Swap volume and arrow keys", null, R.drawable.ic_swap_vert, s.swapKeys) { v -> set { copy(swapKeys = v) } },
                Item.Toggle("Volume keys turn pages", null, R.drawable.ic_skip_next, s.volumeKeys) { v -> set { copy(volumeKeys = v) } },
                Item.Toggle("Skip chapters you have read", "When going on to the next one", R.drawable.ic_done_all, s.skipRead) { v -> set { copy(skipRead = v) } },
            )),
            Group("Pages", listOf(
                choice("Background", s.background, { it.label }, R.drawable.ic_contrast) { v -> set { copy(background = v) } },
                choice("Rotation", s.turn, { it.label }, R.drawable.ic_screen_rotation) { v -> set { copy(turn = v) } },
                Item.Toggle("Crop borders", "Cuts away empty margins", R.drawable.ic_crop, s.cropBorders) { v -> set { copy(cropBorders = v) } },
                Item.Toggle("Split wide pages", "Shows a double page as two", R.drawable.ic_auto_stories, s.splitWide) { v -> set { copy(splitWide = v) } },
                Item.Toggle("Two pages side by side", "On wide windows, in page-by-page modes", R.drawable.ic_view_day, s.twoPages) { v -> set { copy(twoPages = v) } },
                Item.Amount("Side margins of a long strip", s.sidePadding.toFloat(), 0f..25f, 4, "${s.sidePadding} %") { v -> set { copy(sidePadding = v.roundToInt()) } },
                Item.Toggle("Zoom a long strip", "With two fingers or a double tap", R.drawable.ic_search, s.stripZoom) { v -> set { copy(stripZoom = v) } },
                Item.Toggle("Zoom buttons", "For one hand", R.drawable.ic_add, s.zoomButtons) { v -> set { copy(zoomButtons = v) } },
                Item.Toggle("Gaps in a long strip", null, R.drawable.ic_view_day, s.stripGaps) { v -> set { copy(stripGaps = v) } },
                choice("Fit pages by", s.fit, { it.label }, R.drawable.ic_crop) { v -> set { copy(fit = v) } },
                Item.Toggle("Page number", null, R.drawable.ic_info, s.pageNumber) { v -> set { copy(pageNumber = v) } },
                Item.Toggle("Info line", "Chapter, progress, clock and battery", R.drawable.ic_schedule, s.infoBar) { v -> set { copy(infoBar = v) } },
                Item.Toggle("See-through info line", null, R.drawable.ic_contrast, s.infoBarClear, s.infoBar) { v -> set { copy(infoBarClear = v) } },
                Item.Toggle("Name a new chapter", "For a moment, when one begins", R.drawable.ic_label, s.chapterPopup) { v -> set { copy(chapterPopup = v) } },
                Item.Toggle("Full screen", "Hides the clock and Android's buttons", R.drawable.ic_select_all, s.fullscreen) { v -> set { copy(fullscreen = v) } },
                Item.Toggle("Own window", "Each title opens beside the app, so several can stay open", R.drawable.ic_open_in_new, s.readerWindow) { v -> set { copy(readerWindow = v) } },
                Item.Toggle("Keep screen on", null, R.drawable.ic_screen_lock_portrait, s.keepScreenOn) { v -> set { copy(keepScreenOn = v) } },
                Item.Toggle("Fastest refresh rate", "Smoother scrolling, uses more battery", R.drawable.ic_bolt, s.highRefresh) { v -> set { copy(highRefresh = v) } },
            )),
            Group("Loading", listOf(
                Item.Choice("Pages loaded ahead", PagesAhead.map { if (it == 0) "By connection" else "$it" }, PagesAhead.indexOf(s.pagesAhead).coerceAtLeast(0), R.drawable.ic_fast_forward) { i -> set { copy(pagesAhead = PagesAhead[i]) } },
                Item.Toggle("Use less memory", "Slightly fewer colours, for devices that struggle", R.drawable.ic_storage, s.lowMemory) { v -> set { copy(lowMemory = v) } },
            )),
            Group("Buttons at the top", ReaderButton.entries.map { b ->
                Item.Toggle(b.label, null, b.icon, b in s.readerButtons) { v -> set { copy(readerButtons = if (v) readerButtons + b else readerButtons - b) } }
            }),
            Group("E-ink screens", listOf(
                choice("Blank the screen", s.flashEvery.let { n -> Flashes.minBy { kotlin.math.abs(it.pages - n) } }, { it.label }, R.drawable.ic_contrast) { v -> set { copy(flashEvery = v.pages) } },
                Item.Toggle("Blank in white", null, null, s.flashWhite, s.flashEvery > 0) { v -> set { copy(flashWhite = v) } },
            )),
            Group("Pages you never want to see", listOf(
                Item.Toggle("Rub a picture out", "In a long strip, rub a finger sideways over it a few times", R.drawable.ic_touch_app, s.eraseGesture) { v -> set { copy(eraseGesture = v) } },
                Item.Action("Show hidden pages again", "Hide one from the reader's options, such as a credits page", R.drawable.ic_visibility_off) { clear = "Every page you chose to hide shows up again." to { c.scope.launch { c.db.marks().unhideAll() } } },
            )),
        )),
        SettingsDef("novel", "Novel reader", "Text, paper, narration", R.drawable.ic_text_fields, listOf(
            Group("Text", listOf(
                Item.Amount("Size", s.novelSize.toFloat(), 12f..34f, 21, "${s.novelSize}") { v -> set { copy(novelSize = v.roundToInt()) } },
                Item.Amount("Line spacing", s.novelSpacing, 1.1f..2.4f, 12, "%.1f".format(s.novelSpacing)) { v -> set { copy(novelSpacing = v) } },
                Item.Amount("Margins", s.novelMargin.toFloat(), 0f..64f, 15, "${s.novelMargin}") { v -> set { copy(novelMargin = v.roundToInt()) } },
                choice("Font", s.novelFont, { it.label }) { v -> set { copy(novelFont = v) } },
                choice("Paper", s.novelPaper, { it.label }) { v -> set { copy(novelPaper = v) } },
                Item.Toggle("Justify", null, null, s.novelJustify) { v -> set { copy(novelJustify = v) } },
                Item.Toggle("Indent paragraphs", null, null, s.novelIndent) { v -> set { copy(novelIndent = v) } },
            )),
            Group("Word swaps", listOf(Item.Custom("Word swaps: replace names or phrases") { Swaps(s.swaps) { v -> set { copy(swaps = v) } } })),
            Group("Narration", listOf(
                Item.Toggle("Button in the reader", null, R.drawable.ic_record_voice_over, s.speakButton) { v -> set { copy(speakButton = v) } },
                Item.Amount("Speed", s.voiceRate, 0.5f..3f, 24, "%.1f×".format(s.voiceRate)) { v -> set { copy(voiceRate = v) } },
                Item.Amount("Pitch", s.voicePitch, 0.5f..2f, 14, "%.1f".format(s.voicePitch)) { v -> set { copy(voicePitch = v) } },
            )),
            Group("Translation", listOf(
                Item.Choice("Service", Translators.map { it.name }, Translators.indexOfFirst { it.id == s.translator }.coerceAtLeast(0), R.drawable.ic_translate, Translators.map { it.hint }) { i -> set { copy(translator = Translators[i].id) } },
                Item.Choice("Translate to", Languages.map { languageName(it) }, Languages.indexOf(s.translateTo).coerceAtLeast(0), R.drawable.ic_language) { i -> set { copy(translateTo = Languages[i]) } },
                Item.Custom("Translation service details") { TranslatorDetails() },
            )),
        )),
        SettingsDef("downloads", "Downloads and images", "Wi-Fi, automatic, data saver", R.drawable.ic_download, listOf(
            Group("Downloads", listOf(
                Item.Toggle("Download on Wi-Fi only", "Mobile data stays untouched", R.drawable.ic_wifi, s.wifiOnly) { v ->
                    set { copy(wifiOnly = v) }
                    // The waiting job carries the old rule, so queue it again.
                    c.scope.launch { if (c.db.downloads().waiting() > 0 && !c.settings.state.value.downloadsPaused) c.downloads.start() }
                },
                Item.Toggle("Save new chapters", "When a check finds them, for titles in your library", R.drawable.ic_download, s.downloadNew) { v -> set { copy(downloadNew = v) } },
                Item.Choice("Save ahead while reading", listOf("Off", "Next chapter", "Next 3", "Next 5", "Next 10"), Ahead.indexOf(s.downloadAhead).coerceAtLeast(0), R.drawable.ic_fast_forward) { i -> set { copy(downloadAhead = Ahead[i]) } },
                Item.Toggle("Delete after reading", "Bookmarked chapters stay", R.drawable.ic_delete, s.deleteAfterRead) { v -> set { copy(deleteAfterRead = v) } },
                Item.Toggle("Delete read chapters at every start", "Also those read some other way. Bookmarked ones stay", R.drawable.ic_delete_sweep, s.sweepRead) { v -> set { copy(sweepRead = v) } },
                Item.Action("Delete chapters you have read", "Bookmarked chapters stay", R.drawable.ic_delete_sweep) { clear = "Saved chapters you finished leave this device. You can download them again." to { attempt { val n = c.downloads.deleteFinished(); if (n == 1) "1 chapter deleted" else "$n chapters deleted" } } },
                Item.Action("Downloads", if (sizes.second < 0) "Measuring" else Formatter.formatShortFileSize(context, sizes.second), R.drawable.ic_folder) { go.to(DownloadsKey) },
            )),
            Group("Copies in a folder of yours", buildList {
                if (s.copyFolder.isEmpty()) add(Item.Action("Also save chapters to a folder", "For other readers, a computer or a memory card", R.drawable.ic_folder) { copyFolder() })
                else {
                    add(Item.Action("Folder for copies", folderName(s.copyFolder), R.drawable.ic_folder) { copyFolder() })
                    add(choice("Save copies as", s.copyAs, { it.label }, R.drawable.ic_save) { v -> set { copy(copyAs = v) } })
                    add(Item.Action("Stop making copies", "Files already there stay", R.drawable.ic_close) { set { copy(copyFolder = "") } })
                }
            }),
            Group("Single pages you save", buildList {
                add(Item.Action("Folder for pages", if (s.pageFolder.isEmpty()) "Your gallery, in Pictures/Komanoki" else folderName(s.pageFolder), R.drawable.ic_image) { pageFolder() })
                if (s.pageFolder.isNotEmpty()) add(Item.Action("Use the gallery again", null, R.drawable.ic_close) { set { copy(pageFolder = "") } })
                add(Item.Toggle("Ask every time", null, R.drawable.ic_folder, s.askPageFolder) { v -> set { copy(askPageFolder = v) } })
            }),
            Group("Folders with your own books", listOf(Item.Custom("Folders with your own books: watched for new files") { WatchedFolders(say) })),
            Group("Images on slow connections", listOf(
                choice("Image size", s.quality, { it.label }, R.drawable.ic_data_saver, { it.hint }) { v -> set { copy(quality = v) } },
                Item.Toggle("Load less ahead on mobile data", "Three pages instead of ten", R.drawable.ic_data_saver, s.lightAhead) { v -> set { copy(lightAhead = v) } },
                choice("Smaller images come from", s.imageService, { it.label }, R.drawable.ic_image, { it.hint }) { v -> set { copy(imageService = v) } },
                Item.Custom("My image server") { ImageServerLine(s) },
                Item.Custom("About smaller images") {
                    Text(
                        "Smaller images are made by the service above. It sees the address of each page it shrinks, but not who you are beyond your IP address.",
                        Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )),
            Group("Storage", kept.map { k ->
                Item.Action("Clear ${k.name.replaceFirstChar { it.lowercase() }}", if (k.size == 0L) "Empty" else "${k.body} · ${Formatter.formatShortFileSize(context, k.size)}", k.icon, k.size > 0) { attempt { withContext(Dispatchers.IO) { k.clear?.invoke() }; round++; "Cleared" } }
            }),
        )),
        SettingsDef("sources", "Sources and extensions", "Languages, adult titles, stores", R.drawable.ic_extension, listOf(
            Group("Built-in sources", listOf(
                Item.Toggle("Keep sources working", "Takes signed fixes from Komanoki's GitHub page without an app update", R.drawable.ic_build, s.sourceUpdates) { v -> set { copy(sourceUpdates = v) } },
                Item.Action("Look for fixes now", "Version ${ActiveParsers.bundle.revision.take(8)}" + if (ActiveParsers.isBuiltIn) ", came with the app" else ", downloaded", R.drawable.ic_refresh) { attempt { if (c.parserUpdates.checkNow()) "Your sources are up to date now" else "Nothing newer yet" } },
            )),
            Group("Sources", listOf(
                Item.Action("Choose sources", "Hundreds, in many languages", R.drawable.ic_translate) { go.to(SourcesKey) },
                Item.Custom("What the search field suggests") {
                    var open by remember { mutableStateOf(false) }
                    Line("What the search field suggests", 1, 5, R.drawable.ic_search, s.hints.joinToString { it.label }.ifEmpty { "Nothing" }) { open = true }
                    if (open) Pick("Suggest while typing", Hint.entries.map { it.label }, s.hints.map { it.ordinal }.toSet(), true, { open = false }) { v -> set { copy(hints = v.map { Hint.entries[it] }.toSet()) } }
                },
                Item.Action("Extension stores", "Where extensions come from", R.drawable.ic_hub) { go.to(StoresKey) },
                Item.Toggle("Show adult titles", "Off hides adult sources and titles marked as such", R.drawable.ic_visibility_off, s.showAdult) { v -> set { copy(showAdult = v) } },
                Item.Toggle("Extra details from AniList", "Scores, characters and recommendations. Sends the title's name", R.drawable.ic_auto_awesome, s.insights) { v -> set { copy(insights = v) } },
            )),
            Group("Extensions", listOf(
                Item.Toggle("Install as separate apps", "Other readers can use them too, but Android asks each time", R.drawable.ic_extension, s.systemInstall) { v -> set { copy(systemInstall = v) } },
                Item.Action("Forget trusted extensions", "Those not vouched for by a store need your trust again", R.drawable.ic_verified) { clear = "Extensions you trusted by hand stop working until you trust them again." to { c.extensions.forgetTrust() } },
            )),
        )),
        SettingsDef("tracking", "Tracking", "Keep other services up to date", R.drawable.ic_sync, listOfNotNull(
            Group("Services", listOf(
                Item.Action("Accounts", "Connect AniList, MyAnimeList, Kitsu and more", R.drawable.ic_account_circle) { go.to(TrackersKey) },
                Item.Action("Tracked titles", "Everything you follow, by service and status", R.drawable.ic_format_list) { go.to(TrackedKey) },
                Item.Toggle("Update progress after reading", null, R.drawable.ic_done_all, s.trackOnRead) { v -> set { copy(trackOnRead = v) } },
                Item.Toggle("Offer tracking for new titles", "When you save something to your library", R.drawable.ic_add, s.trackOnAdd) { v -> set { copy(trackOnAdd = v) } },
            )),
            if (!c.discord.available) null else Group("Discord", listOf(
                Item.Toggle("Show what I read on Discord", "Through the Discord app on this device. Adult titles are never shown", R.drawable.ic_group, s.discord) { v -> set { copy(discord = v) }; if (!v) c.discord.stop() },
                Item.Toggle("Leave out the title", "Only says that you are reading", R.drawable.ic_visibility_off, s.discordPrivate, s.discord) { v -> set { copy(discordPrivate = v) } },
            )),
        )),
        SettingsDef("privacy", "Privacy and security", "App lock, incognito", R.drawable.ic_lock, listOf(
            Group("Lock", buildList {
                add(Item.Toggle("Lock Komanoki", if (canLock(context)) "Fingerprint, face or screen lock" else "Set a screen lock in Android first", R.drawable.ic_fingerprint, s.appLock, canLock(context)) { v -> set { copy(appLock = v) } })
                add(Item.Choice("Lock again", Delays.map { when (it) { 0 -> "Right away"; 1 -> "After a minute"; else -> "After $it minutes" } }, Delays.indexOf(s.lockAfterMinutes).coerceAtLeast(0), R.drawable.ic_schedule) { i -> set { copy(lockAfterMinutes = Delays[i]) } })
                add(Item.Toggle("Hide in recent apps", "Also blocks screenshots", R.drawable.ic_visibility_off, s.hideInRecents) { v -> set { copy(hideInRecents = v) } })
                add(choice("Allow screenshots", s.screenshots, { it.label }, R.drawable.ic_image) { v -> set { copy(screenshots = v) } })
                add(Item.Toggle("Discreet notifications", "No titles in notifications", R.drawable.ic_notifications, s.quietNotifications) { v -> set { copy(quietNotifications = v) } })
            }),
            Group("Traces", listOf(
                Item.Toggle("Incognito", "Keep nothing about what you read from now on", R.drawable.ic_visibility_off, s.incognito) { v -> set { copy(incognito = v) } },
                Item.Toggle("Incognito for adult titles", "They leave no history, statistics or tracker updates", R.drawable.ic_visibility_off, s.adultIncognito) { v -> set { copy(adultIncognito = v) } },
                Item.Toggle("Keep adult titles discreet", "Out of notifications, suggestions, widgets and shortcuts", R.drawable.ic_lock, s.adultQuiet) { v -> set { copy(adultQuiet = v) } },
                Item.Toggle("Keep reading statistics", "Off stops counting. What was counted stays", R.drawable.ic_schedule, s.keepStats) { v -> set { copy(keepStats = v) } },
                Item.Action("Forget searches", "The list under the search field", R.drawable.ic_search) { c.searches.edit { remove("recent") }; say("Searches forgotten") },
                Item.Action("Clear the list of new chapters", "The chapters themselves stay", R.drawable.ic_update) { c.scope.launch { c.db.chapters().clearUpdates() }; say("List cleared") },
                Item.Action("Clear history", "Your place in every title is forgotten", R.drawable.ic_delete_sweep) { clear = "Your place in every title is forgotten. Read marks stay." to { c.scope.launch { c.db.manga().forgetAll() } } },
                Item.Action("Sign out of all websites", "Deletes cookies", R.drawable.ic_public) { CookieManager.getInstance().removeAllCookies(null); say("Cookies deleted") },
                Item.Action("Clear what websites stored", "Data kept by pages you opened in the app", R.drawable.ic_storage) { WebStorage.getInstance().deleteAllData(); say("Website data deleted") },
            )),
        )),
        SettingsDef("network", "Network", "Secure DNS, proxy, browser identity", R.drawable.ic_dns, listOf(
            Group("Connection", listOf(
                Item.Choice("Secure DNS", Dns.map { it.first }, Dns.indexOfFirst { it.second == s.dns }.coerceAtLeast(0), R.drawable.ic_dns) { i ->
                    set { copy(dns = Dns[i].second) }
                    context.getSharedPreferences("network", Context.MODE_PRIVATE).edit { putInt("doh_provider", Dns[i].second) }
                    say("Takes effect when Komanoki starts again")
                },
                Item.Custom("Proxy: HTTP or SOCKS") { ProxyLine(s, say) },
                Item.Toggle("Try even when Android says offline", "For VPNs and networks Android misjudges", R.drawable.ic_cloud_off, s.ignoreOffline) { v -> set { copy(ignoreOffline = v) }; c.net.recheck() },
                Item.Custom("Browser identity") {
                    var open by remember { mutableStateOf(false) }
                    Line("Browser identity", body = s.userAgent.ifEmpty { "Standard" }, icon = R.drawable.ic_language) { open = true }
                    if (open) Ask("Browser identity", "User agent", s.userAgent.ifEmpty { c.network.defaultUserAgentProvider() }, close = { open = false }) { v ->
                        set { copy(userAgent = v) }
                        context.getSharedPreferences("network", Context.MODE_PRIVATE).edit { putString("user_agent", v) }
                        say("Takes effect when Komanoki starts again")
                    }
                },
            )),
        )),
        SettingsDef("data", "Backup and sync", "One file, or a folder of yours", R.drawable.ic_cloud_sync, listOf(
            Group("Backup", listOf(
                Item.Action("Back up", "Library, shelves, history, trackers, sources and settings", R.drawable.ic_save) { save.launch("komanoki-${LocalDate.now()}.json") },
                Item.Action("Restore", "Adds to what is here. Also reads Kotatsu, Tachiyomi and Mihon backups", R.drawable.ic_upload_file) { restore.launch(arrayOf("*/*")) },
            )),
            Group("Backups by themselves", buildList {
                add(Item.Action("Folder", if (s.backupFolder.isEmpty()) "Choose where backups go" else folderName(s.backupFolder), R.drawable.ic_folder) { backupFolder() })
                add(Item.Custom("Send backups to Telegram") { TelegramLine(1, 3, say) })
                add(Item.Choice("How often to back up", BackupDays.map { if (it == 0) "Never" else if (it == 1) "Every day" else "Every $it days" }, BackupDays.indexOf(s.backupEvery).coerceAtLeast(0), R.drawable.ic_schedule) { i -> set { copy(backupEvery = BackupDays[i]) }; BackupWorker.schedule(context) })
                add(Item.Choice("Backups to keep", Keeps.map { "The last $it" }, Keeps.indexOf(s.backupKeep).coerceAtLeast(0), R.drawable.ic_storage) { i -> set { copy(backupKeep = Keeps[i]) } })
                add(Item.Action("Make one now", if (s.backupAt == 0L) "None made yet" else "Last ${DateUtils.getRelativeTimeSpanString(s.backupAt)}", R.drawable.ic_save) { attempt { c.autoBackup.run() } })
            }),
            Group("Kotatsu", listOf(Item.Custom("Kotatsu sync server") { KotatsuSyncLine(say) })),
            Group("Sync between devices", buildList {
                if (s.syncFolder.isEmpty()) add(Item.Action("Choose a folder", "Pick one that Drive, Nextcloud, Syncthing or similar keeps in sync. Your devices meet there; no Komanoki account needed", R.drawable.ic_cloud_sync) { folder() })
                else {
                    add(Item.Action("Sync now", if (s.syncedAt == 0L) "Not yet" else "Last ${DateUtils.getRelativeTimeSpanString(s.syncedAt)}", R.drawable.ic_sync) { attempt { c.sync.run() } })
                    add(Item.Action("Stop syncing", folderName(s.syncFolder), R.drawable.ic_close) { set { copy(syncFolder = "") }; SyncWorker.schedule(context) })
                }
            }),
            Group("Library list", listOf(
                Item.Custom("Import from a list") { ImportList(say) },
            )),
            Group("Cleaning up", listOf(
                Item.Action("Forget titles outside your library", "Removes leftovers of browsing", R.drawable.ic_delete_sweep) { attempt { c.db.manga().prune(Long.MAX_VALUE); "Done" } },
            )),
        )),
        SettingsDef("app", "Komanoki", "Updates, language, reports", R.drawable.ic_info, listOf(
            Group("The app", listOf(
                Item.Toggle("Look for app updates", "Once a day, from GitHub", R.drawable.ic_update, s.appUpdates) { v -> set { copy(appUpdates = v) } },
                Item.Action("Check now", "Version ${BuildConfig.VERSION_NAME}", R.drawable.ic_refresh) { go.to(UpdateKey) },
                Item.Action("What changed", "The notes of every version", R.drawable.ic_newspaper) { go.to(ChangesKey) },
                Item.Action("Guide", "How everything works", R.drawable.ic_menu_book) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/notsopreety/Komanoki/blob/main/docs/GUIDE.md".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                Item.Action("Welcome tour", null, R.drawable.ic_school) { set { copy(welcomed = false) } },
                Item.Action("Share a problem report", "What went wrong lately, without your library", R.drawable.ic_build) { Reports.share(context) },
                Item.Action("About", null, R.drawable.ic_info) { go.to(AboutKey) },
            )),
        )),
    )
}

private val DetailTabs = listOf("Chapters", "Pages", "Details", "Similar")
private val PagesAhead = listOf(0, 1, 2, 4, 6, 10, 20)

@Composable
private fun ChecksLine() {
    val context = LocalContext.current
    var lines by remember { mutableStateOf<List<String>?>(null) }
    Line("What the checks did", icon = R.drawable.ic_format_list, body = "For finding out why a chapter was missed") { lines = CheckLog.read(context) }
    lines?.let { all ->
        AlertDialog(
            { lines = null }, title = { Text("What the checks did") },
            text = { LazyColumn { items(all.asReversed().size) { Text(all.asReversed()[it], Modifier.padding(vertical = 2.dp), style = MaterialTheme.typography.bodySmall) }; if (all.isEmpty()) item { Text("No check has run yet.") } } },
            confirmButton = { Button({ lines = null }, ButtonDefaults.shapes()) { Text("Done") } },
            dismissButton = { if (all.isNotEmpty()) TextButton({ CheckLog.clear(context); lines = emptyList() }, ButtonDefaults.shapes()) { Text("Clear") } },
        )
    }
}

/** Three places of the user's choice, in their order. */
@Composable
private fun Places(chosen: List<String>, set: (List<String>) -> Unit) {
    val mine = chosen.filter { it != "Home" && it != "You" }
    val rows = mine.mapNotNull { n -> DockPlaces.firstOrNull { it.first == n } } + DockPlaces.filter { it.first !in mine }
    fun save(list: List<String>) = set(listOf("Home") + list + "You")
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        rows.forEachIndexed { i, (name, label, icon) ->
            val at = mine.indexOf(name)
            Line(
                label, i, rows.size, icon, if (at < 0 && mine.size >= 3) "Take another one out first" else null, enabled = at >= 0 || mine.size < 3,
                trail = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (at > 0) Tool(R.drawable.ic_keyboard_arrow_up, "Move $label up") { save(mine.toMutableList().also { it.add(at - 1, it.removeAt(at)) }) }
                        Switch(at >= 0, null)
                    }
                },
            ) { save(if (at >= 0) mine - name else mine + name) }
        }
        Text("Home and You always stay.", Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WidgetShelf(now: Long, set: (Long) -> Unit) {
    val c = LocalContainer.current
    val shelves by remember { c.db.categories().observe() }.collectAsStateWithLifecycle(emptyList())
    var open by remember { mutableStateOf(false) }
    val ids = listOf(0L) + shelves.map { it.category.id }
    val names = listOf("Whole library") + shelves.map { it.category.name }
    Line("Shelf in the library widget", icon = R.drawable.ic_label, body = names[ids.indexOf(now).coerceAtLeast(0)]) { open = true }
    if (open) Pick("Show in the widget", names, setOf(ids.indexOf(now).coerceAtLeast(0)), false, { open = false }) { set(ids[it.first()]) }
}

private enum class Flashing(val pages: Int, val label: String) { Never(0, "Never"), Every(1, "Every page"), Third(3, "Every 3 pages"), Fifth(5, "Every 5 pages"), Tenth(10, "Every 10 pages") }

private val Flashes = Flashing.entries

/** The screen in nine areas. Tap one to choose what it does. */
@Composable
private fun TapGrid(s: AppSettings, set: (AppSettings.() -> AppSettings) -> Unit) {
    var long by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Int?>(null) }
    val grid = if (long) s.gridLong else s.grid
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Choice(listOf(false, true), long, { long = it }, { if (it) "Long press" else "Tap" })
            for (row in 0..2) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (col in 0..2) {
                    val i = row * 3 + col
                    val action = grid[i]
                    Surface({ editing = i }, Modifier.weight(1f).heightIn(min = 84.dp), shape = MaterialTheme.shapes.large, color = if (action == TapAction.Controls || action == TapAction.Nothing) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.secondaryContainer) {
                        Column(Modifier.padding(6.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                            Symbol(action.icon)
                            Text(action.label, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            TextButton({ set { copy(grid = AppSettings().grid, gridLong = AppSettings().gridLong) } }, ButtonDefaults.shapes()) { Text("Reset") }
        }
    }
    editing?.let { i ->
        Pick("${listOf("Top", "Middle", "Bottom")[i / 3]} ${listOf("left", "centre", "right")[i % 3]}", TapAction.entries.map { it.label }, setOf(grid[i].ordinal), false, { editing = null }) { picked ->
            val action = TapAction.entries[picked.first()]
            set { if (long) copy(gridLong = gridLong.toMutableList().also { it[i] = action }) else copy(grid = grid.toMutableList().also { it[i] = action }) }
        }
    }
}

private val BackupDays = listOf(0, 1, 2, 7, 14, 30)
private val Keeps = listOf(1, 3, 5, 10, 30)
private val Hours = listOf(3, 6, 8, 12, 24, 48, 168)
private val Ahead = listOf(0, 1, 3, 5, 10)
private val Delays = listOf(0, 1, 5, 15, 60)
private val Languages = listOf("en", "es", "fr", "de", "pt", "it", "id", "vi", "tr", "ru", "ar", "hi", "ne", "ja", "ko", "zh", "th", "pl", "uk")
private val Dns = listOf(
    "System" to -1, "Cloudflare" to 1, "Google" to 2, "AdGuard" to 3, "Quad9" to 4, "AliDNS" to 5, "DNSPod" to 6, "360" to 7, "Quad 101" to 8, "Mullvad" to 9, "Control D" to 10, "Njalla" to 11, "Shecan" to 12,
)

@Composable
fun SettingsScreen(go: Go) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val pages = rememberPages(go) { scope.launch { snackbar.showSnackbar(it) } }
    var find by rememberSaveable { mutableStateOf("") }
    SubPage("Settings", go.back, snackbar = snackbar) {
        item(key = "find") { SearchField(find, { find = it }, "Find a setting", Modifier.padding(bottom = 12.dp)) }
        val text = find.trim()
        if (text.length < 2) itemsIndexed(pages, key = { _, p -> p.id }) { i, p -> Line(p.title, i, pages.size, p.icon, p.body) { go.to(SettingsPageKey(p.id)) } }
        else {
            val hits = pages.flatMap { p -> p.groups.flatMap { g -> g.items.map { Triple(p, g, it) } } }.filter { (_, g, it) -> it.title.contains(text, true) || it.body?.contains(text, true) == true || g.title.contains(text, true) }
            hits.groupBy { it.first }.forEach { (p, list) ->
                item(key = "t${p.id}") { SectionTitle(p.title) }
                itemsIndexed(list, key = { i, _ -> "${p.id}$i" }) { i, hit -> Draw(hit.third, i, list.size) }
            }
            if (hits.isEmpty()) item { Message(R.drawable.ic_search, "No such setting", "Try another word.") }
        }
    }
}

@Composable
fun SettingsPage(id: String, go: Go) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val page = rememberPages(go) { scope.launch { snackbar.showSnackbar(it) } }.first { it.id == id }
    SubPage(page.title, go.back, snackbar = snackbar) {
        page.groups.forEach { g ->
            item(key = "g${g.title}") { SectionTitle(g.title) }
            itemsIndexed(g.items, key = { _, it -> "${g.title}/${it.title}" }) { i, it -> Draw(it, i, g.items.size) }
        }
    }
}

@Composable
private fun Draw(item: Item, i: Int, n: Int) {
    when (item) {
        is Item.Toggle -> SwitchLine(item.title, item.on, i, n, item.icon, item.body, item.enabled, item.set)
        is Item.Action -> Line(item.title, i, n, item.icon, item.body, enabled = item.enabled, onClick = item.run)
        is Item.Custom -> item.draw()
        is Item.Choice -> {
            var open by remember { mutableStateOf(false) }
            Line(item.title, i, n, item.icon, item.options.getOrNull(item.chosen)) { open = true }
            if (open) Pick(item.title, item.options.mapIndexed { k, o -> item.hints?.let { "$o\n${it[k]}" } ?: o }, setOf(item.chosen), false, { open = false }) { it.firstOrNull()?.let(item.set) }
        }
        is Item.Amount -> Surface(shape = if (n == 1) MaterialTheme.shapes.large else MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(16.dp, 12.dp)) {
                Row { Text(item.title, Modifier.weight(1f)); Text(item.label, color = MaterialTheme.colorScheme.primary) }
                // The slider keeps its own value while dragging; storing on every pixel would stutter.
                var now by remember(item.value) { mutableFloatStateOf(item.value) }
                Slider(now, { now = it }, Modifier.semantics { contentDescription = item.title }, valueRange = item.range, steps = item.steps, onValueChangeFinished = { item.set(now) })
            }
        }
    }
}

/** The chosen seed turns from a circle into a cookie, so selection does not rely on colour alone. */
@Composable
private fun Seeds(selected: Int, onSelect: (Int) -> Unit) {
    FlowRow(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SeedChoices.forEachIndexed { i, seed ->
            val on = seed == selected
            Box(
                Modifier.size(52.dp).clip((if (on) MaterialShapes.Cookie9Sided else MaterialShapes.Circle).toShape()).background(Color(seed))
                    .selectable(on, role = Role.RadioButton) { onSelect(seed) }.semantics { contentDescription = "Accent colour ${i + 1}" },
                contentAlignment = Alignment.Center,
            ) { if (on) Icon(painterResource(R.drawable.ic_check), null, tint = Color.White) }
        }
    }
}

/** Words the reader wants to see instead of others, such as a name translated differently in every chapter. */
@Composable
private fun Swaps(swaps: List<Swap>, set: (List<Swap>) -> Unit) {
    var open by remember { mutableStateOf<Int?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        swaps.forEachIndexed { i, swap ->
            Line(swap.find, i, swaps.size + 1, R.drawable.ic_text_fields, if (swap.with.isEmpty()) "Removed" else "Shown as ${swap.with}", trail = {
                Tool(R.drawable.ic_delete, "Delete ${swap.find}") { set(swaps.filterIndexed { n, _ -> n != i }) }
            }) { open = i }
        }
        Line("Add a swap", swaps.size, swaps.size + 1, R.drawable.ic_add, "For names and phrases in novels") { open = swaps.size }
    }
    open?.let { i ->
        val old = swaps.getOrNull(i) ?: Swap("", "")
        var find by rememberSaveable(i) { mutableStateOf(old.find) }
        var with by rememberSaveable(i) { mutableStateOf(old.with) }
        var pattern by rememberSaveable(i) { mutableStateOf(old.pattern) }
        val bad = pattern && runCatching { Regex(find) }.isFailure
        AlertDialog(
            onDismissRequest = { open = null }, title = { Text("Swap words") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(find, { find = it }, label = { Text("Find") }, isError = bad, supportingText = if (bad) ({ Text("This pattern is not complete") }) else null)
                    OutlinedTextField(with, { with = it }, label = { Text("Show instead") })
                    Row(Modifier.fillMaxWidth().toggleable(pattern, role = Role.Switch) { pattern = it }, verticalAlignment = Alignment.CenterVertically) {
                        Text("Regular expression", Modifier.weight(1f)); Switch(pattern, null)
                    }
                }
            },
            confirmButton = {
                Button({ open = null; val new = Swap(find, with, pattern); set(if (i < swaps.size) swaps.mapIndexed { n, s -> if (n == i) new else s } else swaps + new) }, enabled = find.isNotEmpty() && !bad, shapes = ButtonDefaults.shapes()) { Text("Save") }
            },
            dismissButton = { TextButton({ open = null }, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
        )
    }
}
