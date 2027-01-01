package app.komanoki

import androidx.test.platform.app.InstrumentationRegistry
import app.komanoki.ui.home.turning
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The endless row of titles on Home, and pictures found for news. */
class HomeTest {
    private val c = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App).container

    @Test
    fun rowNeverEnds() {
        val list = listOf("a", "b", "c")
        val middle = Int.MAX_VALUE / 2
        val pages = (middle - 4..middle + 4).map { list.turning(it) }
        // Each step goes to the neighbour, across the seam in both directions.
        pages.zipWithNext { x, y -> assertEquals(list[(list.indexOf(x) + 1) % 3], y) }
        assertEquals("c", list.turning(-1))
        assertEquals("a", listOf("a").turning(middle))
        assertNull(emptyList<String>().turning(5))
    }

    @Test
    fun picturesOfArticles() {
        fun of(head: String) = c.news.preview(Jsoup.parse("<html><head>$head</head><body></body></html>", "https://site.example/a/b"))
        assertEquals("https://cdn.example/p.jpg", of("""<meta property="og:image" content="https://cdn.example/p.jpg">"""))
        assertEquals("https://site.example/p.jpg", of("""<meta property="og:image" content="/p.jpg">"""))
        assertEquals("https://cdn.example/t.jpg", of("""<meta name="twitter:image" content="https://cdn.example/t.jpg">"""))
        assertNull(of("""<meta property="og:image" content="">"""))
        assertNull(of("<title>None</title>"))
    }
}
