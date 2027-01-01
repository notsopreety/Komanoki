package app.komanoki

import android.database.sqlite.SQLiteDatabase
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import app.komanoki.data.Chapter
import app.komanoki.data.Db
import app.komanoki.data.Dismissed
import app.komanoki.data.KotatsuFormat
import app.komanoki.data.Manga
import app.komanoki.data.PageMark
import app.komanoki.data.Quote
import app.komanoki.data.SaveAs
import app.komanoki.data.Session
import app.komanoki.data.TapAction
import app.komanoki.novel.Convert
import app.komanoki.opds.BookServer
import app.komanoki.opds.FeedReader
import app.komanoki.source.Catalogs
import app.komanoki.source.LocalCatalog
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Books, catalogues, backups and the way the database grows. Needs no network. */
class DataTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as App
    private val c = app.container

    @Test
    fun textBecomesChapters() {
        val text = "\uFEFFA Title\r\n\r\nChapter 1: The Gate\r\n\r\nFirst line\r\nwrapped here.\r\n\r\nSecond paragraph.\r\n\r\nChapter 2\r\n\r\nThe end.\r\n"
        val list = Convert.chapters(text)
        assertEquals(listOf("Start", "Chapter 1: The Gate", "Chapter 2"), list.map { it.first })
        assertEquals(listOf("First line wrapped here.", "Second paragraph."), list[1].second)
        // Without headings and blank lines every line stands alone, and a long text is cut.
        val long = Convert.chapters((1..3000).joinToString("\n") { "Line number $it with a few more words to it." })
        assertTrue(long.size > 3)
        assertEquals(3000, long.sumOf { it.second.size })
        assertEquals("Café", Convert.decode("Café".toByteArray(Charsets.ISO_8859_1)))
        assertEquals("第一章 开始", Convert.decode("第一章 开始".toByteArray(charset("GB18030"))))
    }

    @Test
    fun importsTextAndPdf() = runBlocking {
        val txt = File(app.cacheDir, "Zz Test Story.txt").apply { writeText("Chapter 1\n\nHello <there> & you.\n\nChapter 2\n\nBye.") }
        val pdf = File(app.cacheDir, "Zz Test Pages.pdf")
        PdfDocument().apply {
            repeat(3) { i -> startPage(PdfDocument.PageInfo.Builder(300, 420, i + 1).create()).also { it.canvas.drawText("Page $i", 40f, 80f, Paint()); finishPage(it) } }
            pdf.outputStream().use { writeTo(it) }
            close()
        }
        c.addBooks(listOf(Uri.fromFile(txt), Uri.fromFile(pdf)))
        txt.delete(); pdf.delete()
        val saved = c.db.manga().libraryOnce()
        val story = saved.first { it.source == LocalCatalog.NOVELS && it.title == "Zz Test Story" }
        val chapters = c.db.chapters().list(story.id)
        assertEquals(2, chapters.size)
        assertTrue("Hello &lt;there&gt; &amp; you." in c.library.text(story, chapters.last()))
        val comic = saved.first { it.source == LocalCatalog.COMICS && it.title.startsWith("Zz Test Pages") }
        assertEquals(3, c.library.pages(comic, c.db.chapters().list(comic.id).single()).size)
        listOf(story, comic).forEach { c.db.manga().setInLibrary(it.id, false, 0) }
    }

    @Test
    fun readsBookFeeds() {
        val feed = FeedReader.parse(
            """<?xml version="1.0"?><feed xmlns="http://www.w3.org/2005/Atom" xmlns:dc="http://purl.org/dc/terms/"><title>Shelf</title>
            <link rel="next" href="?page=2" type="application/atom+xml"/><link rel="search" href="/find?q={searchTerms}&amp;n={count?}" type="application/atom+xml"/>
            <entry><id>1</id><title>Folder</title><link rel="subsection" href="sub/" type="application/atom+xml;profile=opds-catalog"/></entry>
            <entry><id>2</id><title>A Book</title><author><name>Ann</name></author><summary>Nice &lt;b&gt;one&lt;/b&gt;</summary>
            <link rel="http://opds-spec.org/image/thumbnail" href="/c.jpg" type="image/jpeg"/><link rel="http://opds-spec.org/acquisition/buy" href="/buy" type="application/epub+zip"/>
            <link rel="http://opds-spec.org/acquisition" href="/a.pdf" type="application/pdf"/><link rel="http://opds-spec.org/acquisition/open-access" href="/a.epub" type="application/epub+zip"/></entry>
            <entry><id>3</id><title>Only for sale</title><link rel="http://opds-spec.org/acquisition/buy" href="/x" type="application/epub+zip"/></entry></feed>""",
            "https://books.example.org/opds/",
        )
        assertEquals(listOf("Folder", "A Book"), feed.entries.map { it.title })
        assertEquals("https://books.example.org/opds/sub/", feed.entries[0].folder)
        assertEquals("https://books.example.org/opds/?page=2", feed.next)
        assertEquals("https://books.example.org/find?q=a%20b&n=", FeedReader.fill(feed.search!!, "a b"))
        val book = feed.entries[1]
        assertEquals(listOf("epub", "pdf"), book.files.map { it.kind })
        assertEquals("Ann", book.authors)
        assertEquals("Nice one", book.about)
        val server = BookServer("1", "x", "https://books.example.org/opds/", "me", "secret")
        assertNotNull(server.auth("https://books.example.org/a.epub"))
        assertNull(server.auth("http://books.example.org/a.epub"))
        assertNull(server.auth("https://elsewhere.org/a.epub"))
        assertTrue(runCatching { FeedReader.parse("<html><body>hi</body></html>", "https://a.b/") }.isFailure)
    }

    @Test
    fun takesOverFromKotatsu() = runBlocking {
        val source = Catalogs.idOf("MANGADEX")
        val url = "zz-test-title"
        val chapters = (1..10).map { n -> Chapter(mangaId = 0, url = "zz-ch$n", name = "Chapter $n", position = 10 - n, number = n.toFloat()) }
        val id = KotatsuFormat.uid("MANGADEX", url)
        val at = 1_700_000_000_000
        fun zip(percent: Float, chapter: Long, when_: Long) = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { z ->
                fun put(name: String, text: String) { z.putNextEntry(ZipEntry(name)); z.write(text.toByteArray()); z.closeEntry() }
                val title = """{"id":$id,"title":"Zz Kotatsu title","alt_title":null,"url":"$url","public_url":"https://example.org/t","rating":0.8,"nsfw":false,"cover_url":"","state":"ONGOING","author":null,"source":"MANGADEX","tags":[{"id":1,"title":"Drama","key":"d","source":"MANGADEX"}]}"""
                put("index", """[{"app_id":"x"}]""")
                put("categories", """[{"category_id":7,"created_at":1,"sort_key":0,"title":"Zz Shelf","order":"NEWEST"}]""")
                put("favourites", """[{"manga_id":$id,"category_id":7,"sort_key":0,"created_at":$at,"manga":$title}]""")
                put("history", """[{"manga_id":$id,"created_at":1,"updated_at":$when_,"chapter_id":$chapter,"page":4,"scroll":0,"percent":$percent,"manga":$title}]""")
            }
        }.toByteArray()
        c.db.manga().upsertListing(source, listOf(Manga(source = source, url = url, title = "Zz Kotatsu title"))).first().let { old -> c.db.manga().update(old.copy(lastReadAt = 0)); c.db.chapters().sync(old.id, emptyList()) }
        // The chapters are not known yet, so the place has to wait for them.
        assertEquals(1, c.backup.read(zip(0.55f, KotatsuFormat.uid("MANGADEX", "zz-ch6"), at).inputStream()))
        val m = c.db.manga().libraryOnce().first { it.source == source && it.url == url }
        assertEquals("Zz Shelf", c.db.categories().all().first { it.id in c.db.categories().of(m.id) }.name)
        c.db.chapters().sync(m.id, chapters.map { it.copy(mangaId = m.id) })
        c.kotatsu.arrived(m.id)
        var list = c.db.chapters().list(m.id)
        assertEquals(setOf("zz-ch1", "zz-ch2", "zz-ch3", "zz-ch4", "zz-ch5"), list.filter { it.read }.map { it.url }.toSet())
        assertEquals(4, list.first { it.url == "zz-ch6" }.lastPage)
        // A chapter numbered some other way: the share read decides.
        c.backup.read(zip(0.85f, 42, at + 1000).inputStream())
        list = c.db.chapters().list(m.id)
        assertEquals("zz-ch9", list.maxBy { it.lastReadAt }.url)
        assertEquals(8, list.count { it.read })
        assertNull(KotatsuFormat.read(ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { it.putNextEntry(ZipEntry("x.txt")); it.closeEntry() } }.toByteArray()))
        c.db.manga().setInLibrary(m.id, false, 0)
        c.db.categories().all().filter { it.name == "Zz Shelf" }.forEach { c.db.categories().delete(it.id) }
    }

    @Test
    fun backupKeepsEverything() = runBlocking {
        val m = c.db.manga().upsertListing(1, listOf(Manga(source = 1, url = "dt:full", title = "Zz Full backup"))).first()
        c.db.manga().setInLibrary(m.id, true, 5)
        c.db.chapters().sync(m.id, listOf(Chapter(mangaId = m.id, url = "dt:c", name = "One", position = 0, number = 1f)))
        val ch = c.db.chapters().list(m.id).single()
        c.db.taste().score(m.id, 9)
        c.db.marks().add(PageMark(mangaId = m.id, chapterId = ch.id, page = 3, at = 11))
        if (c.db.quotes().list(m.id).isEmpty()) c.db.quotes().add(Quote(mangaId = m.id, chapterId = ch.id, chapterName = "One", text = "Zz words", at = 12))
        if (c.db.taste().of(m.id).isEmpty()) c.db.taste().add(Session(mangaId = m.id, startedAt = 13, seconds = 60, pages = 4, strip = true))
        c.db.taste().dismiss(Dismissed("zzgone", "Zz gone", "", 1))
        val out = ByteArrayOutputStream()
        c.backup.write(out)
        c.db.openHelper.writableDatabase.execSQL("DELETE FROM manga WHERE id = ${m.id}")
        c.db.taste().forgive("zzgone")
        c.backup.read(out.toByteArray().inputStream())
        val back = c.db.manga().libraryOnce().first { it.url == "dt:full" }
        assertEquals(9, back.myScore)
        assertEquals(3, c.db.marks().list(back.id).single().page)
        assertEquals("Zz words", c.db.quotes().list(back.id).single().text)
        assertEquals(60, c.db.taste().of(back.id).single().seconds)
        assertTrue(c.db.taste().dismissed().first().any { it.name == "zzgone" })
        // Nothing secret may be in there.
        assertTrue("proxy_password" !in out.toString() && "telegram_bot" !in out.toString())
        // A second time changes nothing.
        c.backup.read(out.toByteArray().inputStream())
        assertEquals(1, c.db.taste().of(back.id).size)
        assertEquals(1, c.db.quotes().list(back.id).size)
        c.db.openHelper.writableDatabase.execSQL("DELETE FROM manga WHERE id = ${back.id}")
        c.db.taste().forgive("zzgone")
    }

    @Test
    fun databaseGrowsFromThree() = runBlocking {
        val name = "grow-test.db"
        app.deleteDatabase(name)
        val schema = JSONObject(inst.context.assets.open("app.komanoki.data.Db/3.json").bufferedReader().use { it.readText() }).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(app.getDatabasePath(name).apply { parentFile?.mkdirs() }, null).use { db ->
            val tables = schema.getJSONArray("entities")
            for (i in 0 until tables.length()) tables.getJSONObject(i).let { t ->
                fun make(sql: String) = db.execSQL(sql.replace("\${TABLE_NAME}", t.getString("tableName")))
                make(t.getString("createSql"))
                t.optJSONArray("indices")?.let { all -> for (k in 0 until all.length()) make(all.getJSONObject(k).getString("createSql")) }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.version = 3
            // Every column without a default gets a plain value.
            val manga = (0 until tables.length()).map { tables.getJSONObject(it) }.first { it.getString("tableName") == "manga" }.getJSONArray("fields")
            val needed = (0 until manga.length()).map { manga.getJSONObject(it) }.filter { it.optBoolean("notNull") && it.getString("columnName") !in setOf("id", "url", "title", "inLibrary") }
            db.execSQL("INSERT INTO manga (id, url, title, inLibrary, ${needed.joinToString { it.getString("columnName") }}) VALUES (5, 'u', 'Old title', 1, ${needed.joinToString { if (it.getString("affinity") == "TEXT") "''" else "0" }})")
        }
        val db = Room.databaseBuilder(app, Db::class.java, name).build()
        try {
            assertEquals("Old title", db.manga().libraryOnce().single().title)
            db.taste().score(5, 7)
            assertEquals(7, db.manga().get(5)?.myScore)
            assertTrue(db.marks().all().first().isEmpty())
        } finally { db.close(); app.deleteDatabase(name) }
    }

    @Test
    fun settingsKeepWhatBelongsToTheDevice() {
        val before = c.settings.state.value
        try {
            c.settings.update { copy(copyFolder = "content://mine", copyAs = SaveAs.Folder, grid = List(9) { TapAction.Next }) }
            val text = c.settings.export()
            c.settings.update { copy(copyFolder = "content://other", copyAs = SaveAs.Cbz, grid = List(9) { TapAction.Back }) }
            c.settings.import(text)
            assertEquals("content://other", c.settings.state.value.copyFolder)
            assertEquals(SaveAs.Folder, c.settings.state.value.copyAs)
            assertEquals(List(9) { TapAction.Next }, c.settings.state.value.grid)
        } finally { c.settings.update { before } }
    }
}
