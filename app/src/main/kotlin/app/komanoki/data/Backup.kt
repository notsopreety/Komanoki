package app.komanoki.data

import app.komanoki.source.Catalogs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

@Serializable
private data class BackupFile(val version: Int = 1, val sources: List<Long> = emptyList(), val titles: List<BackupTitle> = emptyList())

@Serializable
private data class BackupTitle(
    val source: Long, val url: String, val title: String, val cover: String? = null, val author: String? = null,
    val publicUrl: String? = null, val remoteId: Long = 0, val saved: Boolean = true, val addedAt: Long = 0,
    val lastReadAt: Long = 0, val readerMode: String? = null, val branch: String? = null, val adult: Boolean = false,
    val chapters: List<BackupChapter> = emptyList(),
)

@Serializable
private data class BackupChapter(
    val url: String, val name: String, val position: Int, val number: Float = -1f, val branch: String? = null,
    val read: Boolean = false, val page: Int = 0, val pages: Int = 0, val at: Long = 0,
)

/** Library, history and source list in one JSON file. Images are not included. */
class Backup(private val db: Db, private val catalogs: Catalogs) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    suspend fun write(out: OutputStream): Int = withContext(Dispatchers.IO) {
        val titles = db.manga().worthKeeping().map { m ->
            BackupTitle(
                m.source, m.url, m.title, m.cover, m.author, m.publicUrl, m.remoteId, m.inLibrary, m.addedAt, m.lastReadAt,
                m.readerMode, m.branch, m.adult,
                db.chapters().list(m.id).filter { it.read || it.lastReadAt > 0 }.map {
                    BackupChapter(it.url, it.name, it.position, it.number, it.branch, it.read, it.lastPage, it.pageCount, it.lastReadAt)
                },
            )
        }
        val file = BackupFile(sources = catalogs.enabled.value.map { it.id }, titles = titles)
        out.bufferedWriter().use { it.write(json.encodeToString(BackupFile.serializer(), file)) }
        titles.size
    }

    /** Adds to what is there: nothing is removed, and the further reading position wins. */
    suspend fun read(input: InputStream): Int = withContext(Dispatchers.IO) {
        val file = json.decodeFromString(BackupFile.serializer(), input.bufferedReader().use { it.readText() })
        val known = catalogs.enabled.value.map { it.id }
        catalogs.replaceEnabled((known + file.sources).distinct())
        file.titles.forEach { t ->
            val row = db.manga().upsertListing(
                t.source,
                listOf(
                    Manga(
                        source = t.source, url = t.url, title = t.title, cover = t.cover, author = t.author,
                        publicUrl = t.publicUrl, remoteId = t.remoteId, adult = t.adult,
                    ),
                ),
            ).first()
            db.manga().update(
                row.copy(
                    inLibrary = row.inLibrary || t.saved, addedAt = maxOf(row.addedAt, t.addedAt),
                    lastReadAt = maxOf(row.lastReadAt, t.lastReadAt), readerMode = row.readerMode ?: t.readerMode,
                    branch = row.branch ?: t.branch,
                ),
            )
            val mine = db.chapters().list(row.id).associateBy { it.url }
            val merged = t.chapters.map { b ->
                val old = mine[b.url]
                when {
                    old == null -> Chapter(
                        mangaId = row.id, url = b.url, name = b.name, position = b.position, number = b.number, branch = b.branch,
                        read = b.read, lastPage = b.page, pageCount = b.pages, lastReadAt = b.at,
                    )
                    b.at > old.lastReadAt || (b.read && !old.read) ->
                        old.copy(read = old.read || b.read, lastPage = b.page, pageCount = b.pages, lastReadAt = maxOf(old.lastReadAt, b.at))
                    else -> old
                }
            }
            db.chapters().insert(merged.filter { it.id == 0L })
            db.chapters().update(merged.filter { it.id != 0L })
        }
        file.titles.size
    }
}
