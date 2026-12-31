package eu.kanade.tachiyomi.source

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.NetworkPreferences
import eu.kanade.tachiyomi.network.interceptor.RateLimitSpec
import eu.kanade.tachiyomi.network.interceptor.RequestRateLimitPolicy
import eu.kanade.tachiyomi.source.builtin.BuiltinSourceManager
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.addSingletonFactory

/**
 * Walks popular -> search -> details -> chapters -> pages -> first image on every built-in source,
 * against the real sites. Sites break independently of our code, so this reports each one (logcat
 * tag SOURCES) and only fails if most are down.
 */
@RunWith(AndroidJUnit4::class)
class LiveSourcesTest {
    @Test
    fun walkEverySource() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        Injekt.addSingleton(app)
        Injekt.addSingleton<RequestRateLimitPolicy>(RequestRateLimitPolicy { RateLimitSpec.NONE })
        Injekt.addSingletonFactory {
            NetworkHelper(app, NetworkPreferences(app.getSharedPreferences("net", Context.MODE_PRIVATE)))
        }
        val sources = BuiltinSourceManager(app).builtinSources.first { it.isNotEmpty() }
        val ok = sources.map { source ->
            async(Dispatchers.IO) {
                var step = "popular"
                runCatching {
                    withTimeout(50_000) {
                        source as HttpSource
                        val popular = source.getPopularManga(1).mangas
                        check(popular.isNotEmpty()) { "empty" }
                        step = "search"
                        val hits = runCatching {
                            source.getSearchManga(1, popular[0].title.take(20), FilterList()).mangas.size
                        }.getOrElse { -1 }
                        step = "details"
                        var pages = 0
                        var chapters = 0
                        var bytes = 0L
                        for (manga in popular.take(3)) {
                            val update = source.getMangaUpdate(manga, emptyList(), true, true)
                            chapters = update.chapters.size
                            step = "chapters"
                            if (chapters == 0) continue
                            step = "pages"
                            val list = source.getPageList(update.chapters.last())
                            pages = list.size
                            if (pages == 0) continue
                            step = "image"
                            val page = list[0]
                            if (page.imageUrl.isNullOrEmpty()) page.imageUrl = source.getImageUrl(page)
                            bytes = source.getImage(page).use { it.body.bytes().size.toLong() }
                            break
                        }
                        check(bytes > 1000) { "no image" }
                        Log.i("SOURCES", "OK   ${source.name}: popular=${popular.size} search=$hits chapters=$chapters pages=$pages image=${bytes}b")
                    }
                    true
                }.getOrElse {
                    Log.i("SOURCES", "FAIL ${source.name} at $step: ${it.javaClass.simpleName} ${it.message?.take(120)}")
                    false
                }
            }
        }.awaitAll()
        assertTrue("${ok.count { it }}/${ok.size} sources work", ok.count { it } >= ok.size / 2)
    }
}
