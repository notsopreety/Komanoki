package app.komanoki.data

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { System, Light, Dark }

enum class ReaderMode(val label: String) {
    Auto("Auto"), LongStrip("Long strip"), LeftToRight("Left to right"), RightToLeft("Right to left"),
}

/** The smaller copies come from the wsrv.nl image service, so anything but [Original] is opt-in. */
enum class Quality(val label: String, val hint: String) {
    Original("Original", "Straight from the source"),
    Adaptive("Adaptive", "Smaller images while the connection is slow"),
    Saver("Data saver", "Always smaller images"),
}

enum class PageTint(val label: String) { None("None"), Warm("Warm"), Grey("Grey"), Invert("Invert") }

enum class LibrarySort(val label: String) {
    Recent("Recently read"), Updated("Latest chapter"), Unread("Most unread"), Title("Title"), Added("Date added"),
}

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
)

/** Small synchronous store, so the very first frame already has the right theme. */
class Settings(private val prefs: SharedPreferences) {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    fun update(block: AppSettings.() -> AppSettings) {
        val s = _state.value.block()
        _state.value = s
        prefs.edit {
            putString("theme", s.theme.name)
            putBoolean("dynamic", s.dynamicColor)
            putInt("seed", s.seed)
            putBoolean("black", s.pureBlack)
            putBoolean("coverColors", s.coverColors)
            putString("reader", s.readerMode.name)
            putBoolean("twoPages", s.twoPages)
            putBoolean("screenOn", s.keepScreenOn)
            putLong("source", s.sourceId)
            putString("quality", s.quality.name)
            putBoolean("adult", s.showAdult)
            putBoolean("insights", s.insights)
            putBoolean("incognito", s.incognito)
            putBoolean("wifiOnly", s.wifiOnly)
            putBoolean("downloadsPaused", s.downloadsPaused)
            putBoolean("checkUpdates", s.checkUpdates)
            putString("librarySort", s.librarySort.name)
            putFloat("dim", s.dim)
            putString("tint", s.tint.name)
            putFloat("scrollSpeed", s.scrollSpeed)
        }
    }

    private fun load(): AppSettings {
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
}

inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: default
