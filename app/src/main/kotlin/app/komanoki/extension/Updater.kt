package app.komanoki.extension

import android.content.Context
import androidx.compose.foundation.layout.size
import app.komanoki.BuildConfig
import app.komanoki.data.Settings
import app.komanoki.data.friendly
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

data class Release(val version: String, val notes: String, val page: String, val apk: String, val size: Long, val sha256: String?)

sealed interface UpdateState {
    data object Idle : UpdateState
    data class Loading(val progress: Float) : UpdateState
    data object Installing : UpdateState
    data class Failed(val reason: String) : UpdateState
}

/** Keeps the app itself current from its GitHub releases. Android only accepts an update signed with the same key. */
class Updater(private val app: Context, private val settings: Settings, private val network: () -> NetworkHelper) {
    private val _available = MutableStateFlow<Release?>(null)
    val available = _available.asStateFlow()

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state = _state.asStateFlow()

    private val json = Json { ignoreUnknownKeys = true }

    /** Debug builds have their own package name, so a release cannot replace them. */
    val possible = !BuildConfig.DEBUG

    /** Asks at most once a day unless [force]d. Returns the newer release, or null when up to date. */
    suspend fun check(force: Boolean = false): Release? {
        val s = settings.state.value
        val now = System.currentTimeMillis()
        if (!force && (!s.appUpdates || now - s.updateCheckedAt < TimeUnit.HOURS.toMillis(24))) return _available.value
        val latest = withContext(Dispatchers.IO) {
            val text = network().client.newCall(GET("https://api.github.com/repos/$REPO/releases/latest")).awaitSuccess().use { it.body.string() }
            json.decodeFromString(GithubRelease.serializer(), text)
        }
        settings.update { copy(updateCheckedAt = now) }
        val asset = latest.assets.firstOrNull { it.name.endsWith(".apk") }
        val version = latest.tag_name.removePrefix("v")
        val release = asset?.takeIf { newer(version, BuildConfig.VERSION_NAME.substringBefore('-')) }?.let {
            Release(version, latest.body.orEmpty(), latest.html_url, it.browser_download_url, it.size, it.digest?.removePrefix("sha256:"))
        }
        _available.value = release?.takeIf { force || it.version != s.skippedVersion }
        return _available.value
    }

    /** What changed in every version so far, newest first. */
    suspend fun history(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        val text = network().client.newCall(GET("https://api.github.com/repos/$REPO/releases?per_page=30")).awaitSuccess().use { it.body.string() }
        json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(GithubRelease.serializer()), text).filter { it.tag_name.startsWith("v") }.map { it.tag_name.removePrefix("v") to it.body.orEmpty() }
    }

    fun skip() {
        _available.value?.let { r -> settings.update { copy(skippedVersion = r.version) } }
        _available.value = null
    }

    suspend fun install(release: Release) {
        if (_state.value is UpdateState.Loading || _state.value is UpdateState.Installing) return
        val file = File(app.cacheDir, "update.apk")
        _state.value = UpdateState.Loading(0f)
        try {
            withContext(Dispatchers.IO) {
                val digest = MessageDigest.getInstance("SHA-256")
                network().client.newCall(GET(release.apk)).awaitSuccess().use { response ->
                    file.outputStream().use { out ->
                        val input = response.body.byteStream()
                        val buffer = ByteArray(32 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            done += n
                            if (release.size > 0) _state.value = UpdateState.Loading(done / release.size.toFloat())
                        }
                    }
                }
                val sum = digest.digest().joinToString("") { "%02x".format(it) }
                if (release.sha256 != null && !sum.equals(release.sha256, ignoreCase = true)) error("The download is damaged. Please try again")
                _state.value = UpdateState.Installing
                installSystem(app, file, app.packageName)
            }
            _state.value = UpdateState.Idle
        } catch (e: CancellationException) {
            _state.value = UpdateState.Idle
            throw e
        } catch (e: Exception) {
            _state.value = UpdateState.Failed(e.friendly())
        } finally {
            file.delete()
        }
    }

    @Suppress("PropertyName")
    @Serializable
    private data class GithubRelease(val tag_name: String, val body: String? = null, val html_url: String, val assets: List<Asset> = emptyList())

    @Suppress("PropertyName")
    @Serializable
    private data class Asset(val name: String, val size: Long = 0, val browser_download_url: String, val digest: String? = null)

    private companion object {
        const val REPO = "notsopreety/Komanoki"
    }
}
