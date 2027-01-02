package app.komanoki

import app.komanoki.discord.Discord
import app.komanoki.track.Exchange
import app.komanoki.net.Proxies
import app.komanoki.data.AutoBackup
import app.komanoki.data.Kotatsu
import app.komanoki.work.Folders
import app.komanoki.opds.Opds
import eu.kanade.tachiyomi.network.JavaScriptEngine
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.json.Json
import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.room.Room
import androidx.work.WorkManager
import app.komanoki.data.Backup
import app.komanoki.data.Chapter
import app.komanoki.data.Db
import app.komanoki.data.Insights
import app.komanoki.data.Library
import app.komanoki.data.Mover
import app.komanoki.data.News
import app.komanoki.data.Settings
import app.komanoki.data.Sync
import app.komanoki.extension.Extensions
import app.komanoki.extension.Plugins
import app.komanoki.extension.Stores
import app.komanoki.extension.Updater
import app.komanoki.image.ImageStore
import app.komanoki.image.buildDiskCache
import app.komanoki.image.buildImageLoader
import app.komanoki.net.Net
import app.komanoki.net.PageFiles
import app.komanoki.net.Transport
import app.komanoki.novel.Narrator
import app.komanoki.novel.Translation
import app.komanoki.source.GenreIndex
import app.komanoki.source.Catalogs
import app.komanoki.source.LocalCatalog
import app.komanoki.source.ParserContext
import app.komanoki.source.Query
import app.komanoki.source.live.ParserUpdates
import app.komanoki.track.Trackers
import app.komanoki.work.Downloads
import app.komanoki.work.Reports
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.NetworkPreferences
import eu.kanade.tachiyomi.network.interceptor.RateLimitSpec
import eu.kanade.tachiyomi.network.interceptor.RequestRateLimitPolicy
import eu.kanade.tachiyomi.source.builtin.BuiltinSourceManager
import eu.kanade.tachiyomi.util.system.DeviceUtil
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.add
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.addSingletonFactory
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy

/** Hand-wired dependencies. Everything heavy is lazy so the first frame does not wait for it. */
class Container(val app: Application) {
    /** Outlives screens: used for writes that must finish after the user leaves. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val lowRam = DeviceUtil.isLowRamDevice(app)
    val settings = Settings(app.getSharedPreferences("settings", Context.MODE_PRIVATE))
    val net by lazy { Net(app) { settings.state.value.ignoreOffline } }
    val db by lazy { Room.databaseBuilder(app, Db::class.java, "komanoki.db").build() }
    val stores by lazy { Stores(prefs("extensions")) { network } }
    val extensions by lazy { Extensions(app, scope, prefs("extensions"), stores) { network } }
    val plugins by lazy { Plugins(app, scope, prefs("plugins")) { network } }
    /** A store address from a link, waiting for the user to confirm it. */
    val pendingStore = MutableStateFlow<String?>(null)
    val updater by lazy { Updater(app, settings) { network } }
    val catalogs by lazy {
        Catalogs(prefs("sources"), BuiltinSourceManager(app), ParserContext(app, network, prefs("source_config"), parserUpdates), extensions, plugins, listOf(LocalCatalog(app, false), LocalCatalog(app, true)), scope)
    }
    val parserUpdates by lazy { ParserUpdates(prefs("parser_updates"), app.noBackupFilesDir.resolve("parsers"), scope, settings, { net }, { network.client }) }
    val files by lazy { PageFiles(app) }
    val library by lazy { Library(db, catalogs, files) { kotatsu.arrived(it) } }
    val diskCache by lazy { buildDiskCache(app) }
    private val transport by lazy { Transport(net, settings, network.client) }
    val images by lazy { ImageStore(library, diskCache, files, transport, network.client) }
    val imageLoader by lazy { buildImageLoader(app, diskCache, images, lowRam) { settings.state.value.lowMemory } }
    val insights by lazy { Insights(db, settings, network.client) }
    val downloads by lazy { Downloads(db, library, files, transport, settings, folders) { WorkManager.getInstance(app) } }
    val backup by lazy { Backup(db, catalogs, settings, stores, plugins) { kotatsu } }
    val network: NetworkHelper by injectLazy()

    val trackers by lazy { Trackers(db, settings, prefs("trackers"), scope) { network.client } }
    val exchange by lazy { Exchange(this) }
    val discord by lazy { Discord(app, settings, scope) }
    val sync by lazy { Sync(app, settings, backup) }
    val translation by lazy { Translation(settings, prefs("translators"), app.cacheDir.resolve("translations")) { network.client } }
    val narrator by lazy { Narrator(app, settings, scope) }
    /** Passwords and keys. Never part of a backup. */
    val secrets by lazy { prefs("secrets") }
    val folders by lazy { Folders(app) }
    val kotatsu by lazy { Kotatsu(db, catalogs, settings, prefs("kotatsu"), secrets) { network.client } }
    val autoBackup by lazy { AutoBackup(app, settings, backup, secrets) { network.client } }
    val proxies by lazy { Proxies(settings) { secrets.getString("proxy_password", "").orEmpty() } }
    val opds by lazy { Opds(app, secrets) { network.client } }
    val news by lazy { News(app) { network.client } }

    /** Copies the user's own books in and saves them to the library. */
    suspend fun addBooks(files: List<Uri>): String {
        val (books, comics) = LocalCatalog.import(app, files)
        listOf(LocalCatalog.NOVELS to books, LocalCatalog.COMICS to comics).filter { it.second > 0 }.forEach { (source, count) ->
            library.list(source, Query(), 1, 0).items.take(count).forEach { library.refresh(it.id); db.manga().setInLibrary(it.id, true, System.currentTimeMillis()) }
        }
        return "Added to your library"
    }

    /** Everything that follows from finishing a chapter: trackers, saving ahead, cleaning up. */
    suspend fun finished(chapter: Chapter) {
        trackers.finished(chapter.mangaId, chapter.number)
        val s = settings.state.value
        if (s.downloadAhead > 0 && db.manga().get(chapter.mangaId)?.inLibrary == true) {
            val ahead = ArrayList<Chapter>()
            var next = library.next(chapter)
            while (next != null && ahead.size < s.downloadAhead) { ahead += next; next = library.next(next) }
            ahead.filterNot { it.downloaded }.takeIf { it.isNotEmpty() }?.let { downloads.add(it) }
        }
        if (s.deleteAfterRead) db.chapters().get(chapter.id)?.takeIf { it.downloaded && !it.bookmarked }?.let { downloads.delete(listOf(it)) }
    }

    val mover by lazy { Mover(this) }
    val genres by lazy { GenreIndex(searches, catalogs) }
    val searches by lazy { prefs("searches") }

    private fun prefs(name: String) = app.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
}

val LocalContainer = staticCompositionLocalOf<Container> { error("No container") }

class App : Application(), SingletonImageLoader.Factory {
    lateinit var container: Container
        private set

    override fun onCreate() {
        super.onCreate()
        Reports.install(this)
        container = Container(this)
        container.parserUpdates.start(this)
        // The extractors look these up through Injekt.
        Injekt.addSingleton<Application>(this)
        Injekt.addSingleton<Context>(this)
        Injekt.addSingletonFactory { Json { ignoreUnknownKeys = true; explicitNulls = false } }
        Injekt.addSingletonFactory<ProtoBuf> { ProtoBuf }
        Injekt.addSingletonFactory { JavaScriptEngine(this) }
        Injekt.addSingleton<RequestRateLimitPolicy>(
            RequestRateLimitPolicy { host ->
                // MangaDex publishes a limit of about 5 requests per second; stay under it.
                if (host == "api.mangadex.org") RateLimitSpec(delayMillis = 1_000, permits = 4) else RateLimitSpec.NONE
            },
        )
        Injekt.addSingletonFactory {
            NetworkHelper(this, NetworkPreferences(getSharedPreferences("network", Context.MODE_PRIVATE))) {
                container.proxies.install()
                proxySelector(container.proxies).proxyAuthenticator(container.proxies.http)
            }
        }
        container.scope.launch {
            delay(5_000)
            container.db.manga().prune(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7))
            container.files.partial.listFiles().orEmpty()
                .filter { it.lastModified() < System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1) }.forEach { it.delete() }
            // What could not be sent to a tracker last time.
            if (container.trackers.accounts.value.isNotEmpty()) container.trackers.retry()
            if (container.settings.state.value.sweepRead) container.downloads.deleteFinished()
            if (container.settings.state.value.watched.isNotEmpty()) container.folders.scan(container)
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = container.imageLoader
}
