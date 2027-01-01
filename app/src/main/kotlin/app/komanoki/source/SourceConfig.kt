package app.komanoki.source

import android.content.SharedPreferences
import androidx.core.content.edit
import org.koitharu.kotatsu.parsers.config.ConfigKey
import org.koitharu.kotatsu.parsers.config.MangaSourceConfig

/** What the user, or the search for a working address, chose for one site of the parser library. */
class SourceConfig(private val prefs: SharedPreferences, private val name: String) : MangaSourceConfig {
    @Suppress("UNCHECKED_CAST")
    override fun <T> get(key: ConfigKey<T>): T = when (key) {
        is ConfigKey.Domain -> domain ?: key.defaultValue
        is ConfigKey.ShowSuspiciousContent, is ConfigKey.SplitByTranslations, is ConfigKey.DisableUpdateChecking,
        is ConfigKey.InterceptCloudflare,
        -> prefs.getBoolean(at(key.key), key.defaultValue as Boolean)
        is ConfigKey.UserAgent -> prefs.getString(at(key.key), null)?.ifBlank { null } ?: key.defaultValue
        is ConfigKey.PreferredImageServer -> prefs.getString(at(key.key), null) ?: key.defaultValue
    } as T

    /** Null for the parser's own first choice. */
    var domain: String?
        get() = prefs.getString(at("domain"), null)
        set(value) = prefs.edit { putString(at("domain"), value) }

    /** Waits between requests, for sites that block eager readers. */
    var slow: Boolean
        get() = prefs.getBoolean(at("slow"), false)
        set(value) = prefs.edit { putBoolean(at("slow"), value) }

    fun set(key: String, value: Boolean) = prefs.edit { putBoolean(at(key), value) }
    fun set(key: String, value: String?) = prefs.edit { putString(at(key), value) }

    private fun at(key: String) = "$name/$key"

    companion object {
        /** A bare host name, whatever was pasted; null when it is none. */
        fun host(text: String): String? = text.trim().lowercase().substringAfter("://").substringBefore('/').removeSuffix(".")
            .takeIf { Regex("[\\p{L}0-9.-]+\\.[\\p{L}0-9-]{2,}(:\\d{1,5})?").matches(it) }
    }
}
