package app.komanoki

import android.app.Application
import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.room.Room
import app.komanoki.data.Db
import app.komanoki.data.Library
import app.komanoki.data.Settings
import app.komanoki.image.ImageStore
import app.komanoki.image.buildDiskCache
import app.komanoki.image.buildImageLoader
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.NetworkPreferences
import eu.kanade.tachiyomi.network.interceptor.RateLimitSpec
import eu.kanade.tachiyomi.network.interceptor.RequestRateLimitPolicy
import eu.kanade.tachiyomi.source.builtin.BuiltinSourceManager
import eu.kanade.tachiyomi.util.system.DeviceUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.addSingletonFactory
import java.util.concurrent.TimeUnit

/** Hand-wired dependencies. Everything heavy is lazy so the first frame does not wait for it. */
class Container(app: Application) {
    /** Outlives screens: used for writes that must finish after the user leaves. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val lowRam = DeviceUtil.isLowRamDevice(app)
    val settings = Settings(app.getSharedPreferences("settings", Context.MODE_PRIVATE))
    val db by lazy { Room.databaseBuilder(app, Db::class.java, "komanoki.db").build() }
    val sources by lazy { BuiltinSourceManager(app) }
    val library by lazy { Library(db, sources) }
    val diskCache by lazy { buildDiskCache(app) }
    val images by lazy { ImageStore(library, diskCache) }
    val imageLoader by lazy { buildImageLoader(app, diskCache, images, lowRam) }
}

val LocalContainer = staticCompositionLocalOf<Container> { error("No container") }

class App : Application(), SingletonImageLoader.Factory {
    lateinit var container: Container
        private set

    override fun onCreate() {
        super.onCreate()
        container = Container(this)
        // The extractors look these up through Injekt, as they did in Wammy.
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
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = container.imageLoader
}
