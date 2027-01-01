package app.komanoki

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.test.platform.app.InstrumentationRegistry
import app.komanoki.data.Chapter
import app.komanoki.data.Insight
import app.komanoki.data.InsightRow
import app.komanoki.data.Manga
import app.komanoki.data.Person
import app.komanoki.data.Suggestion
import app.komanoki.image.Cover
import app.komanoki.source.Status
import coil3.annotation.ExperimentalCoilApi
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okio.buffer
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** Fills the library with invented titles and drawn covers, for screenshots that show nobody's artwork. */
@OptIn(ExperimentalCoilApi::class)
class DemoTest {
    private val c = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as App).container

    private class Title(val name: String, val author: String, val sky: Int, val low: Int, val ink: Int, val status: Status)

    private val titles = listOf(
        Title("The Lighthouse Keeper's Atlas", "Mori Tanaka", 0xFF1E3A5F.toInt(), 0xFFF29E4C.toInt(), 0xFF0B1B2E.toInt(), Status.Ongoing),
        Title("Paper Moon Courier", "Ana Reyes", 0xFF3B2C66.toInt(), 0xFFE07A9B.toInt(), 0xFF1B1433.toInt(), Status.Ongoing),
        Title("Tea at the End of Winter", "H. Okabe", 0xFFBFD8E0.toInt(), 0xFFF7EBDD.toInt(), 0xFF3F5E63.toInt(), Status.Completed),
        Title("Copper Rain", "Jun Solberg", 0xFF7A2E1D.toInt(), 0xFFF0B27A.toInt(), 0xFF35130B.toInt(), Status.Ongoing),
        Title("A Garden for Machines", "Lio Hart", 0xFF2F6B4F.toInt(), 0xFFD9E8B5.toInt(), 0xFF12301F.toInt(), Status.Hiatus),
        Title("Night Train to Suzume", "K. Arai", 0xFF10182F.toInt(), 0xFF4F6FB5.toInt(), 0xFF05080F.toInt(), Status.Completed),
        Title("Borrowed Thunder", "Ines Falk", 0xFF5B4B8A.toInt(), 0xFFF6D860.toInt(), 0xFF241B40.toInt(), Status.Ongoing),
        Title("The Quiet Cartographer", "Sato & Lind", 0xFFD98E73.toInt(), 0xFFFBE9D0.toInt(), 0xFF6B3324.toInt(), Status.Ongoing),
        Title("Salt and Lanterns", "Noor Ito", 0xFF0F4C5C.toInt(), 0xFFFB8B24.toInt(), 0xFF052229.toInt(), Status.Ongoing),
    )

    @Test
    fun seed() = runBlocking {
        val now = System.currentTimeMillis()
        val rows = titles.mapIndexed { i, t ->
            val url = "demo:$i"
            put(Cover(0, url).key) { bitmap(700, 1000) { scene(it, t, i, RectF(0f, 0f, 700f, 1000f)) } }
            Manga(
                source = 0, url = url, title = t.name, cover = url, author = t.author, status = t.status.ordinal, rating = 8.1 + i * 0.13,
                genre = "Adventure, Drama, Slice of Life, Mystery", inLibrary = true, addedAt = now - i * 3_600_000L,
                description = "When the last ferry stops running, an apprentice finds a map that redraws itself every night. " +
                    "Each new line leads to someone the town has forgotten, and to a light that should have gone out years ago.",
                lastReadAt = if (i < 4) now - i * TimeUnit.HOURS.toMillis(20) else 0,
            )
        }
        val stored = c.db.manga().upsertListing(0, rows)
        stored.zip(rows).forEachIndexed { i, (row, wanted) ->
            c.db.manga().update(wanted.copy(id = row.id, fetchedAt = now + TimeUnit.DAYS.toMillis(30), newChapters = if (i == 6) 2 else 0))
            val count = 24 - i
            c.db.chapters().sync(
                row.id,
                (0 until count).map { n ->
                    val number = count - n
                    Chapter(
                        mangaId = row.id, url = "demo:$i/$number", name = "Chapter $number", position = n, number = number.toFloat(),
                        uploadedAt = now - TimeUnit.DAYS.toMillis(7L * n + i),
                    )
                },
            )
            val chapters = c.db.chapters().list(row.id)
            if (i < 4) {
                val at = chapters[count - 3 - i]
                chapters.filter { it.position > at.position }.forEach { c.db.chapters().setRead(it.id, true) }
                c.db.chapters().saveProgress(at.id, 3 + i, 12, false, wanted.lastReadAt)
            }
            if (i == 0) chapters.takeLast(6).forEach { chapter ->
                val dir = c.files.dir(row.id, chapter.id).apply { mkdirs() }
                repeat(12) { p -> save(c.files.page(dir, p), bitmap(900, 1300) { page(it, titles[0], chapter.id * 31 + p) }) }
                c.db.chapters().setDownloaded(chapter.id, true)
            }
        }
        c.settings.update { copy(welcomed = true, name = "Reader") }
        val night = titles[5]
        val novel = c.db.manga().upsertListing(0, listOf(Manga(source = 0, url = "demo:novel", title = "The Clockmaker's Orchard", cover = "demo:5", author = night.author))).single()
        c.db.manga().update(
            novel.copy(
                cover = "demo:5", author = "V. Marlowe", novel = true, inLibrary = true, addedAt = now, lastReadAt = now, fetchedAt = now + TimeUnit.DAYS.toMillis(30),
                genre = "Fantasy, Mystery", status = Status.Ongoing.ordinal, description = "Every tree in the orchard keeps a different time, and one of them has stopped.",
            ),
        )
        c.db.chapters().sync(novel.id, List(12) { n -> Chapter(mangaId = novel.id, url = "demo:novel/${12 - n}", name = "Chapter ${12 - n}", position = n, number = 12f - n, uploadedAt = now - TimeUnit.DAYS.toMillis(3L * n)) })
        c.db.chapters().list(novel.id).forEach { chapter ->
            val dir = c.files.dir(novel.id, chapter.id).apply { mkdirs() }
            c.files.page(dir, 0).writeText(STORY)
            c.db.chapters().setDownloaded(chapter.id, true)
        }
        val similar = titles.drop(3).mapIndexed { i, t -> Suggestion(t.name, "demo:${i + 3}", 78 + i) }
        val insight = Insight(
            url = "", score = 86, readers = 48_200, favourites = 3_910, format = "Manga", started = 2023, origin = "Japan",
            titles = listOf("灯台守の地図帳", "Todaimori no Chizucho"), tags = listOf("Coming of Age", "Maritime", "Found Family", "Magic"),
            characters = listOf("Haru", "Captain Ebb", "Minato", "The Keeper").mapIndexed { i, n -> Person(n, if (i < 2) "Main" else "Supporting", "demo:${i + 2}") },
            similar = similar,
        )
        c.db.manga().putInsight(InsightRow(stored[0].id, Json.encodeToString(Insight.serializer(), insight), now))
        // Sittings over the year, scores, page bookmarks and a quote, so statistics and the yearly story have something to tell.
        if (c.db.taste().of(stored[0].id).isEmpty()) {
            val random = Random(7)
            val start = java.time.LocalDate.now().withDayOfYear(1).let { if (java.time.LocalDate.now().dayOfYear < 40) it.minusYears(1) else it }
            val span = (java.time.LocalDate.now().toEpochDay() - start.toEpochDay()).toInt().coerceAtMost(364)
            for (d in 0..span) if (random.nextInt(10) < 6) {
                val m = stored[random.nextInt(random.nextInt(stored.size) + 1)]
                val at = start.plusDays(d.toLong()).atTime(listOf(7, 12, 18, 20, 21, 21, 22, 23)[random.nextInt(8)], random.nextInt(60)).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                val pages = 12 + random.nextInt(60)
                c.db.taste().add(app.komanoki.data.Session(mangaId = m.id, startedAt = at, seconds = pages * 21, pages = pages, strip = random.nextBoolean()))
                if (start.plusDays(d.toLong()).toEpochDay() < java.time.LocalDate.now().toEpochDay() - 14) c.db.stats().add(start.plusDays(d.toLong()).toEpochDay(), pages, pages * 21)
            }
            listOf(9, 8, 10, 7).forEachIndexed { i, n -> c.db.taste().score(stored[i].id, n) }
            val kept = c.db.chapters().list(stored[0].id).takeLast(3)
            kept.forEachIndexed { i, ch -> listOf(1, 4, 7).forEach { p -> c.db.marks().add(app.komanoki.data.PageMark(mangaId = stored[0].id, chapterId = ch.id, page = p + i, at = now - p * 1000L)) } }
            val first = c.db.chapters().list(novel.id).last()
            c.db.quotes().add(app.komanoki.data.Quote(mangaId = novel.id, chapterId = first.id, chapterName = first.name, text = "\u201cYou are early,\u201d said the walnut.", at = now))
        }
        val today = java.time.LocalDate.now().toEpochDay()
        listOf(38, 12, 0, 44, 25, 61, 19, 30, 8, 0, 17, 52, 40, 23).forEachIndexed { i, p -> if (p > 0) c.db.stats().add(today - i, p, p * 24) }
    }

    private fun put(key: String, draw: () -> Bitmap) {
        val editor = c.diskCache.openEditor(key) ?: return
        c.diskCache.fileSystem.sink(editor.data).buffer().use { draw().compress(Bitmap.CompressFormat.JPEG, 92, it.outputStream()) }
        editor.commit()
    }

    private fun save(file: File, image: Bitmap) = file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 90, it) }

    private fun bitmap(w: Int, h: Int, draw: (Canvas) -> Unit) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }

    /** Sky, sun or moon, three ridges and a landmark. */
    private fun scene(canvas: Canvas, t: Title, seed: Int, box: RectF) {
        val random = Random(seed * 77 + 5)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.save()
        canvas.clipRect(box)
        paint.shader = LinearGradient(0f, box.top, 0f, box.bottom, t.sky, t.low, Shader.TileMode.CLAMP)
        canvas.drawRect(box, paint)
        paint.shader = null
        paint.color = Color.argb(235, 255, 246, 225)
        val r = box.width() * (0.10f + random.nextFloat() * 0.10f)
        canvas.drawCircle(box.left + box.width() * (0.25f + random.nextFloat() * 0.5f), box.top + box.height() * (0.22f + random.nextFloat() * 0.16f), r, paint)
        repeat(3) { layer ->
            paint.color = blend(t.low, t.ink, 0.35f + layer * 0.3f)
            val base = box.top + box.height() * (0.60f + layer * 0.13f)
            val path = Path().apply { moveTo(box.left, box.bottom); lineTo(box.left, base) }
            val steps = 5 + layer
            var x = box.left
            repeat(steps) {
                val next = x + box.width() / steps
                path.quadTo((x + next) / 2, base - box.height() * (0.03f + random.nextFloat() * 0.12f), next, base + box.height() * 0.02f * random.nextFloat())
                x = next
            }
            path.lineTo(box.right, box.bottom)
            canvas.drawPath(path, paint)
        }
        // A lone tower with a lit window.
        val x = box.left + box.width() * (0.3f + random.nextFloat() * 0.4f)
        val foot = box.top + box.height() * 0.80f
        val w = box.width() * 0.045f
        val tall = box.height() * (0.16f + random.nextFloat() * 0.12f)
        paint.color = t.ink
        canvas.drawPath(Path().apply { moveTo(x - w, foot); lineTo(x - w * 0.6f, foot - tall); lineTo(x + w * 0.6f, foot - tall); lineTo(x + w, foot); close() }, paint)
        canvas.drawRect(x - w * 0.8f, foot - tall - w * 1.3f, x + w * 0.8f, foot - tall, paint)
        paint.color = 0xFFFFE08A.toInt()
        canvas.drawRect(x - w * 0.4f, foot - tall - w, x + w * 0.4f, foot - tall - w * 0.25f, paint)
        canvas.restore()
    }

    /** Four panels with white gutters, in greys like a printed page. */
    private fun page(canvas: Canvas, t: Title, seed: Long) {
        canvas.drawColor(Color.WHITE)
        val grey = Title(t.name, t.author, 0xFF9A9A9A.toInt(), 0xFFEDEDED.toInt(), 0xFF1C1C1C.toInt(), t.status)
        val random = Random(seed)
        val a = 380f + random.nextInt(160)
        val b = 820f + random.nextInt(120)
        val split = 340f + random.nextInt(220)
        val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 6f }
        listOf(RectF(40f, 40f, 860f, a), RectF(40f, a + 24, split, b), RectF(split + 24, a + 24, 860f, b), RectF(40f, b + 24, 860f, 1260f))
            .forEachIndexed { i, box ->
                scene(canvas, grey, (seed.toInt() * 7 + i), box)
                canvas.drawRect(box, frame)
            }
        val bubble = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val oval = RectF(80f, 80f, 370f, 220f)
        canvas.drawOval(oval, bubble)
        canvas.drawOval(oval, frame.apply { strokeWidth = 4f })
        canvas.drawText(listOf("The light is on.", "Did you hear it?", "Look, the map!", "Almost there.")[random.nextInt(4)], 118f, 160f, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 30f })
    }

    private fun blend(a: Int, b: Int, k: Float): Int {
        fun mix(x: Int, y: Int) = (x + (y - x) * k).toInt()
        return Color.rgb(mix(Color.red(a), Color.red(b)), mix(Color.green(a), Color.green(b)), mix(Color.blue(a), Color.blue(b)))
    }

    private companion object {
        const val STORY = "<h2>The Tree That Stopped</h2><p>Every tree in the orchard kept a different time. The pears ran a little fast, the plums a little slow, " +
            "and the old walnut by the gate was always, stubbornly, <em>right</em>.</p><p>Odile wound them each morning before breakfast. Forty-one keys on one iron ring, " +
            "and a coat with a pocket deep enough to lose them in.</p><p>\u201cYou are early,\u201d said the walnut.</p><p>\u201cYou are never early,\u201d said Odile, and turned the key. " +
            "Somewhere inside the bark, small brass teeth took hold of one another and began to walk.</p><hr><p>It was the quince she noticed last. " +
            "No ticking, no warmth under the hand. Only a ring of leaves on the grass, lying perfectly still while the wind went around them.</p>" +
            "<p>She knelt and put her ear to the trunk. Far down, where the roots went under the wall, something was counting <strong>backwards</strong>.</p>"
    }
}
