package app.komanoki

import android.app.Application
import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.room.Room
import androidx.work.WorkManager
import app.komanoki.data.Backup
import app.komanoki.data.Db
import app.komanoki.data.Insights
import app.komanoki.data.Library
import app.komanoki.data.Settings
import app.komanoki.image.ImageStore
import app.komanoki.image.buildDiskCache
import app.komanoki.image.buildImageLoader
import app.komanoki.net.Net
import app.komanoki.net.PageFiles
import app.komanoki.net.Transport
import app.komanoki.source.Catalogs
import app.komanoki.source.ParserContext
import app.komanoki.work.Downloads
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
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.addSingletonFactory
import uy.kohesive.injekt.injectLazy

/** Hand-wired dependencies. Everything heavy is lazy so the first frame does not wait for it. */
class Container(app: Application) {
    /** Outlives screens: used for writes that must finish after the user leaves. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val lowRam = DeviceUtil.isLowRamDevice(app)
    val settings = Settings(app.getSharedPreferences("settings", Context.MODE_PRIVATE))
    val net by lazy { Net(app) }
    val db by lazy { Room.databaseBuilder(app, Db::class.java, "komanoki.db").build() }
    val catalogs by lazy {
        Catalogs(app.getSharedPreferences("sources", Context.MODE_PRIVATE), BuiltinSourceManager(app), ParserContext(app, network))
    }
    val files by lazy { PageFiles(app) }
    val library by lazy { Library(db, catalogs, files) }
    val diskCache by lazy { buildDiskCache(app) }
    private val transport by lazy { Transport(net, settings, network.client) }
    val images by lazy { ImageStore(library, diskCache, files, transport, network.client) }
    val imageLoader by lazy { buildImageLoader(app, diskCache, images, lowRam) }
    val insights by lazy { Insights(db, network.client) }
    val downloads by lazy { Downloads(db, library, files, transport, settings) { WorkManager.getInstance(app) } }
    val backup by lazy { Backup(db, catalogs) }
    private val network: NetworkHelper by injectLazy()
}

val LocalContainer = staticCompositionLocalOf<Container> { error("No container") }

class App : Application(), SingletonImageLoader.Factory {
    lateinit var container: Container
        private set

    override fun onCreate() {
        super.onCreate()
        container = Container(this)
        // The extractors look these up through Injekt.
        Injekt.addSingleton<Application>(this)
        Injekt.addSingleton<RequestRateLimitPolicy>(
            RequestRateLimitPolicy { host ->
                // MangaDex publishes a limit of about 5 requests per second; stay under it.
                if (host == "api.mangadex.org") RateLimitSpec(delayMillis = 1_000, permits = 4) else RateLimitSpec.NONE
            },
        )
        Injekt.addSingletonFactory {
            NetworkHelper(this, NetworkPreferences(getSharedPreferences("network", Context.MODE_PRIVATE)))
        }
        container.scope.launch {
            delay(5_000)
            container.db.manga().prune(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7))
            container.files.partial.listFiles().orEmpty()
                .filter { it.lastModified() < System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1) }.forEach { it.delete() }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = container.imageLoader
}
