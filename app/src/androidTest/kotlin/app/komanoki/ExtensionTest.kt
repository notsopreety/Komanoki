package app.komanoki

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import app.komanoki.source.Query
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test

/** Adds a real store and plugin list, installs from both, and reads with what was installed. Log tag "Extension". */
class ExtensionTest {
    private val c = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App).container
    private val args = InstrumentationRegistry.getArguments()

    @Test
    fun extension() = runBlocking {
        val store = c.stores.add(args.getString("store")!!)
        val failed = c.extensions.refreshOffers()
        val offers = c.extensions.offers.value.orEmpty()
        Log.i("Extension", "store ${store.name}: ${offers.size} offers, ${offers.count { c.extensions.supported(it) }} supported, failed $failed")
        for (name in args.getString("names", "MangaDex").split(';')) {
            val offer = offers.firstOrNull { it.name == name } ?: run { Log.i("Extension", "$name is not offered"); null } ?: continue
            try {
                c.extensions.install(offer, false)
                val app = c.extensions.state.value.installed.firstOrNull { it.pkg == offer.pkg }
                if (app == null) { Log.i("Extension", "$name FAIL: ${c.extensions.state.value.run { untrusted + unusable }}"); continue }
                val source = app.sources.firstOrNull { it.lang == "en" } ?: app.sources.first()
                read(name, source.id)
            } catch (e: Throwable) {
                Log.i("Extension", "$name FAIL: $e")
            }
        }
    }

    @Test
    fun plugin() = runBlocking {
        c.plugins.addList(args.getString("list")!!)
        val offers = c.plugins.offers.value.orEmpty()
        Log.i("Extension", "plugins: ${offers.size} offers")
        assertTrue(offers.isNotEmpty())
        for (name in args.getString("plugins", "Royal Road").split(';')) {
            val offer = offers.firstOrNull { it.name == name } ?: run { Log.i("Extension", "$name is not offered"); null } ?: continue
            try {
                c.plugins.install(offer)
                read(name, offer.sourceId())
            } catch (e: Throwable) {
                Log.i("Extension", "$name FAIL: $e")
            }
        }
    }

    private suspend fun read(name: String, id: Long) = withTimeout(90_000) {
        val catalog = c.library.source(id)
        val filters = catalog.filters().native?.size ?: 0
        val list = c.library.list(id, Query(), 1, 0).items
        val row = list.first()
        c.library.refresh(row.id)
        val chapters = c.db.chapters().list(row.id)
        val end = if (catalog.info.novel) "${catalog.text(row, chapters.last()).length} letters" else {
            val pages = c.library.pages(row, chapters.last())
            val bytes = catalog.open(pages.first(), catalog.resolve(pages.first()), 0).use { it.body.bytes().size }
            "${pages.size} pages, first $bytes bytes"
        }
        Log.i("Extension", "$name OK: ${list.size} titles, $filters filters, ${chapters.size} chapters of ${row.title}, $end")
    }
}
