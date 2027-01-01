package app.komanoki

import androidx.test.platform.app.InstrumentationRegistry
import app.komanoki.data.Health
import app.komanoki.data.SourceSort
import app.komanoki.source.SourceInfo
import app.komanoki.ui.browse.ordered
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Website addresses that lead to titles (needs the network), and the order of sources. */
class LinkTest {
    private val c = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App).container

    @Test
    fun addressesOpenTitles() = runBlocking {
        // One title each from sources tested as working.
        val live = c.catalogs.enabled.value.filter { it.name in setOf("MangaDex", "WeebCentral", "Atsumaru", "Comic Asura", "Royal Road") }.map { s ->
            async {
                runCatching {
                    val first = c.library.list(s.id, app.komanoki.source.Query(), 1, 0).items.first()
                    val url = c.library.source(s.id).webUrl(first)!!
                    c.db.openHelper.writableDatabase.execSQL("UPDATE manga SET publicUrl = NULL WHERE id = ${first.id}")
                    "${s.name}: $url -> ${c.library.fromLink(url)?.let { "${it.title} (${it.source == s.id})" }} expected ${first.title}"
                }.getOrElse { "${s.name}: $it" }
            }
        }.awaitAll()
        live.forEach { println(it); android.util.Log.i("LinkTest", it) }
        assertTrue(live.joinToString("\n"), live.count { "-> null" !in it && "->" in it } >= 2)
    }

    @Test
    fun ordersSources() {
        fun s(id: Long, name: String, lang: String) = SourceInfo(id, name, lang, "Manga")
        val list = listOf(s(1, "Zed", "en"), s(2, "abc", "fr"), s(3, "Mid", "en"))
        val health = listOf(Health(1, 9f, 1f, 900, 0), Health(3, 1f, 9f, 100, 0)).associateBy { it.source }
        fun by(o: SourceSort) = list.ordered(o, 3, health).map { it.id }
        assertEquals(listOf(3L, 1L, 2L), by(SourceSort.Mine))
        assertEquals(listOf(2L, 3L, 1L), by(SourceSort.Name))
        assertEquals(listOf(3L, 1L, 2L), by(SourceSort.Language))
        assertEquals(listOf(1L, 2L, 3L), by(SourceSort.Reliable))
        assertEquals(1L, by(SourceSort.Fast).first())
    }

    @Test
    fun setsOfSources() {
        val before = c.catalogs.enabled.value.map { it.id }
        try {
            c.catalogs.saveSet("Zz all")
            c.catalogs.replaceEnabled(before.take(1))
            c.catalogs.useSet("Zz all")
            assertEquals(before, c.catalogs.sets.value["Zz all"])
        } finally { c.catalogs.deleteSet("Zz all"); c.catalogs.replaceEnabled(before) }
    }
}
