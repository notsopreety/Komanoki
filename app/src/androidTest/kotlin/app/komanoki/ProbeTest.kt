package app.komanoki

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import app.komanoki.source.Query
import app.komanoki.source.SourceInfo
import app.komanoki.source.Sort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import org.junit.Test

/**
 * Walks real sites from listing to first image and logs one line per source (tag "Probe").
 * Arguments: lang (default en), shard and shards (to split a long run), broken (true to include those),
 * lanes (sites at once), limit (seconds per site), only (names separated by ;, to repeat some of them).
 * Many lanes on a slow connection turn healthy sites into timeouts, so repeat those with few.
 */
class ProbeTest {
    @Test
    fun probe() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val lang = args.getString("lang", "en")
        val shard = args.getString("shard", "0").toInt()
        val shards = args.getString("shards", "1").toInt()
        val broken = args.getString("broken", "false").toBoolean()
        val limit = args.getString("limit", "35").toLong() * 1000
        val novel = args.getString("novel", "false").toBoolean()
        val only = args.getString("only")?.split(';')?.toSet()
        val c = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App).container
        val gate = Semaphore(args.getString("lanes", "24").toInt())
        c.catalogs.all.value.filter { it.novel == novel && it.origin != app.komanoki.source.Origin.Local && it.lang == lang && (broken || !it.broken) && !it.adult && (only == null || it.name in only) }
            .filterIndexed { i, _ -> i % shards == shard }
            .forEach { info ->
                launch(Dispatchers.IO) {
                    gate.withPermit {
                        val line = try {
                            withTimeout(limit) { check(c, info) }
                        } catch (e: Throwable) {
                            "FAIL|${e.javaClass.simpleName}: ${e.message?.lineSequence()?.first()?.take(90)}"
                        }
                        Log.i("Probe", "${info.name}|$line")
                    }
                }
            }
    }

    private suspend fun check(c: Container, info: SourceInfo): String {
        val catalog = c.catalogs.get(info.id)
        val sort = catalog.runCatching { filters().sorts }.getOrNull()?.firstOrNull() ?: Sort.Popular
        val listing = c.library.list(info.id, Query(sort), 1, 0)
        if (listing.items.isEmpty()) return "FAIL|empty listing"
        // Some titles have no free chapters, so try a few.
        for (row in listing.items.take(3)) {
            val details = catalog.details(row)
            val chapter = details.chapters.lastOrNull() ?: continue
            if (info.novel) {
                val blocks = app.komanoki.novel.blocksOf(catalog.text(details.manga, chapter))
                val words = blocks.filterIsInstance<app.komanoki.novel.Block.Words>().sumOf { it.text.length }
                return if (words > 500) "OK|${listing.items.size} titles, ${details.chapters.size} chapters, ${blocks.size} paragraphs" else "FAIL|only $words letters of text"
            }
            val page = catalog.pages(details.manga, chapter).firstOrNull() ?: continue
            catalog.open(page, catalog.resolve(page), 0).use { r ->
                val head = r.body.source().apply { request(12) }.buffer.snapshot()
                if (r.isSuccessful && head.size > 0 && head[0] != '<'.code.toByte()) return "OK|${listing.items.size} titles, ${details.chapters.size} chapters"
            }
            return "FAIL|image is not an image"
        }
        return "FAIL|no chapters or pages in three titles"
    }
}
