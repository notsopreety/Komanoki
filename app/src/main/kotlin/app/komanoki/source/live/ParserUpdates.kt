package app.komanoki.source.live

import android.app.Application
import android.content.SharedPreferences
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import app.komanoki.BuildConfig
import app.komanoki.data.Settings
import app.komanoki.net.Net
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.buffer
import okio.sink
import org.koitharu.kotatsu.parsers.ParsersApi
import org.koitharu.kotatsu.parsers.ParsersBundle
import org.koitharu.kotatsu.parsers.exception.AuthRequiredException
import org.koitharu.kotatsu.parsers.exception.TooManyRequestExceptions

/**
 * Takes in newer parsers between app releases, after the design of Kotatsu-Redo's ParsersUpdater.
 *
 * Only a bundle signed with Komanoki's own key is accepted. Whatever goes wrong leaves the app with the parsers it
 * was built with, and a version that failed to load or crashed the app twice is never tried again.
 */
class ParserUpdates(
    private val state: SharedPreferences,
    private val root: File,
    private val scope: CoroutineScope,
    private val settings: Settings?,
    private val net: () -> Net?,
    private val client: () -> OkHttpClient,
    private val baseUrl: String = BASE,
    keys: String = BuildConfig.SOURCES_KEY,
) {
    val possible = keys.isNotBlank()
    private val store by lazy { ParserBundleStore(root, ParsersManifest.readKeys(keys), ParserUpdates::class.java.classLoader!!) }
    private val mutex = Mutex()
    private val on get() = possible && settings?.state?.value?.sourceUpdates != false

    val checkedAt: Long get() = state.getLong(CHECKED, 0)

    /** Call once, before anything asks for a source: loads the parsers kept from the last run. */
    fun start(app: Application) {
        if (!on) return
        watchCrashes()
        val startup = ActiveParsers.beginStartup()
        Thread({
            startup.loader = Thread.currentThread()
            try {
                loadKept()
            } catch (e: Throwable) {
                Log.w(TAG, "The downloaded parsers could not be used", e)
            } finally {
                startup.finish()
            }
        }, "parsers-loader").start()
    }

    fun loadKept() {
        val version = state.getLong(ACTIVE, 0)
        if (version == 0L) return
        // A new app may come with parsers as new as these; they are then no longer needed.
        if (version <= ActiveParsers.builtIn.version || isRejected(version)) return forget(version)
        try {
            ActiveParsers.activate(guarded(version))
        } catch (e: ParsersFilesException) {
            forget(version)
        } catch (e: Throwable) {
            reject(version, e)
            forget(version)
        }
    }

    /** The user is looking at a source: a good moment to ask, at most twice a day. */
    fun tick() {
        if (on && due(TimeUnit.HOURS.toMillis(12))) scope.launch { quietly { check(TimeUnit.HOURS.toMillis(12)) } }
    }

    /**
     * True when other parsers than the failed ones are in use on return. Waits a few seconds at most, since someone
     * is watching a progress bar; a slower download still serves the next try.
     */
    suspend fun updateAfterFailure(error: Throwable, failedGeneration: Int): Boolean {
        if (ActiveParsers.generation != failedGeneration) return true
        if (!on || !error.fixable() || !due(AFTER_FAILURE)) return false
        val job = scope.async { quietly { check(AFTER_FAILURE) } }
        withTimeoutOrNull(6_000) { job.await() }
        return ActiveParsers.generation != failedGeneration
    }

    /** True if newer parsers are now in use, false if there are none. Throws when that could not be found out. */
    suspend fun checkNow(): Boolean = check(0)

    fun giveUp(bundle: ParsersBundle, cause: Throwable) {
        if (bundle === ActiveParsers.builtIn) return
        reject(bundle.version, cause)
        ActiveParsers.deactivate(bundle)
    }

    private fun due(age: Long) = System.currentTimeMillis() - checkedAt !in 0 until age

    private suspend fun quietly(block: suspend () -> Boolean): Boolean = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "No newer parsers: $e")
        false
    }

    private suspend fun check(age: Long): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!possible) return@withLock false
            if (age > 0 && (!due(age) || net()?.online?.value == false)) return@withLock false
            // Noted before asking: a failing server must not be asked again at every error.
            state.edit { putLong(CHECKED, System.currentTimeMillis()) }
            val envelope = manifest() ?: return@withLock false
            val m = store.readManifest(envelope)
            if (m.api != ParsersApi.VERSION || m.minSdk > Build.VERSION.SDK_INT || m.version <= ActiveParsers.bundle.version) return@withLock false
            if (isRejected(m.version)) throw IOException("The newest sources did not work with this version of the app")
            val file = store.newDownloadFile()
            try {
                download(m, file)
                store.install(envelope, file)
            } finally {
                file.delete()
            }
            val bundle = try {
                guarded(m.version)
            } catch (e: ParsersFilesException) {
                store.delete(m.version)
                throw e
            } catch (e: Throwable) {
                reject(m.version, e)
                store.delete(m.version)
                throw IOException("The newest sources cannot be loaded", e)
            }
            state.edit(commit = true) { putLong(ACTIVE, m.version) }
            ActiveParsers.activate(bundle)
            store.deleteAllExcept(m.version)
            true
        }
    }

    /** Leaves a mark while loading, so a crash inside is known at the next start. */
    private fun guarded(version: Long): ParsersBundle {
        val deaths = if (state.getLong(LOADING, 0) == version) state.getInt(DEATHS, 0) + 1 else 0
        check(deaths < 2) { "The app did not survive loading these parsers" }
        state.edit(commit = true) { putLong(LOADING, version); putInt(DEATHS, deaths) }
        return store.load(version).also { state.edit(commit = true) { remove(LOADING); remove(DEATHS) } }
    }

    private fun watchCrashes() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val bundle = ActiveParsers.bundle
                val inside = generateSequence(e) { it.cause }.take(5).any { c -> c.stackTrace.take(40).any { ParserBundleStore.isCodeOf(bundle, it.className) } }
                if (inside) {
                    val n = state.getInt(CRASHES, 0) + 1
                    state.edit(commit = true) { putInt(CRASHES, n) }
                    if (n >= 2) reject(bundle.version, e)
                }
            }
            before?.uncaughtException(thread, e)
        }
    }

    // A rejection counts for this build of the app only: an update of it may be what the parsers needed.
    private fun isRejected(version: Long) = "${BuildConfig.VERSION_CODE}:$version" in state.getStringSet(REJECTED, emptySet()).orEmpty()

    private fun reject(version: Long, cause: Throwable) {
        Log.w(TAG, "Gave up parsers $version", cause)
        state.edit(commit = true) {
            putStringSet(REJECTED, state.getStringSet(REJECTED, emptySet()).orEmpty().toList().takeLast(8).toSet() + "${BuildConfig.VERSION_CODE}:$version")
            remove(ACTIVE); remove(CRASHES); remove(LOADING); remove(DEATHS)
        }
    }

    private fun forget(version: Long) {
        state.edit(commit = true) { remove(ACTIVE) }
        runCatching { store.delete(version) }
    }

    /** Null when nothing was published for this contract yet. */
    private fun manifest(): ByteArray? {
        val request = Request.Builder().url("$baseUrl/parsers-v${ParsersApi.VERSION}.json").cacheControl(CacheControl.FORCE_NETWORK).build()
        return client().newBuilder().callTimeout(20, TimeUnit.SECONDS).build().newCall(request).execute().use { r ->
            if (r.code == 404) return null
            if (!r.isSuccessful) throw IOException("GitHub answered with error ${r.code}")
            val source = r.body.source()
            source.request(ParsersManifest.MAX_ENVELOPE_SIZE + 1L)
            if (source.buffer.size > ParsersManifest.MAX_ENVELOPE_SIZE) throw IOException("Too large to be a manifest")
            source.buffer.readByteArray()
        }
    }

    private fun download(m: ParsersManifest, target: File) {
        val request = Request.Builder().url("$baseUrl/${m.file}").cacheControl(CacheControl.Builder().noStore().build()).build()
        client().newBuilder().callTimeout(10, TimeUnit.MINUTES).build().newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw IOException("GitHub answered with error ${r.code}")
            val source = r.body.source()
            target.sink().buffer().use { out ->
                var total = 0L
                while (true) {
                    val n = source.read(out.buffer, 64 * 1024L)
                    if (n < 0) break
                    total += n
                    if (total > m.size) throw IOException("The download is larger than it should be")
                    out.emitCompleteSegments()
                }
            }
        }
    }

    /** No parser can help a lost connection, a missing login or a site that asks for patience. */
    private fun Throwable.fixable() = when (this) {
        is AuthRequiredException, is TooManyRequestExceptions -> false
        is java.net.UnknownHostException, is java.net.SocketTimeoutException, is java.net.ConnectException -> net()?.online?.value != false
        else -> true
    }

    private companion object {
        const val TAG = "ParserUpdates"
        const val BASE = "https://github.com/notsopreety/Komanoki/releases/download/sources"
        val AFTER_FAILURE = TimeUnit.MINUTES.toMillis(15)
        const val CHECKED = "checked"
        const val ACTIVE = "active"
        const val LOADING = "loading"
        const val DEATHS = "deaths"
        const val CRASHES = "crashes"
        const val REJECTED = "rejected"
    }
}
