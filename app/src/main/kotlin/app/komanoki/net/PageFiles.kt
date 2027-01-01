package app.komanoki.net

import android.content.Context
import androidx.compose.foundation.layout.size
import app.komanoki.data.Chapter
import java.io.File
import java.util.Locale
import kotlinx.coroutines.flow.filter

/** Where saved chapters live: `downloads/<title>/<chapter>/0001`, with a marker once complete. */
class PageFiles(context: Context) {
    private val root = (context.getExternalFilesDir(null) ?: context.filesDir).resolve("downloads")

    /** A font the user brought for novels. */
    val ownFont: File = context.filesDir.resolve("novel-font")

    /** Half-finished pages the reader can pick up again. The system may clear them. */
    val partial: File = context.cacheDir.resolve("partial").apply { mkdirs() }

    fun dir(mangaId: Long, chapterId: Long): File = root.resolve("$mangaId/$chapterId")
    fun page(dir: File, index: Int): File = dir.resolve("%04d".format(java.util.Locale.ROOT, index))

    fun find(mangaId: Long, chapterId: Long, index: Int): File? = page(dir(mangaId, chapterId), index).takeIf { it.length() > 0 }

    fun list(chapter: Chapter): List<File> = dir(chapter.mangaId, chapter.id)
        .listFiles { f -> !f.name.endsWith(".part") }.orEmpty().sortedBy { it.name }

    fun delete(mangaId: Long, chapterId: Long) {
        dir(mangaId, chapterId).deleteRecursively()
        root.resolve("$mangaId").takeIf { it.list()?.isEmpty() == true }?.delete()
    }

    fun size(mangaId: Long): Long = root.resolve("$mangaId").walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    fun size(): Long = root.walkBottomUp().filter { it.isFile }.sumOf { it.length() }

    /** Removes folders no chapter row points to any more. */
    fun sweep(keep: Set<Long>) {
        root.listFiles().orEmpty().forEach { title ->
            title.listFiles().orEmpty().filter { it.name.toLongOrNull() !in keep }.forEach { it.deleteRecursively() }
            title.takeIf { it.list()?.isEmpty() == true }?.delete()
        }
    }
}
