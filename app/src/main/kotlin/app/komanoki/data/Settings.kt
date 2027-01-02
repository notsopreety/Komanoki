package app.komanoki.data

import app.komanoki.net.ProxyKind
import kotlinx.serialization.json.JsonArray
import android.content.SharedPreferences
import android.net.Network
import androidx.core.content.edit
import app.komanoki.App
import app.komanoki.R
import app.komanoki.extension.Extensions
import app.komanoki.novel.Translation
import app.komanoki.track.Trackers
import app.komanoki.ui.Locked
import app.komanoki.ui.components.Page
import app.komanoki.ui.reader.LongStrip
import java.time.Instant
import java.util.Date
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

enum class ThemeMode { System, Light, Dark }

enum class ReaderMode(val label: String) {
    Auto("Auto"), LongStrip("Long strip"), Vertical("Page by page, down"), LeftToRight("Left to right"), RightToLeft("Right to left"),
}

/** The smaller copies come from the wsrv.nl image service, so anything but [Original] is opt-in. */
enum class SourceSort(val label: String) { Mine("My order"), Name("Name"), Language("Language"), Reliable("Most reliable"), Fast("Fastest") }

enum class SaveAs(val label: String) { Cbz("One CBZ file per chapter"), Folder("A folder of pictures per chapter") }

enum class ImageService(val label: String, val hint: String) {
    Wsrv("wsrv.nl", "Free and fast"), ZeroMs("v.recipes", "Another route when wsrv.nl is blocked; keeps the full size"), Own("My own server", "An address running the same software as wsrv.nl"),
}

enum class Quality(val label: String, val hint: String) {
    Original("Original", "Straight from the source"),
    Adaptive("Adaptive", "Smaller images while the connection is slow"),
    Metered("On mobile data", "Smaller images unless you are on Wi-Fi"),
    Saver("Data saver", "Always smaller images"),
}

enum class PageTint(val label: String) { None("None"), Warm("Warm"), Grey("Grey"), Invert("Invert") }

enum class LibrarySort(val label: String) {
    Recent("Recently read"), Updated("Latest chapter"), Unread("Most unread"), Title("Title"), Added("Date added"), Chapters("Most chapters"), Score("Your score"), Random("Shuffle"),
}

enum class LibraryView(val label: String) { Comfortable("Comfortable"), Compact("Compact"), Covers("Covers only"), List("List") }

enum class SwipeAction(val label: String) { None("Nothing"), Read("Mark read"), Bookmark("Bookmark"), Download("Download") }

/** Where a tap turns the page. */
enum class TapZones(val label: String, val hint: String) {
    Sides("Sides", "Left and right edges"),
    LShape("L-shaped", "Top and left go back, bottom and right go on"),
    Kindle("One-handed", "Almost everywhere goes on"),
    Edges("Edges", "Both sides go on, the bottom middle goes back"),
    Off("Off", "Taps only show the controls"),
    Custom("My own grid", "Nine areas, each with a tap and a long press"),
}

enum class TapAction(val label: String, val icon: Int) {
    Next("Next page", R.drawable.ic_arrow_forward), Back("Previous page", R.drawable.ic_arrow_back),
    NextChapter("Next chapter", R.drawable.ic_skip_next), PreviousChapter("Previous chapter", R.drawable.ic_skip_previous),
    Controls("Show controls", R.drawable.ic_visibility_off), Options("Reader options", R.drawable.ic_tune),
    Bookmark("Bookmark page", R.drawable.ic_bookmark_add), Nothing("Nothing", R.drawable.ic_close),
}

/** How a page sits on the screen before it is zoomed. */
enum class Fit(val label: String) { Whole("Page"), Width("Width"), Height("Height") }

enum class ReaderButton(val label: String, val icon: Int) {
    Bookmark("Bookmark page", R.drawable.ic_bookmark_add), Pages("All pages", R.drawable.ic_view_day), Roll("Scroll by itself", R.drawable.ic_swipe_down),
    Rotate("Turn the screen", R.drawable.ic_screen_rotation), Website("Open website", R.drawable.ic_public),
}

enum class PageTurn(val label: String) { Slide("Slide"), Curl("Paper"), Fade("Fade"), None("Instant") }

enum class PageBackground(val label: String) { Theme("Theme"), Black("Black"), Grey("Grey"), White("White") }

enum class Turn(val label: String) { Free("Free"), Portrait("Portrait"), Landscape("Landscape"), LockedPortrait("Locked portrait"), LockedLandscape("Locked landscape") }

enum class NovelFont(val label: String) { App("Default"), Serif("Serif"), Sans("Sans"), Mono("Mono"), Own("Your font") }

enum class NovelPaper(val label: String, val back: Int, val ink: Int) {
    Theme("Theme", 0, 0), White("White", 0xFFFFFFFF.toInt(), 0xFF1B1B1B.toInt()), Sepia("Sepia", 0xFFF4ECD8.toInt(), 0xFF4A3B28.toInt()),
    Mint("Mint", 0xFFDDEBDA.toInt(), 0xFF24382A.toInt()), Night("Night", 0xFF1A1C22.toInt(), 0xFFC6C9D2.toInt()), Black("Black", 0xFF000000.toInt(), 0xFFB8B8B8.toInt()),
}

/** Everything the user can choose. Stored as one JSON value, so a new field only needs a default. */
enum class Palette(val label: String) {
    Calm("Calm"), Vivid("Vivid"), Playful("Playful"), Rainbow("Rainbow"), Fruit("Fruit salad"), True("True to colour"), Muted("Muted"), Grey("Black and white"),
}

@Serializable
data class SavedSearch(
    val source: Long,
    val name: String,
    val sort: String,
    val text: String = "",
    val status: String? = null,
    val genres: Map<String, String> = emptyMap(),
    /** Choices in a source's own filters, in the order it lists them. */
    val native: JsonArray? = null,
)

/** What a cover in the library says about your progress. */
enum class ProgressStyle(val label: String) { None("Nothing"), Read("Percent read"), Left("Percent left"), ChaptersRead("Chapters read"), ChaptersLeft("Chapters left") }

@Serializable
data class Swap(val find: String, val with: String, val pattern: Boolean = false)

@Serializable
data class AppSettings(
    val theme: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = true,
    val seed: Int = 0xFFB3532F.toInt(),
    val pureBlack: Boolean = false,
    val coverColors: Boolean = true,
    val readerMode: ReaderMode = ReaderMode.Auto,
    val twoPages: Boolean = true,
    val keepScreenOn: Boolean = true,
    val sourceId: Long = 80010001L,
    val quality: Quality = Quality.Original,
    val showAdult: Boolean = false,
    val insights: Boolean = true,
    val incognito: Boolean = false,
    val wifiOnly: Boolean = true,
    val downloadsPaused: Boolean = false,
    val checkUpdates: Boolean = false,
    val librarySort: LibrarySort = LibrarySort.Recent,
    val dim: Float = 0f,
    val tint: PageTint = PageTint.None,
    val scrollSpeed: Float = 0.35f,

    // Look
    /** How colourful a palette grows from the accent colour. */
    val palette: Palette = Palette.Calm,
    /** Searches worth keeping, each for one source. */
    val searches: List<SavedSearch> = emptyList(),
    /** Words to swap while a novel is read. */
    val swaps: List<Swap> = emptyList(),
    /** Places in the dock, by name. Home and You are always there. */
    val tabs: List<String> = listOf("Home", "Library", "Activity", "Browse", "You"),
    val startTab: String = "Home",
    val confirmExit: Boolean = false,
    /** The shelf the library widget shows; 0 is everything. */
    val widgetShelf: Long = 0,
    // Home and library
    val homeNovels: Boolean = false,
    val libraryView: LibraryView = LibraryView.Comfortable,
    /** Tiles per row; 0 fits them to the window. */
    val columns: Int = 0,
    val badgeUnread: Boolean = true,
    val badgeSaved: Boolean = false,
    val badgeSource: Boolean = false,
    val showCategoryTabs: Boolean = true,
    val progress: ProgressStyle = ProgressStyle.None,
    val chapterGrid: Boolean = false,
    // Suggestions
    /** Genres that are never suggested. */
    val excludedGenres: List<String> = emptyList(),
    val suggestNotify: Boolean = false,
    /** Keeps adult titles out of history, statistics and trackers. */
    val adultIncognito: Boolean = false,
    /** Keeps adult titles out of notifications, suggestions, the widget and the shortcut. */
    val adultQuiet: Boolean = true,
    // New chapters
    val checkEveryHours: Int = 8,
    val checkOnWifi: Boolean = false,
    val skipFinished: Boolean = true,
    val skipUnstarted: Boolean = false,
    val downloadNew: Boolean = false,
    val downloadAhead: Int = 0,
    val deleteAfterRead: Boolean = false,
    // Chapters
    val swipeRight: SwipeAction = SwipeAction.Read,
    val swipeLeft: SwipeAction = SwipeAction.Download,
    // Reader
    val tapZones: TapZones = TapZones.Sides,
    val invertTaps: Boolean = false,
    val volumeKeys: Boolean = true,
    val pageTurn: PageTurn = PageTurn.Slide,
    val background: PageBackground = PageBackground.Theme,
    val turn: Turn = Turn.Free,
    val cropBorders: Boolean = false,
    /** Share of the width left empty on both sides of a long strip, in percent. */
    val sidePadding: Int = 0,
    val splitWide: Boolean = false,
    val pageNumber: Boolean = true,
    val stripGaps: Boolean = false,
    val skipRead: Boolean = false,
    /** What each ninth of the screen does, row by row, for [TapZones.Custom]. */
    val grid: List<TapAction> = listOf(TapAction.Back, TapAction.Back, TapAction.Next, TapAction.Back, TapAction.Controls, TapAction.Next, TapAction.Back, TapAction.Next, TapAction.Next),
    val gridLong: List<TapAction> = List(9) { TapAction.Options },
    val readerButtons: Set<ReaderButton> = setOf(ReaderButton.Bookmark, ReaderButton.Roll),
    val fit: Fit = Fit.Whole,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val infoBar: Boolean = false,
    /** Pulling past the first page goes back a chapter. */
    val pullBack: Boolean = true,
    /** Blanks an e-ink screen after this many pages; 0 never does. */
    val flashEvery: Int = 0,
    val flashWhite: Boolean = false,
    val highRefresh: Boolean = false,
    // Novels
    val novelSize: Int = 18,
    val novelSpacing: Float = 1.6f,
    val novelMargin: Int = 20,
    val novelIndent: Boolean = false,
    val novelJustify: Boolean = false,
    val novelFont: NovelFont = NovelFont.App,
    val novelPaper: NovelPaper = NovelPaper.Theme,
    val voiceRate: Float = 1f,
    val voicePitch: Float = 1f,
    val voice: String = "",
    // Extensions
    val systemInstall: Boolean = false,
    /** Fixes for the built-in sources between app releases. */
    val sourceUpdates: Boolean = true,
    // Privacy
    val appLock: Boolean = false,
    val lockAfterMinutes: Int = 0,
    val hideInRecents: Boolean = false,
    val quietNotifications: Boolean = false,
    // Network
    val dns: Int = -1,
    val userAgent: String = "",
    // The app itself
    val appUpdates: Boolean = true,
    val updateCheckedAt: Long = 0,
    val skippedVersion: String = "",
    val welcomed: Boolean = false,
    // Trackers
    val trackOnRead: Boolean = true,
    val trackOnAdd: Boolean = true,
    // Translation
    val translator: String = "google",
    val translateTo: String = "en",
    /** The folder devices meet in to sync, as a content address. */
    val syncFolder: String = "",
    val syncedAt: Long = 0,
    val sourceSort: SourceSort = SourceSort.Mine,
    // Backups by themselves
    val backupFolder: String = "",
    /** Days between backups; 0 makes none. */
    val backupEvery: Int = 0,
    val backupKeep: Int = 5,
    val backupAt: Long = 0,
    // Folders
    /** Gets a copy of every saved chapter. */
    val copyFolder: String = "",
    val copyAs: SaveAs = SaveAs.Cbz,
    /** Searched for new books and comics at every start. */
    val watched: List<String> = emptyList(),
    // Connection
    val proxyKind: ProxyKind = ProxyKind.None,
    val proxyHost: String = "",
    val proxyPort: Int = 8080,
    val proxyUser: String = "",
    val imageService: ImageService = ImageService.Wsrv,
    val imageServer: String = "",
    /** Loads only the next few pages ahead on mobile data. */
    val lightAhead: Boolean = true,
    /** Shows what is being read through the Discord app. */
    val discord: Boolean = false,
    val discordPrivate: Boolean = false,
    // Title pages
    val backdrop: Float = 0.55f,
    val backdropBlur: Int = 28,
    val shortAbout: Boolean = true,
    val detailTab: String = "Chapters",
    val pagesTab: Boolean = true,
    val similarTab: Boolean = true,
    val readingTime: Boolean = true,
    // Dock
    val dockLabels: Boolean = true,
    val dockHides: Boolean = false,
    val continueButton: Boolean = true,
    val recentShortcuts: Boolean = true,
    val hints: Set<Hint> = Hint.entries.toSet(),
    // More about the reader
    val stripZoom: Boolean = true,
    val fullscreen: Boolean = true,
    val chapterPopup: Boolean = true,
    val infoBarClear: Boolean = false,
    /** Pages loaded ahead; 0 follows the connection. */
    val pagesAhead: Int = 0,
    /** Fewer colours per pixel, half the memory. */
    val lowMemory: Boolean = false,
    val zoomButtons: Boolean = false,
    /** Arrow keys and taps mean the same in every mode. */
    val fixedSides: Boolean = false,
    val swapKeys: Boolean = false,
    /** The reader gets a window of its own, so several can be open. */
    val readerWindow: Boolean = false,
    val eraseGesture: Boolean = false,
    val speakButton: Boolean = true,
    // More about checks and the connection
    /** Also looks at titles that were read but not saved. */
    val checkHistory: Boolean = false,
    val suggestOnWifi: Boolean = false,
    /** Tries the network even when Android says there is none. */
    val ignoreOffline: Boolean = false,
    val screenshots: Screenshots = Screenshots.Allowed,
    val keepStats: Boolean = true,
    /** Where single pages go; empty is the gallery. */
    val pageFolder: String = "",
    val askPageFolder: Boolean = false,
    val sourceGrid: Boolean = false,
    /** Titles kept at the top of the library, as "source|address". */
    val pinned: Set<String> = emptySet(),
    /** Fetches the chapter a title would open with as soon as its page is open. */
    val fetchEarly: FetchEarly = FetchEarly.Wifi,
    /** Saved chapters that were read go by themselves at every start. */
    val sweepRead: Boolean = false,
    // You
    val name: String = "",
    val picture: String = "",
)

/** When Android may take pictures of the app's screen. */
enum class Screenshots(val label: String) { Allowed("Always"), NotAdult("Not of adult titles"), NotSecret("Not while incognito"), Never("Never") }

enum class FetchEarly(val label: String) { Never("Never"), Wifi("On Wi-Fi"), Always("Always") }

val Manga.pinKey get() = "$source|$url"

/** What typing in the search field may bring up. */
enum class Hint(val label: String) { Recent("Recent searches"), Names("Titles, authors and genres"), Sources("Sources") }

fun AppSettings.hidesScreen(m: Manga?) = when (screenshots) {
    Screenshots.Allowed -> false
    Screenshots.NotAdult -> m?.adult == true
    Screenshots.NotSecret -> incognito || (m != null && secret(m))
    Screenshots.Never -> true
}

/** Titles read without a trace until the app closes. */
object Secret { val titles: MutableSet<Long> = java.util.concurrent.ConcurrentHashMap.newKeySet() }

/** True when reading [m] should leave no trace. */
fun AppSettings.secret(m: Manga) = incognito || m.id in Secret.titles || (adultIncognito && m.adult)

/** Small synchronous store, so the very first frame already has the right theme. */
class Settings(private val prefs: SharedPreferences) {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    @Synchronized
    fun update(block: AppSettings.() -> AppSettings) {
        _state.value = _state.value.block()
        prefs.edit { putString(KEY, export()) }
    }

    fun export(): String = Format.encodeToString(AppSettings.serializer(), _state.value)

    /** Takes settings from a backup; what belongs to this device stays. */
    fun import(text: String) {
        val s = Format.decodeFromString(AppSettings.serializer(), text)
        update {
            s.copy(
                appLock = appLock, updateCheckedAt = updateCheckedAt, welcomed = true, picture = picture, syncFolder = syncFolder, syncedAt = syncedAt, backupFolder = backupFolder, backupAt = backupAt, pageFolder = pageFolder,
                copyFolder = copyFolder, watched = watched, proxyKind = proxyKind, proxyHost = proxyHost, proxyPort = proxyPort, proxyUser = proxyUser,
            )
        }
    }

    private fun load(): AppSettings {
        prefs.getString(KEY, null)?.let { text -> runCatching { return Format.decodeFromString(AppSettings.serializer(), text) } }
        // Before 0.3 each setting had a key of its own.
        val d = AppSettings()
        return AppSettings(
            theme = enumOr(prefs.getString("theme", null), d.theme),
            dynamicColor = prefs.getBoolean("dynamic", d.dynamicColor),
            seed = prefs.getInt("seed", d.seed),
            pureBlack = prefs.getBoolean("black", d.pureBlack),
            coverColors = prefs.getBoolean("coverColors", d.coverColors),
            readerMode = enumOr(prefs.getString("reader", null), d.readerMode),
            twoPages = prefs.getBoolean("twoPages", d.twoPages),
            keepScreenOn = prefs.getBoolean("screenOn", d.keepScreenOn),
            sourceId = prefs.getLong("source", d.sourceId),
            quality = enumOr(prefs.getString("quality", null), d.quality),
            showAdult = prefs.getBoolean("adult", d.showAdult),
            insights = prefs.getBoolean("insights", d.insights),
            incognito = prefs.getBoolean("incognito", d.incognito),
            wifiOnly = prefs.getBoolean("wifiOnly", d.wifiOnly),
            downloadsPaused = prefs.getBoolean("downloadsPaused", d.downloadsPaused),
            checkUpdates = prefs.getBoolean("checkUpdates", d.checkUpdates),
            librarySort = enumOr(prefs.getString("librarySort", null), d.librarySort),
            dim = prefs.getFloat("dim", d.dim),
            tint = enumOr(prefs.getString("tint", null), d.tint),
            scrollSpeed = prefs.getFloat("scrollSpeed", d.scrollSpeed),
        )
    }

    private companion object {
        const val KEY = "all"
        val Format = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    }
}

inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: default
