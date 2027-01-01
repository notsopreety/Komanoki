package app.komanoki

import app.komanoki.source.Filters
import app.komanoki.novel.swapper
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.Filter
import app.komanoki.source.query
import app.komanoki.source.save
import app.komanoki.data.SavedSearch
import app.komanoki.data.Swap
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import app.komanoki.data.Category
import app.komanoki.data.Chapter
import app.komanoki.data.Manga
import app.komanoki.data.MoveOptions
import app.komanoki.data.Mover
import app.komanoki.data.Track
import app.komanoki.extension.newer
import app.komanoki.novel.Block
import app.komanoki.novel.blocksOf
import app.komanoki.novel.writeEpub
import app.komanoki.source.LocalCatalog
import app.komanoki.source.Query
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Exercises what is hard to judge by looking. Leaves test titles behind, so run it on a test device. */
class FeatureTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App
    private val c = app.container

    private suspend fun title(source: Long, url: String, name: String, count: Int, read: Int = 0, novel: Boolean = false): Manga {
        val row = c.db.manga().upsertListing(source, listOf(Manga(source = source, url = url, title = name, novel = novel))).first()
        c.db.manga().setInLibrary(row.id, true, 5)
        c.db.chapters().sync(row.id, (0 until count).map { Chapter(mangaId = row.id, url = "$url/${count - it}", name = "Chapter ${count - it}", position = it, number = (count - it).toFloat()) })
        c.db.chapters().setReadAll(c.db.chapters().list(row.id).filter { it.number <= read }.map { it.id }, true)
        return c.db.manga().get(row.id)!!
    }

    @Test
    fun backupRoundTrip() = runBlocking {
        val m = title(1, "bk:${System.nanoTime()}", "Backup me", 10, read = 4)
        val shelf = c.db.categories().insert(Category(name = "Shelf ${m.id}", position = 9))
        c.db.categories().set(m.id, listOf(shelf))
        c.db.manga().setNotes(m.id, "remember **this**")
        c.db.tracks().put(Track(mangaId = m.id, service = 1, remoteId = 99, title = "Backup me", url = "u", progress = 4f))
        val out = ByteArrayOutputStream()
        c.backup.write(out)
        c.db.categories().delete(shelf)
        c.db.tracks().delete(m.id, 1)
        c.db.manga().setNotes(m.id, null)
        c.db.chapters().setReadAll(c.db.chapters().list(m.id).map { it.id }, false)
        c.backup.read(out.toByteArray().inputStream())
        val back = c.db.manga().get(m.id)!!
        assertEquals("remember **this**", back.notes)
        assertEquals(4, c.db.chapters().list(m.id).count { it.read })
        assertEquals(99L, c.db.tracks().of(m.id).single().remoteId)
        assertEquals("Shelf ${m.id}", c.db.categories().all().first { it.id == c.db.categories().of(m.id).single() }.name)
    }

    @Test
    fun readsMihonBackup() = runBlocking {
        // Hand-made protobuf: one title with one read chapter, in the shared layout.
        fun varint(v: Long): ByteArray { var x = v; val o = ByteArrayOutputStream(); do { val b = (x and 0x7f).toInt(); x = x ushr 7; o.write(if (x != 0L) b or 0x80 else b) } while (x != 0L); return o.toByteArray() }
        fun num(field: Int, v: Long) = varint((field.toLong() shl 3)) + varint(v)
        fun len(field: Int, b: ByteArray) = varint((field.toLong() shl 3) or 2) + varint(b.size.toLong()) + b
        fun text(field: Int, s: String) = len(field, s.toByteArray())
        val url = "/mihon/${System.nanoTime()}"
        val chapter = text(1, "$url/1") + text(2, "Chapter 1") + num(4, 1) + num(5, 1)
        val history = text(1, "$url/1") + num(2, 1_700_000_000_000)
        val manga = num(1, 4242) + text(2, url) + text(3, "From Mihon") + num(13, 7) + len(16, chapter) + num(17, 0) + num(100, 1) + len(104, history)
        val file = len(1, manga) + len(2, text(1, "Mihon shelf") + num(2, 0) + num(3, 5))
        val zipped = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(file) } }.toByteArray()
        assertEquals(1, c.backup.read(zipped.inputStream()))
        val row = c.db.manga().libraryOnce().first { it.url == url }
        assertEquals(4242L, row.source)
        assertTrue(c.db.chapters().list(row.id).single().run { read && bookmarked })
        assertTrue(c.db.categories().of(row.id).isNotEmpty())
    }

    @Test
    fun epubThereAndBack() = runBlocking {
        val m = title(1, "nv:${System.nanoTime()}", "The <Quiet> Book", 3, novel = true)
        c.db.chapters().list(m.id).forEach { ch ->
            c.files.page(c.files.dir(m.id, ch.id).apply { mkdirs() }, 0).writeText("<p>It rained & <b>rained</b>.</p><p>Chapter ${ch.number.toInt()}.<br>The end.</p>")
            c.db.chapters().setDownloaded(ch.id, true)
        }
        val file = File(app.cacheDir, "out.epub")
        writeEpub(c, m, c.db.chapters().list(m.id).asReversed(), Uri.fromFile(file), app) {}
        c.addBooks(listOf(Uri.fromFile(file)))
        val book = c.library.list(LocalCatalog.NOVELS, Query(), 1, 0).items.first()
        c.library.refresh(book.id)
        val chapters = c.db.chapters().list(book.id)
        assertEquals("The <Quiet> Book", book.title)
        assertEquals(listOf("Chapter 1", "Chapter 2", "Chapter 3"), chapters.asReversed().map { it.name })
        val words = blocksOf(c.library.text(book, chapters.last())).filterIsInstance<Block.Words>().map { it.text.text }
        assertEquals(listOf("Chapter 1", "It rained & rained.", "Chapter 1.", "The end."), words)
    }

    @Test
    fun comicsFromFiles() = runBlocking {
        val name = "Moss ${System.nanoTime()}"
        val files = (1..2).map { n ->
            File(app.cacheDir, "$name v$n.cbz").also { f ->
                ZipOutputStream(f.outputStream()).use { zip ->
                    for (p in listOf("10.jpg", "2.jpg", "1.jpg")) {
                        zip.putNextEntry(ZipEntry(p))
                        Bitmap.createBitmap(40, 60 + p.length, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 80, zip)
                        zip.closeEntry()
                    }
                }
            }
        }
        val (books, comics) = LocalCatalog.import(app, files.map(Uri::fromFile))
        assertEquals(0 to 1, books to comics)
        val row = c.library.list(LocalCatalog.COMICS, Query(), 1, 0).items.first()
        c.library.refresh(row.id)
        val chapters = c.db.chapters().list(row.id)
        assertEquals(2, chapters.size)
        val pages = c.library.pages(row, chapters.last())
        assertEquals(listOf("1.jpg", "2.jpg", "10.jpg"), pages.map { it.url.substringAfterLast('!') })
        assertTrue(c.library.source(LocalCatalog.COMICS).open(pages[0], pages[0].url, 0).use { it.body.bytes().size } > 100)
    }

    @Test
    fun movingKeepsProgress() = runBlocking {
        val from = title(1, "mv:${System.nanoTime()}", "Mover", 10, read = 6)
        val to = title(2, "mv:${System.nanoTime()}", "Mover", 14)
        c.db.manga().setNotes(from.id, "note")
        c.mover.move(c.db.manga().get(from.id)!!, to, MoveOptions())
        assertEquals(6, c.db.chapters().list(to.id).count { it.read })
        assertEquals("note", c.db.manga().get(to.id)!!.notes)
        assertTrue(!c.db.manga().get(from.id)!!.inLibrary)
        assertTrue(Mover.similarity("Solo Leveling", "Solo Levelling") > 0.85)
        assertTrue(Mover.similarity("Solo Leveling", "Blue Lock") < 0.3)
        title(3, "dup:${System.nanoTime()}", "Mover", 2)
        assertTrue(c.mover.duplicates().any { g -> g.count { it.title == "Mover" } >= 2 })
    }

    @Test
    fun outsideServices() = runBlocking {
        val lines = listOf("The rain stopped.", "She opened the door & smiled.")
        c.settings.update { copy(translator = "google", translateTo = "es") }
        val out = c.translation.translate(System.nanoTime(), lines)
        assertEquals(2, out.size)
        assertTrue(out[0], out[0].contains("lluvia", true))
        assertTrue(c.news.load().size > 5)
        // This build is newer than the last release, so there is nothing to offer.
        c.updater.check(force = true)
        assertTrue(newer("0.10.0", "0.9.3") && !newer("0.2.0", "0.2.0"))
    }

    @Test
    fun wordsAreSwapped() {
        val fix = swapper(listOf(Swap("Jon", "John"), Swap("(\\d+) yuan", "$1 coins", true), Swap("[broken", "x", true), Swap("a.b", "c$1")))
        val text = blocksOf("<p><b>jon</b> paid 30 yuan to a.b, not axb</p>", fix).filterIsInstance<Block.Words>().single().text
        assertEquals("John paid 30 coins to c$1, not axb", text.text)
        assertEquals(1, text.spanStyles.size)
    }

    @Test
    fun savedSearchesKeepNativeFilters() {
        class Pick : Filter.Select<String>("Kind", arrayOf("a", "b", "c"))
        class Want(n: String) : Filter.TriState(n)
        class Genres : Filter.Group<Want>("Genres", listOf(Want("x"), Want("y")))
        class Order : Filter.Sort("Order", arrayOf("p", "q"))
        fun fresh() = FilterList(Filter.Header("h"), Pick(), Genres(), Order())
        val used = fresh().apply {
            (this[1] as Pick).state = 2
            (this[2] as Genres).state[1].state = 2
            (this[3] as Order).state = Filter.Sort.Selection(1, true)
        }
        val saved = Query(text = "tree", native = used).save(5, "mine")
        val json = kotlinx.serialization.json.Json.encodeToString(SavedSearch.serializer(), saved)
        val back = kotlinx.serialization.json.Json.decodeFromString(SavedSearch.serializer(), json).query(Filters(native = fresh()))
        val n = back.native!!
        assertEquals("tree", back.text)
        assertEquals(2, (n[1] as Pick).state)
        assertEquals(listOf(0, 2), (n[2] as Genres).state.map { it.state })
        assertEquals(Filter.Sort.Selection(1, true), (n[3] as Order).state)
    }
}
