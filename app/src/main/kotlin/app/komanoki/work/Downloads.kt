package app.komanoki.work

import kotlinx.coroutines.flow.first
import app.komanoki.data.friendly
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import android.content.ContentResolver
import android.net.Uri
import androidx.compose.foundation.layout.size
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import app.komanoki.data.Chapter
import app.komanoki.data.Db
import app.komanoki.data.Download
import app.komanoki.data.Library
import app.komanoki.data.Settings
import app.komanoki.net.PageFiles
import app.komanoki.net.Transport
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import uy.kohesive.injekt.api.get

/** Which chapters a bulk download covers. The list runs from newest to oldest. */
enum class Batch(val label: String) {
    Next5("Next 5 unread"), Next25("Next 25 unread"), Unread("All unread"), All("Every chapter");

    fun pick(list: List<Chapter>): List<Chapter> {
        val missing = list.asReversed().filterNot { it.downloaded }
        return when (this) {
            Next5 -> missing.filterNot { it.read }.take(5)
            Next25 -> missing.filterNot { it.read }.take(25)
            Unread -> missing.filterNot { it.read }
            All -> missing
        }
    }
}

/** The download queue. The database holds it, so it survives restarts; [DownloadWorker] works through it. */
class Downloads(
    private val db: Db,
    private val library: Library,
    private val files: PageFiles,
    private val transport: Transport,
    private val settings: Settings,
    private val folders: Folders,
    private val work: () -> WorkManager,
) {
    val queue = db.downloads().queue()
    val saved = db.downloads().saved()
    /** Why the last copy to the user's own folder failed. */
    val copyTrouble = MutableStateFlow<String?>(null)

    suspend fun add(chapters: List<Chapter>) {
        val now = System.currentTimeMillis()
        db.downloads().add(chapters.filterNot { it.downloaded }.mapIndexed { i, c -> Download(c.id, addedAt = now + i) })
        resume()
    }

    fun pause() {
        settings.update { copy(downloadsPaused = true) }
        work().cancelUniqueWork(WORK)
    }

    suspend fun resume() {
        settings.update { copy(downloadsPaused = false) }
        db.downloads().requeue()
        start()
    }

    fun start() {
        val network = if (settings.state.value.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        work().enqueueUniqueWork(
            WORK, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<DownloadWorker>()
                .setConstraints(Constraints(requiredNetworkType = network))
                .apply { if (network == NetworkType.CONNECTED) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) }
                .build(),
        )
    }

    /** Takes chapters out of the queue, along with the pages fetched so far. */
    suspend fun cancel(chapterIds: List<Long>) {
        val rows = chapterIds.mapNotNull { db.chapters().get(it) }
        db.downloads().remove(chapterIds)
        // The worker may be on one of these: restarting it makes it pick the next.
        if (!settings.state.value.downloadsPaused && db.downloads().waiting() > 0) start() else work().cancelUniqueWork(WORK)
        withContext(Dispatchers.IO) { rows.filterNot { it.downloaded }.forEach { files.delete(it.mangaId, it.id) } }
    }

    /** Empties the queue. Chapters already saved stay. */
    suspend fun cancelAll() = cancel(db.downloads().queue().first().map { it.download.chapterId })

    suspend fun delete(chapters: List<Chapter>) = withContext(Dispatchers.IO) {
        chapters.forEach {
            db.chapters().setDownloaded(it.id, false)
            files.delete(it.mangaId, it.id)
        }
    }

    /** Frees the space of chapters that were read. Returns how many went. */
    suspend fun deleteFinished(): Int = db.downloads().finished().also { delete(it) }.size

    suspend fun deleteTitle(mangaId: Long) = delete(db.chapters().list(mangaId).filter { it.downloaded })

    /** Fetches every page of one chapter. Pages already on the device are kept, so a retry continues. */
    suspend fun save(chapter: Chapter, onPage: suspend (done: Int, total: Int) -> Unit) = coroutineScope {
        val manga = db.manga().get(chapter.mangaId) ?: error("This title is no longer stored")
        val catalog = library.source(manga.source)
        if (manga.novel) {
            onPage(0, 1)
            val target = files.page(files.dir(manga.id, chapter.id).apply { mkdirs() }, 0)
            target.writeText(library.text(manga, chapter.copy(downloaded = false)))
            db.chapters().setDownloaded(chapter.id, true)
            db.downloads().remove(listOf(chapter.id))
            return@coroutineScope
        }
        val pages = library.pages(manga, chapter.copy(downloaded = false))
        if (pages.isEmpty()) error("The source returned no pages for this chapter")
        val dir = files.dir(manga.id, chapter.id)
        val done = AtomicInteger()
        val gate = Semaphore(2)
        pages.mapIndexed { i, page ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    val target = files.page(dir, i)
                    if (target.length() == 0L) {
                        transport.fetch(catalog, page, target, dir.resolve("${target.name}.part")) { _, _ -> }
                    }
                    onPage(done.incrementAndGet(), pages.size)
                }
            }
        }.awaitAll()
        db.chapters().setDownloaded(chapter.id, true)
        db.downloads().remove(listOf(chapter.id))
        val s = settings.state.value
        // The chapter is safe in the app either way, so a full or missing folder must not fail the download.
        if (s.copyFolder.isNotEmpty()) copyTrouble.value = try { folders.copy(s.copyFolder, s.copyAs, manga, chapter, files.list(chapter), ::extension); null } catch (e: CancellationException) { throw e } catch (e: Exception) { e.friendly() }
    }

    /** Writes saved chapters as one CBZ, which most comic readers open. */
    suspend fun export(chapters: List<Chapter>, resolver: ContentResolver, target: Uri) = withContext(Dispatchers.IO) {
        val out = resolver.openOutputStream(target, "wt") ?: error("Could not write to that file")
        ZipOutputStream(out.buffered()).use { zip ->
            zip.setLevel(0)
            val ordered = chapters.sortedByDescending { it.position }
            ordered.forEachIndexed { n, chapter ->
                files.list(chapter).forEach { page ->
                    val folder = if (ordered.size > 1) "%04d %s/".format(n + 1, chapter.name.replace(Regex("[\\\\/:*?\"<>|]"), " ")) else ""
                    zip.putNextEntry(ZipEntry("$folder${page.name}.${extension(page)}"))
                    page.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    private fun extension(file: java.io.File): String {
        val head = ByteArray(12)
        file.inputStream().use { it.read(head) }
        return when {
            head[0] == 0x89.toByte() -> "png"
            head[0] == 'G'.code.toByte() -> "gif"
            String(head, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "webp"
            String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> "avif"
            else -> "jpg"
        }
    }

    companion object {
        const val WORK = "downloads"
    }
}
