package app.komanoki

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import app.komanoki.data.AppSettings
import app.komanoki.data.Chapter
import app.komanoki.data.Manga
import app.komanoki.data.Screenshots
import app.komanoki.data.Secret
import app.komanoki.data.Track
import app.komanoki.data.hidesScreen
import app.komanoki.data.secret
import app.komanoki.image.PageImage
import app.komanoki.novel.writeText
import app.komanoki.ui.reader.savePictures
import app.komanoki.work.CheckLog
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The options and tools added in 0.5. */
class ChoicesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val c = (context.applicationContext as App).container

    private suspend fun title(name: String, adult: Boolean = false, novel: Boolean = false) =
        c.db.manga().upsertListing(1, listOf(Manga(source = 1, url = "ct:$name", title = name, adult = adult, novel = novel))).first()

    @Test
    fun screenshotsAndSecrets() = runBlocking {
        val plain = title("Plain"); val adult = title("Grown", adult = true)
        val s = AppSettings(incognito = false, adultIncognito = false)
        assertFalse(s.hidesScreen(adult))
        assertTrue(s.copy(screenshots = Screenshots.NotAdult).hidesScreen(adult))
        assertFalse(s.copy(screenshots = Screenshots.NotAdult).hidesScreen(plain))
        assertFalse(s.copy(screenshots = Screenshots.NotSecret).hidesScreen(plain))
        Secret.titles += plain.id
        try {
            assertTrue(s.secret(plain))
            assertTrue(s.copy(screenshots = Screenshots.NotSecret).hidesScreen(plain))
        } finally { Secret.titles -= plain.id }
        assertFalse(s.secret(plain))
        assertTrue(s.copy(screenshots = Screenshots.Never).hidesScreen(null))
    }

    @Test
    fun checkLogKeepsTheLatest() {
        CheckLog.clear(context)
        repeat(450) { CheckLog.add(context, "line $it") }
        val all = CheckLog.read(context)
        assertTrue(all.size in 400..401)
        assertEquals("line 449", all.last())
        CheckLog.clear(context)
        assertTrue(CheckLog.read(context).isEmpty())
    }

    @Test
    fun trackedAndLatelyRead() = runBlocking {
        val m = title("Followed")
        assertFalse(c.db.manga().tracked().first().any { it.id == m.id })
        c.db.tracks().put(Track(mangaId = m.id, service = 1, remoteId = 5, title = "Followed", url = "https://example.org"))
        assertTrue(c.db.manga().tracked().first().any { it.id == m.id })
        val now = System.currentTimeMillis()
        c.db.manga().update(c.db.manga().get(m.id)!!.copy(lastReadAt = now, inLibrary = false))
        assertTrue(c.db.manga().readLately(now - 1000).any { it.id == m.id })
        c.db.manga().update(c.db.manga().get(m.id)!!.copy(inLibrary = true))
        assertFalse(c.db.manga().readLately(now - 1000).any { it.id == m.id })
        c.db.manga().update(c.db.manga().get(m.id)!!.copy(inLibrary = false, lastReadAt = 0))
    }

    private suspend fun saved(m: Manga, pages: Int): Chapter {
        c.db.chapters().sync(m.id, listOf(Chapter(mangaId = m.id, url = "${m.url}/1", name = "One", position = 0)))
        val chapter = c.db.chapters().list(m.id).single()
        val dir = c.files.dir(m.id, chapter.id).apply { mkdirs() }
        repeat(pages) { p ->
            val b = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
            Canvas(b).apply { drawColor(-1); repeat(6) { drawCircle(40f + 40 * it + p * 7, 60f + 50 * ((it * 3 + p) % 6), 30f, Paint().apply { color = 0xFF000000.toInt() or (it * 7919 * (p + 1)) }) } }
            c.files.page(dir, p).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        c.db.chapters().setDownloaded(chapter.id, true)
        return chapter
    }

    @Test
    fun savesSeveralPagesToTheGallery() = runBlocking {
        val m = title("Pictures")
        val chapter = saved(m, 3)
        savePictures(context, c, (0..2).map { PageImage(m.source, m.id, chapter.id, it, "", null) })
        val names = ArrayList<String>()
        val media = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        context.contentResolver.query(media, arrayOf("_display_name"), "_display_name LIKE ?", arrayOf("komanoki-${chapter.id}-%"), null)!!.use { while (it.moveToNext()) names += it.getString(0) }
        context.contentResolver.delete(media, "_display_name LIKE ?", arrayOf("komanoki-${chapter.id}-%"))
        assertEquals(3, names.size)
    }

    @Test
    fun hiddenPagesComeBack() = runBlocking {
        val m = title("Hidden")
        val chapter = saved(m, 2)
        val print = c.images.fingerprint(PageImage(m.source, m.id, chapter.id, 0, "", null))!!
        c.db.marks().hide(app.komanoki.data.HiddenPage(m.source, print, 1))
        assertTrue(print in c.db.marks().hidden(m.source).first().map { it.print })
        c.db.marks().unhide(m.source, listOf(print))
        assertFalse(print in c.db.marks().hidden(m.source).first().map { it.print })
    }

    @Test
    fun novelAsPlainText() = runBlocking {
        val m = title("Written", novel = true)
        c.db.chapters().sync(m.id, listOf(Chapter(mangaId = m.id, url = "ct/1", name = "First", position = 0)))
        val chapter = c.db.chapters().list(m.id).single()
        val dir = c.files.dir(m.id, chapter.id).apply { mkdirs() }
        c.files.page(dir, 0).writeText("<p>Hello <b>there</b></p><p>Second line</p>")
        c.db.chapters().setDownloaded(chapter.id, true)
        val out = File(context.cacheDir, "ct.txt")
        writeText(c, m, c.db.chapters().list(m.id), Uri.fromFile(out), context) {}
        val text = out.readText()
        assertTrue(text, text.startsWith("Written\n") && "First" in text && "Hello there\n\nSecond line" in text && '<' !in text)
    }

    @Test
    fun newSettingsSurviveARestart() {
        val s = AppSettings(backdrop = 0.2f, pinned = setOf("1|a"), hints = emptySet(), pagesAhead = 6)
        val json = kotlinx.serialization.json.Json
        assertEquals(s, json.decodeFromString(AppSettings.serializer(), json.encodeToString(AppSettings.serializer(), s)))
    }

    @Test
    fun everyVersionHasNotes() = runBlocking {
        val all = c.updater.history()
        assertTrue(all.map { it.first }.containsAll(listOf("0.4.0", "0.3.0", "0.2.0")))
        assertTrue(all.all { it.second.length > 50 })
    }

    @Test
    fun aCheckLeavesALog() = runBlocking {
        CheckLog.clear(context)
        val before = c.settings.state.value
        c.settings.update { copy(checkUpdates = true, checkOnWifi = false) }
        try {
            val work = androidx.work.OneTimeWorkRequestBuilder<app.komanoki.work.UpdateWorker>().build()
            val manager = androidx.work.WorkManager.getInstance(context)
            manager.enqueue(work)
            kotlinx.coroutines.withTimeout(60_000) { manager.getWorkInfoByIdFlow(work.id).first { it?.state?.isFinished == true } }
            val log = CheckLog.read(context)
            assertTrue(log.toString(), log.first().startsWith("Started") && log.last().startsWith("Done."))
        } finally { c.settings.update { copy(checkUpdates = before.checkUpdates, checkOnWifi = before.checkOnWifi) } }
    }

    @Test
    fun matchesComeInTheChosenOrder() = runBlocking {
        val m = title("Solo Leveling")
        val sources = c.catalogs.enabled.first().filter { !it.novel }
        val found = c.mover.find(m, sources, app.komanoki.data.MoveOptions(order = app.komanoki.data.MoveOrder.Most))
        assertTrue("only ${found.size} found", found.size >= 2)
        assertEquals(found.map { it.chapters }.sortedDescending(), found.map { it.chapters })
        val newest = c.mover.find(m, sources, app.komanoki.data.MoveOptions(order = app.komanoki.data.MoveOrder.Newest))
        assertEquals(newest.map { it.newest }.sortedDescending(), newest.map { it.newest })
    }
}
