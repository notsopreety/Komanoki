package app.komanoki.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.core.content.edit
import app.komanoki.extension.Plugins
import app.komanoki.extension.Stores
import app.komanoki.source.Catalogs
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import org.jsoup.nodes.Document

@Serializable
data class BackupFile(
    val version: Int = 2, val sources: List<Long> = emptyList(), val titles: List<BackupTitle> = emptyList(), val shelves: List<Category> = emptyList(),
    val settings: String? = null, val stores: List<String> = emptyList(), val pluginLists: List<String> = emptyList(), val days: List<ReadingDay> = emptyList(), val at: Long = 0, val dismissed: List<Dismissed> = emptyList(),
)

@Serializable
data class BackupTitle(
    val source: Long, val url: String, val title: String, val cover: String? = null, val author: String? = null,
    val publicUrl: String? = null, val remoteId: Long = 0, val saved: Boolean = true, val addedAt: Long = 0,
    val lastReadAt: Long = 0, val readerMode: String? = null, val branch: String? = null, val adult: Boolean = false,
    val chapters: List<BackupChapter> = emptyList(), val novel: Boolean = false, val notes: String? = null, val locked: String? = null,
    val description: String? = null, val genre: String? = null, val status: Int = 0, val favourite: Int = 0, val hiddenGroups: String? = null,
    val shelves: List<Long> = emptyList(), val tracks: List<BackupTrack> = emptyList(),
    val score: Int = 0, val marks: List<BackupMark> = emptyList(), val quotes: List<BackupQuote> = emptyList(), val sittings: List<BackupSitting> = emptyList(),
)

@Serializable
data class BackupMark(val chapter: String, val page: Int, val at: Long = 0)

@Serializable
data class BackupQuote(val chapter: String, val name: String, val text: String, val at: Long = 0)

@Serializable
data class BackupSitting(val at: Long, val seconds: Int, val pages: Int, val strip: Boolean = false)

@Serializable
data class BackupChapter(
    val url: String, val name: String, val position: Int, val number: Float = -1f, val branch: String? = null,
    val read: Boolean = false, val page: Int = 0, val pages: Int = 0, val at: Long = 0, val bookmarked: Boolean = false,
)

@Serializable
data class BackupTrack(val service: Int, val remoteId: Long, val title: String, val url: String, val status: Int = 0, val score: Int = 0, val progress: Float = 0f, val total: Int = 0, val startedAt: Long = 0, val finishedAt: Long = 0)

/** Everything but images in one JSON file. Also reads backups of the Tachiyomi family. */
class Backup(private val db: Db, private val catalogs: Catalogs, private val settings: Settings, private val stores: Stores, private val plugins: Plugins, private val kotatsu: () -> Kotatsu) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    suspend fun collect(): BackupFile = withContext(Dispatchers.IO) {
        val titles = db.manga().worthKeeping().map { m ->
            val marks = db.marks().list(m.id)
            val quotes = db.quotes().list(m.id)
            val urls = if (marks.isEmpty() && quotes.isEmpty()) emptyMap() else db.chapters().list(m.id).associate { it.id to it.url }
            val noted = (marks.map { it.chapterId } + quotes.map { it.chapterId }).toHashSet()
            BackupTitle(
                m.source, m.url, m.title, m.cover?.takeUnless { it.startsWith("file:") }, m.author, m.publicUrl, m.remoteId, m.inLibrary, m.addedAt, m.lastReadAt, m.readerMode, m.branch, m.adult,
                db.chapters().list(m.id).filter { it.read || it.lastReadAt > 0 || it.bookmarked || it.id in noted }.map { BackupChapter(it.url, it.name, it.position, it.number, it.branch, it.read, it.lastPage, it.pageCount, it.lastReadAt, it.bookmarked) },
                m.novel, m.notes, m.locked, if (m.locked.isNullOrEmpty()) null else m.description, if (m.locked.isNullOrEmpty()) null else m.genre, m.status, m.favourite, m.hiddenGroups,
                db.categories().of(m.id), db.tracks().of(m.id).map { BackupTrack(it.service, it.remoteId, it.title, it.url, it.status.ordinal, it.score, it.progress, it.total, it.startedAt, it.finishedAt) },
                m.myScore, marks.mapNotNull { k -> urls[k.chapterId]?.let { BackupMark(it, k.page, k.at) } }, quotes.map { BackupQuote(urls[it.chapterId].orEmpty(), it.chapterName, it.text, it.at) },
                db.taste().of(m.id).map { BackupSitting(it.startedAt, it.seconds, it.pages, it.strip) },
            )
        }
        BackupFile(
            sources = catalogs.enabled.value.map { it.id }, titles = titles, shelves = db.categories().all(), settings = settings.export(),
            stores = stores.stores.value.map { it.url }, pluginLists = plugins.lists.value, days = db.stats().days().first(), at = System.currentTimeMillis(), dismissed = db.taste().dismissed().first(),
        )
    }

    suspend fun write(out: OutputStream): Int = withContext(Dispatchers.IO) {
        val file = collect()
        out.bufferedWriter().use { it.write(json.encodeToString(BackupFile.serializer(), file)) }
        file.titles.size
    }

    suspend fun read(input: InputStream): Int = withContext(Dispatchers.IO) {
        val raw = input.use { it.readBytes() }
        if (raw.size > 3 && raw[0] == 'P'.code.toByte() && raw[1] == 'K'.code.toByte()) return@withContext kotatsu().import(KotatsuFormat.read(raw) ?: error("That archive is not a backup Komanoki can read"))
        val zipped = raw.size > 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()
        val bytes = if (zipped) GZIPInputStream(raw.inputStream()).use { it.readBytes() } else raw
        val file = if (bytes.firstOrNull() == '{'.code.toByte()) json.decodeFromString(BackupFile.serializer(), bytes.decodeToString()) else OtherBackup.read(bytes)
        apply(file, withSettings = true)
        file.titles.size
    }

    /** Adds to what is there: nothing is removed, and the further reading position wins. */
    suspend fun apply(file: BackupFile, withSettings: Boolean) = withContext(Dispatchers.IO) {
        if (withSettings) {
            file.settings?.let { runCatching { settings.import(it) } }
            file.stores.forEach { runCatching { stores.add(it) } }
            file.pluginLists.forEach { runCatching { plugins.addList(it) } }
        }
        if (file.sources.isNotEmpty()) catalogs.replaceEnabled((catalogs.enabled.value.map { it.id } + file.sources).distinct())
        // Shelves are matched by name; their numbers differ between devices.
        val shelf = HashMap<Long, Long>()
        file.shelves.sortedBy { it.parent != 0L }.forEach { s ->
            val here = db.categories().all()
            shelf[s.id] = here.firstOrNull { it.name.equals(s.name, true) }?.id ?: db.categories().insert(s.copy(id = 0, parent = shelf[s.parent] ?: 0, position = here.size))
        }
        val mineDays = db.stats().days().first().associateBy { it.day }
        file.days.forEach { d ->
            val m = mineDays[d.day]
            val pages = d.pages - (m?.pages ?: 0)
            val seconds = d.seconds - (m?.seconds ?: 0)
            if (pages > 0 || seconds > 0) db.stats().add(d.day, pages.coerceAtLeast(0), seconds.coerceAtLeast(0))
        }
        file.dismissed.forEach { db.taste().dismiss(it) }
        file.titles.forEach { t -> restore(t, shelf) }
    }

    private suspend fun restore(t: BackupTitle, shelf: Map<Long, Long>) {
        val row = db.manga().upsertListing(
            t.source, listOf(Manga(source = t.source, url = t.url, title = t.title, cover = t.cover, author = t.author, publicUrl = t.publicUrl, remoteId = t.remoteId, adult = t.adult, novel = t.novel)),
        ).first()
        val edited = !t.locked.isNullOrEmpty() && row.locked.isNullOrEmpty()
        db.manga().update(
            row.copy(
                inLibrary = row.inLibrary || t.saved, addedAt = maxOf(row.addedAt, t.addedAt), lastReadAt = maxOf(row.lastReadAt, t.lastReadAt), readerMode = row.readerMode ?: t.readerMode,
                branch = row.branch ?: t.branch, notes = row.notes ?: t.notes, hiddenGroups = row.hiddenGroups ?: t.hiddenGroups, favourite = if (row.favourite > 0) row.favourite else t.favourite,
                locked = row.locked ?: t.locked, title = if (edited) t.title else row.title, author = if (edited) t.author else row.author, description = if (edited) t.description else row.description,
                genre = if (edited) t.genre else row.genre, status = if (edited) t.status else row.status, novel = row.novel || t.novel, myScore = if (row.myScore > 0) row.myScore else t.score,
            ),
        )
        val mine = db.chapters().list(row.id).associateBy { it.url }
        val merged = t.chapters.distinctBy { it.url }.map { b ->
            val old = mine[b.url]
            when {
                old == null -> Chapter(
                    mangaId = row.id, url = b.url, name = b.name, position = b.position, number = b.number, branch = b.branch, read = b.read, lastPage = b.page, pageCount = b.pages, lastReadAt = b.at, bookmarked = b.bookmarked,
                )
                b.at > old.lastReadAt || (b.read && !old.read) || (b.bookmarked && !old.bookmarked) -> old.copy(
                    read = old.read || b.read, lastPage = if (b.at > old.lastReadAt) b.page else old.lastPage, pageCount = maxOf(old.pageCount, b.pages), lastReadAt = maxOf(old.lastReadAt, b.at), bookmarked = old.bookmarked || b.bookmarked,
                )
                else -> old
            }
        }
        db.chapters().insert(merged.filter { it.id == 0L })
        db.chapters().update(merged.filter { it.id != 0L })
        if (t.marks.isNotEmpty() || t.quotes.isNotEmpty()) {
            val ids = db.chapters().list(row.id).associate { it.url to it.id }
            t.marks.forEach { k -> ids[k.chapter]?.let { db.marks().add(PageMark(mangaId = row.id, chapterId = it, page = k.page, at = k.at)) } }
            val have = db.quotes().list(row.id).mapTo(HashSet()) { it.text }
            t.quotes.filter { it.text !in have }.forEach { q -> db.quotes().add(Quote(mangaId = row.id, chapterId = ids[q.chapter] ?: 0, chapterName = q.name, text = q.text, at = q.at)) }
        }
        if (t.sittings.isNotEmpty()) {
            val have = db.taste().of(row.id).mapTo(HashSet()) { it.startedAt }
            t.sittings.filter { it.at !in have }.forEach { db.taste().add(Session(mangaId = row.id, startedAt = it.at, seconds = it.seconds, pages = it.pages, strip = it.strip)) }
        }
        val shelves = t.shelves.mapNotNull { shelf[it] }
        if (shelves.isNotEmpty()) db.categories().link(shelves.map { MangaCategory(row.id, it) })
        val tracked = db.tracks().of(row.id).mapTo(HashSet()) { it.service }
        t.tracks.filter { it.service !in tracked }.forEach {
            db.tracks().put(Track(mangaId = row.id, service = it.service, remoteId = it.remoteId, title = it.title, url = it.url, status = TrackStatus.entries.getOrElse(it.status) { TrackStatus.Reading }, score = it.score, progress = it.progress, total = it.total, startedAt = it.startedAt, finishedAt = it.finishedAt))
        }
    }
}

/** The protobuf layout Tachiyomi, Mihon and their relatives share. Only what we can use is read. */
@OptIn(ExperimentalSerializationApi::class)
private object OtherBackup {
    @Serializable
    private class File(@ProtoNumber(1) val manga: List<Entry> = emptyList(), @ProtoNumber(2) val categories: List<Cat> = emptyList(), @ProtoNumber(106) val stores: List<StoreRef> = emptyList())

    @Serializable
    private class StoreRef(@ProtoNumber(1) val url: String = "")

    @Serializable
    private class Cat(@ProtoNumber(1) val name: String = "", @ProtoNumber(2) val order: Long = 0, @ProtoNumber(3) val id: Long = 0)

    @Serializable
    private class Entry(
        @ProtoNumber(1) val source: Long = 0, @ProtoNumber(2) val url: String = "", @ProtoNumber(3) val title: String = "", @ProtoNumber(5) val author: String? = null,
        @ProtoNumber(8) val status: Int = 0, @ProtoNumber(9) val cover: String? = null, @ProtoNumber(13) val added: Long = 0, @ProtoNumber(16) val chapters: List<Chap> = emptyList(),
        @ProtoNumber(17) val categories: List<Long> = emptyList(), @ProtoNumber(18) val tracking: List<Tr> = emptyList(), @ProtoNumber(100) val favorite: Boolean = true,
        @ProtoNumber(104) val history: List<Hist> = emptyList(), @ProtoNumber(110) val notes: String = "", @ProtoNumber(8000) val novel: Boolean = false,
    )

    @Serializable
    private class Chap(
        @ProtoNumber(1) val url: String = "", @ProtoNumber(2) val name: String = "", @ProtoNumber(4) val read: Boolean = false, @ProtoNumber(5) val bookmark: Boolean = false,
        @ProtoNumber(6) val page: Long = 0, @ProtoNumber(9) val number: Float = 0f, @ProtoNumber(10) val order: Long = 0,
    )

    @Serializable
    private class Hist(@ProtoNumber(1) val url: String = "", @ProtoNumber(2) val at: Long = 0)

    @Serializable
    private class Tr(
        @ProtoNumber(1) val service: Int = 0, @ProtoNumber(4) val url: String = "", @ProtoNumber(5) val title: String = "", @ProtoNumber(6) val progress: Float = 0f, @ProtoNumber(7) val total: Int = 0,
        @ProtoNumber(8) val score: Float = 0f, @ProtoNumber(9) val status: Int = 0, @ProtoNumber(10) val started: Long = 0, @ProtoNumber(11) val finished: Long = 0, @ProtoNumber(100) val mediaId: Long = 0,
    )

    // Their numbers for the services we also know, and how each numbers its lists.
    private val services = mapOf(1 to 2, 2 to 1, 3 to 3, 4 to 6, 5 to 5, 7 to 4)

    fun read(bytes: ByteArray): BackupFile {
        val file = runCatching { ProtoBuf.decodeFromByteArray(File.serializer(), bytes) }.getOrElse { error("That file is not a backup Komanoki can read") }
        val ids = file.categories.associate { it.order to it.id.takeIf { id -> id != 0L }.let { id -> id ?: (it.order + 1) } }
        return BackupFile(
            stores = file.stores.map { it.url }.filter { it.isNotEmpty() },
            shelves = file.categories.sortedBy { it.order }.mapIndexed { i, c -> Category(ids.getValue(c.order), c.name, i) },
            titles = file.manga.filter { it.url.isNotEmpty() }.map { m ->
                val seen = m.history.associate { it.url to it.at }
                BackupTitle(
                    m.source, m.url, m.title, m.cover, m.author, saved = m.favorite, addedAt = m.added, lastReadAt = m.history.maxOfOrNull { it.at } ?: 0, novel = m.novel, notes = m.notes.ifEmpty { null },
                    shelves = m.categories.mapNotNull { ids[it] },
                    chapters = m.chapters.filter { it.read || it.bookmark || it.page > 0 || it.url in seen }.map { BackupChapter(it.url, it.name, it.order.toInt(), it.number, null, it.read, it.page.toInt(), 0, seen[it.url] ?: 0, it.bookmark) },
                    tracks = m.tracking.mapNotNull { t ->
                        val id = services[t.service] ?: return@mapNotNull null
                        val status = when (t.status) { 1 -> 0; 2 -> 1; 3 -> 2; 4 -> 3; 5, 6 -> 4; else -> 0 }
                        BackupTrack(id, t.mediaId, t.title, t.url, status, if (t.score <= 10) (t.score * 10).toInt() else t.score.toInt(), t.progress, t.total, t.started, t.finished)
                    },
                )
            },
        )
    }
}

/**
 * Keeps devices in step through a folder the user already syncs with something else. Each device writes
 * its own file and reads the others', so two of them can never overwrite each other's news.
 */
class Sync(private val app: Context, private val settings: Settings, private val backup: Backup) {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()

    suspend fun run(): String = lock.withLock {
        withContext(Dispatchers.IO) {
            val s = settings.state.value
            if (s.syncFolder.isEmpty()) error("Choose a folder first")
            val tree = Uri.parse(s.syncFolder)
            val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val resolver = app.contentResolver
            val prefs = app.getSharedPreferences("sync", Context.MODE_PRIVATE)
            val me = prefs.getString("device", null) ?: UUID.randomUUID().toString().take(8).also { id -> prefs.edit { putString("device", id) } }
            val mine = "komanoki-sync-$me.json"
            var own: Uri? = null
            var others = 0
            val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val found = ArrayList<Pair<String, Uri>>()
            resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree)), columns, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) found += cursor.getString(1) to DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0))
            } ?: error("The folder is not available")
            found.forEach { (name, uri) ->
                if (name == mine) own = uri
                else if (name.startsWith("komanoki-sync-") && name.endsWith(".json")) {
                    val file = runCatching { json.decodeFromString(BackupFile.serializer(), resolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }) }.getOrNull() ?: return@forEach
                    others++
                    // Unchanged since we last looked: nothing to learn.
                    if (file.at > prefs.getLong("seen-$name", 0)) {
                        backup.apply(file, withSettings = false)
                        prefs.edit { putLong("seen-$name", file.at) }
                    }
                }
            }
            val target = own ?: DocumentsContract.createDocument(resolver, root, "application/json", mine) ?: error("Could not write to the folder")
            backup.write(resolver.openOutputStream(target, "wt") ?: error("Could not write to the folder"))
            settings.update { copy(syncedAt = System.currentTimeMillis()) }
            if (others == 0) "Synced. No other device has joined yet" else "In step with $others other ${if (others == 1) "device" else "devices"}"
        }
    }
}
