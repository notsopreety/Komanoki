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
        )
    }
}

inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: default
