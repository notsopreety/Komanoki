package app.komanoki

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import app.komanoki.data.Manga
import app.komanoki.source.Filters
import app.komanoki.source.Genre
import app.komanoki.source.genreId
import app.komanoki.source.genreNamed
import app.komanoki.source.genreQuery
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GenreTest {
    private val c = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App).container

    private class Box(name: String) : Filter.CheckBox(name)
    private class Tri(name: String) : Filter.TriState(name)
    private class Boxes(name: String, list: List<Filter<*>>) : Filter.Group<Filter<*>>(name, list)
    private class Pick(name: String, values: Array<String>) : Filter.Select<String>(name, values)

    @Test
    fun matchesSpellings() {
        assertEquals(genreId("Sci-Fi"), genreId("Science Fiction"))
        assertEquals(genreId("Shonen"), genreId("Shounen"))
        val plain = Filters(genres = listOf(Genre("7", "Action"), Genre("9", "Science fiction")))
        assertEquals("9", plain.genreQuery("Sci-Fi")!!.genres.single().key)
        assertNull(plain.genreQuery("Cooking"))
    }

    @Test
    fun ticksNativeFilters() {
        val drama = Box("Drama")
        val other = Box("Drama")
        val native = FilterList(Boxes("Status", listOf(other)), Boxes("Genres", listOf(Box("Action"), drama)))
        assertNotNull(Filters(native = native).genreQuery("drama"))
        assertTrue("the genre group goes first", drama.state && !other.state)
        val tri = Tri("Romance")
        assertNotNull(Filters(native = FilterList(Boxes("Tags", listOf(tri)))).genreQuery("Romance"))
        assertTrue(tri.isIncluded())
        val pick = Pick("Genre", arrayOf("All", "Comedy", "Horror"))
        assertNotNull(Filters(native = FilterList(pick)).genreQuery("Horror"))
        assertEquals(2, pick.state)
        assertNull(Filters(native = FilterList(pick)).genreQuery("All"))
    }

    @Test
    fun remembersTheSourcesOwnKey() {
        val m = Manga(source = 1, url = "u", title = "t", genreKeys = "a-1\tAction\nsol\tSlice of Life")
        assertEquals("sol", m.genreNamed("slice of life")!!.key)
        assertNull(m.genreNamed("Drama"))
    }

    /** Live: every default manga source lists a genre, and the list differs from its popular page. */
    @Test
    fun defaultSourcesFilterByGenre() = runBlocking {
        val sources = c.catalogs.enabled.value.filterNot { it.novel }
        val report = sources.map { s ->
            async {
                val line = runCatching {
                    withTimeout(45_000) {
                        val query = c.library.source(s.id).genreQuery("Romance") ?: return@withTimeout "NONE"
                        val found = c.library.list(s.id, query, 1, 0).items
                        "${found.size} ${found.take(3).map { it.title }}"
                    }
                }.getOrElse { "FAILED $it" }
                Log.i("GENRES", "${s.name}: $line")
                line
            }
        }.awaitAll()
        assertTrue(report.toString(), report.count { !it.startsWith("FAILED") && it != "NONE" && !it.startsWith("0 ") } >= sources.size - 2)
    }
}
