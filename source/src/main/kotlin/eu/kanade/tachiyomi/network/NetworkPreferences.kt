package eu.kanade.tachiyomi.network

import android.content.SharedPreferences

/** Network settings. Values are read once, when [NetworkHelper] builds its client. */
class NetworkPreferences(private val prefs: SharedPreferences) {
    val dohProvider: Int get() = prefs.getInt("doh_provider", -1)
    val defaultUserAgent: String
        get() = prefs.getString("user_agent", null)?.takeIf { it.isNotBlank() } ?: "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/130.0.6723.102 Mobile Safari/537.36"
}
