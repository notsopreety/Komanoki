package app.komanoki

import androidx.test.platform.app.InstrumentationRegistry
import app.komanoki.data.Chapter
import app.komanoki.data.Manga
import app.komanoki.data.Reading
import app.komanoki.data.ReadingDay
import app.komanoki.data.Session
import app.komanoki.data.secret
import app.komanoki.ui.detail.estimate
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Statistics, scores, dismissals and suggestions while typing. Uses a year of its own, 1999. */
class ReadingTest {
    private val c = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App).container

    private suspend fun title(name: String, genres: String? = null, adult: Boolean = false) =
        c.db.manga().upsertListing(1, listOf(Manga(source = 1, url = "rt:$name", title = name, genre = genres, adult = adult))).first()

    @Test
    fun yearAddsUp() = runBlocking {
        val m = title("Zyxwv Stats", "Action, Drama")
        val zone = ZoneId.systemDefault()
        fun at(month: Int, day: Int, hour: Int) = LocalDate.of(1999, month, day).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
        // Sittings of an earlier run belong to a title that may have been tidied away since.
        c.db.openHelper.writableDatabase.execSQL("DELETE FROM session WHERE startedAt BETWEEN ${at(1, 1, 0)} AND ${at(12, 31, 23)}")
        listOf(Session(mangaId = m.id, startedAt = at(3, 1, 23), seconds = 600, pages = 20, strip = true), Session(mangaId = m.id, startedAt = at(3, 2, 23), seconds = 1200, pages = 30, strip = false)).forEach { c.db.taste().add(it) }
        val days = listOf(1, 2, 3, 9).map { ReadingDay(LocalDate.of(1999, 3, it).toEpochDay(), 10, 450) }
        val r = Reading.of(c.db, days + ReadingDay(LocalDate.of(2000, 1, 1).toEpochDay(), 99, 99), LocalDate.of(1999, 1, 1), LocalDate.of(1999, 12, 31))
        assertEquals(40, r.pages)
        assertEquals(1800, r.seconds)
        assertEquals(3, r.streak)
        assertEquals(1800, r.titles.single().second)
        assertEquals(1200, r.longest?.seconds)
        assertEquals("Night owl", r.habit?.first)
        assertEquals(1800, r.hours[23])
    }

    @Test
    fun timeLeft() {
        val list = (1..10).map { Chapter(mangaId = 1, url = "$it", name = "$it", position = it, number = it.toFloat(), read = it <= 4, pageCount = if (it <= 4) 20 else 0) }
        assertEquals("about 20 min", estimate(list, 10f))
        assertNull(estimate(list, null))
        assertNull(estimate(list.map { it.copy(read = true) }, 10f))
    }

    @Test
    fun suggestionsWhileTyping() = runBlocking {
        title("Qwxyz Garden"); title("Qwxyz Secret", adult = true)
        assertEquals(listOf("Qwxyz Garden"), c.db.manga().suggest("wxyz g", false, false))
        assertFalse("Qwxyz Secret" in c.db.manga().suggest("qwxyz", false, false))
        assertTrue("Qwxyz Secret" in c.db.manga().suggest("qwxyz", false, true))
    }

    @Test
    fun scoreAndPrivacy() = runBlocking {
        val m = title("Scored one", adult = true)
        c.db.taste().score(m.id, 8)
        assertEquals(8, c.db.manga().get(m.id)?.myScore)
        // Opening the title again from a listing must not lose the score.
        title("Scored one", adult = true)
        assertEquals(8, c.db.manga().get(m.id)?.myScore)
        val s = c.settings.state.value
        assertFalse(s.copy(incognito = false, adultIncognito = false).secret(m))
        assertTrue(s.copy(incognito = false, adultIncognito = true).secret(m))
        assertFalse(s.copy(incognito = false, adultIncognito = true).secret(m.copy(adult = false)))
    }
}
