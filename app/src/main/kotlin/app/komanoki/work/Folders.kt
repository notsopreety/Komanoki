package app.komanoki.work

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import app.komanoki.Container
import app.komanoki.data.Chapter
import app.komanoki.data.Manga
import app.komanoki.data.SaveAs
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Folders the user picked: one that gets a copy of every saved chapter, and ones that bring books in. */
class Folders(private val app: Context) {
    private val resolver: ContentResolver = app.contentResolver

    private class Entry(val name: String, val id: String, val folder: Boolean, val size: Long)

    private fun children(tree: Uri, id: String): List<Entry> {
        val out = ArrayList<Entry>()
        val columns = arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
        resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), columns, null, null, null)?.use { while (it.moveToNext()) out += Entry(it.getString(0).orEmpty(), it.getString(1), it.getString(2) == Document.MIME_TYPE_DIR, it.getLong(3)) } ?: error("The folder is not available")
        return out
    }

    private fun clean(name: String) = name.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), " ").trim().trimEnd('.').take(100).ifEmpty { "Untitled" }

    /** A new file in [folder], ready to be written. */
    fun file(folder: String, name: String, type: String): Uri {
        val tree = Uri.parse(folder)
        return DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)), type, name) ?: error("Could not write to your folder")
    }

    /** Puts a copy of a finished chapter where other apps can read it. */
    suspend fun copy(folder: String, form: SaveAs, manga: Manga, chapter: Chapter, pages: List<File>, ending: (File) -> String) = withContext(Dispatchers.IO) {
        val tree = Uri.parse(folder)
        val root = DocumentsContract.getTreeDocumentId(tree)
        fun make(parent: String, name: String, type: String) = DocumentsContract.getDocumentId(DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, parent), type, name) ?: error("Could not write to your folder"))
        fun folder(parent: String, name: String) = children(tree, parent).firstOrNull { it.folder && it.name == name }?.id ?: make(parent, name, Document.MIME_TYPE_DIR)
        fun write(id: String) = resolver.openOutputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id), "wt")!!
        val title = folder(root, clean(manga.title))
        val name = clean(listOfNotNull(chapter.name, chapter.scanlator?.takeIf { it.isNotBlank() }?.let { "[$it]" }).joinToString(" "))
        if (form == SaveAs.Cbz) {
            val there = children(tree, title).firstOrNull { it.name == "$name.cbz" }?.id ?: make(title, "$name.cbz", "application/vnd.comicbook+zip")
            ZipOutputStream(write(there).buffered()).use { zip ->
                zip.setLevel(0)
                pages.forEach { p -> zip.putNextEntry(ZipEntry("${p.name}.${ending(p)}")); p.inputStream().use { it.copyTo(zip) }; zip.closeEntry() }
            }
        } else {
            val target = folder(title, name)
            val have = children(tree, target).associateBy { it.name }
            pages.forEach { p ->
                val file = "${p.name}.${ending(p)}"
                val id = have[file]?.id ?: make(target, file, "image/${ending(p).let { if (it == "jpg") "jpeg" else it }}")
                write(id).use { out -> p.inputStream().use { it.copyTo(out) } }
            }
        }
    }

    /** Brings in what is new in the watched folders. Files seen before are known by name and size. */
    suspend fun scan(c: Container): Int = withContext(Dispatchers.IO) {
        var added = 0
        val known = HashSet(c.searches.getStringSet("watched", emptySet()).orEmpty())
        c.settings.state.value.watched.forEach { folder ->
            val tree = Uri.parse(folder)
            suspend fun walk(id: String, depth: Int) {
                for (e in children(tree, id)) {
                    if (e.folder) { if (depth < 4) walk(e.id, depth + 1); continue }
                    if (e.name.substringAfterLast('.').lowercase() !in setOf("epub", "cbz", "zip", "pdf", "txt")) continue
                    val mark = "${e.name}|${e.size}"
                    if (mark in known) continue
                    if (runCatching { c.addBooks(listOf(DocumentsContract.buildDocumentUriUsingTree(tree, e.id))) }.isSuccess) added++
                    // A file that cannot be read is not tried again and again either.
                    known += mark
                    c.searches.edit().putStringSet("watched", HashSet(known)).apply()
                }
            }
            runCatching { walk(DocumentsContract.getTreeDocumentId(tree), 0) }
        }
        added
    }
}
