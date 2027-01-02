package app.komanoki.data

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase
import app.komanoki.extension.Stores
import app.komanoki.source.Status
import app.komanoki.ui.components.Markdown
import eu.kanade.tachiyomi.source.model.rating
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

@Entity(
    tableName = "manga",
    indices = [Index("source", "url", unique = true), Index("inLibrary"), Index("lastReadAt")],
)
data class Manga(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: Long,
    val url: String,
    val title: String,
    val cover: String? = null,
    val author: String? = null,
    val description: String? = null,
    val genre: String? = null,
    val status: Int = 0,
    val rating: Double? = null,
    val inLibrary: Boolean = false,
    val addedAt: Long = 0,
    val lastReadAt: Long = 0,
    /** When details and chapters were last fetched; 0 if only seen in a listing. */
    val fetchedAt: Long = 0,
    val seenAt: Long = 0,
    /** Per-title reading mode; null follows the global setting. */
    val readerMode: String? = null,
    /** Seed colour extracted from the cover. */
    val seed: Int? = null,
    val publicUrl: String? = null,
    /** One per line. */
    val altTitles: String? = null,
    @ColumnInfo(defaultValue = "0") val adult: Boolean = false,
    /** The id the parser library gave this title. */
    @ColumnInfo(defaultValue = "0") val remoteId: Long = 0,
    /** The translation the user follows, for sources that carry several. */
    val branch: String? = null,
    /** Chapters found by the background check that the user has not looked at yet. */
    @ColumnInfo(defaultValue = "0") val newChapters: Int = 0,
    @ColumnInfo(defaultValue = "0") val novel: Boolean = false,
    /** The user's own words about it, as Markdown. */
    val notes: String? = null,
    /** Fields the user edited, comma separated. A refresh leaves them alone. */
    val locked: String? = null,
    /** Place among the user's favourites, from 1. 0 is none. */
    @ColumnInfo(defaultValue = "0") val favourite: Int = 0,
    /** When the next chapter is likely, judged by past gaps. */
    @ColumnInfo(defaultValue = "0") val nextAt: Long = 0,
    /** Scanlators whose chapters stay hidden, one per line. */
    val hiddenGroups: String? = null,
    /** The source's own names for the genres: one "key, tab, title" per line. */
    val genreKeys: String? = null,
    /** The user's own score, 1 to 10. 0 is none. */
    @ColumnInfo(defaultValue = "0") val myScore: Int = 0,
) {
    val state: Status get() = Status.entries.getOrElse(status) { Status.Unknown }

    val genres: List<String>
        get() = genre?.split(',', ';', '|')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct().orEmpty()
}

@Entity(
    tableName = "chapter",
    foreignKeys = [ForeignKey(Manga::class, ["id"], ["mangaId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("mangaId", "url", unique = true), Index("mangaId", "read"), Index("mangaId", "lastReadAt")],
)
data class Chapter(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mangaId: Long,
    val url: String,
    val name: String,
    val scanlator: String? = null,
    val uploadedAt: Long = 0,
    /** Position in the source's list: 0 is the newest chapter. */
    val position: Int,
    val read: Boolean = false,
    val lastPage: Int = 0,
    val pageCount: Int = 0,
    val lastReadAt: Long = 0,
    /** -1 when the name holds no number. */
    @ColumnInfo(defaultValue = "-1") val number: Float = -1f,
    @ColumnInfo(defaultValue = "0") val volume: Int = 0,
    val branch: String? = null,
    @ColumnInfo(defaultValue = "0") val downloaded: Boolean = false,
    @ColumnInfo(defaultValue = "0") val bookmarked: Boolean = false,
    /** When a refresh first saw it, for the updates feed. 0 for those that came with the title. */
    @ColumnInfo(defaultValue = "0", index = true) val foundAt: Long = 0,
)

/** A shelf in the library. Shelves may sit inside another one. */
@Entity(tableName = "category")
@Serializable
data class Category(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val position: Int,
    val parent: Long = 0,
    /** Left out when the whole library is checked for new chapters. */
    val skipUpdates: Boolean = false,
    val hidden: Boolean = false,
)

@Entity(
    tableName = "manga_category", primaryKeys = ["mangaId", "categoryId"], indices = [Index("categoryId")],
    foreignKeys = [
        ForeignKey(Manga::class, ["id"], ["mangaId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Category::class, ["id"], ["categoryId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class MangaCategory(val mangaId: Long, val categoryId: Long)

/** A title's entry on a tracking service. */
@Entity(
    tableName = "track", indices = [Index("mangaId", "service", unique = true)],
    foreignKeys = [ForeignKey(Manga::class, ["id"], ["mangaId"], onDelete = ForeignKey.CASCADE)],
)
data class Track(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mangaId: Long,
    val service: Int,
    val remoteId: Long,
    /** The list entry, where the service numbers those separately. */
    val entryId: Long? = null,
    val title: String,
    val url: String,
    val status: TrackStatus = TrackStatus.Reading,
    /** 0 to 100; 0 is unrated. */
    val score: Int = 0,
    val progress: Float = 0f,
    val total: Int = 0,
    val startedAt: Long = 0,
    val finishedAt: Long = 0,
    /** Changed here but not yet accepted by the service. */
    val pending: Boolean = false,
)

enum class TrackStatus(val label: String) {
    Reading("Reading"), Completed("Completed"), OnHold("On hold"), Dropped("Dropped"), Planned("Plan to read"), Rereading("Rereading")
}

/** A passage worth keeping, from a novel. */
@Entity(
    tableName = "quote", indices = [Index("mangaId")],
    foreignKeys = [ForeignKey(Manga::class, ["id"], ["mangaId"], onDelete = ForeignKey.CASCADE)],
)
data class Quote(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mangaId: Long,
    val chapterId: Long,
    val chapterName: String,
    val text: String,
    val at: Long,
)

/** One page the user wants to find again. */
@Entity(
    tableName = "page_mark", indices = [Index("chapterId", "page", unique = true), Index("mangaId")],
    foreignKeys = [
        ForeignKey(Manga::class, ["id"], ["mangaId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Chapter::class, ["id"], ["chapterId"], onDelete = ForeignKey.CASCADE),
    ],
)
data class PageMark(@PrimaryKey(autoGenerate = true) val id: Long = 0, val mangaId: Long, val chapterId: Long, val page: Int, val at: Long)

/** One sitting with one title. */
@Entity(tableName = "session", indices = [Index("startedAt"), Index("mangaId")])
data class Session(
    @PrimaryKey(autoGenerate = true) val id: Long = 0, val mangaId: Long, val startedAt: Long, val seconds: Int, val pages: Int,
    /** Read as one long strip. */
    val strip: Boolean,
)

/** A suggestion the user does not want to see again. */
@Entity(tableName = "dismissed")
@Serializable
data class Dismissed(@PrimaryKey val name: String, val title: String, val genres: String, val at: Long)

/** How well a source has been answering on this device. Old answers fade. */
@Entity(tableName = "health")
data class Health(@PrimaryKey val source: Long, val good: Float, val bad: Float, val millis: Int, val at: Long) {
    /** 0 to 1, or null while there is too little to go by. */
    val score: Float? get() = if (good + bad < 3f) null else good / (good + bad)
}

/** A picture that is skipped wherever it turns up in a source, such as a credits page. [print] is its fingerprint. */
@Entity(tableName = "hidden_page", primaryKeys = ["source", "print"])
data class HiddenPage(val source: Long, val print: Long, val at: Long)

data class CategoryCount(@Embedded val category: Category, val titles: Int)
data class UpdateItem(@Embedded val chapter: Chapter, @Embedded(prefix = "m_") val manga: Manga)
data class SourceCount(val source: Long, val titles: Int)

enum class DownloadState { Queued, Running, Failed }

/** One chapter waiting to be saved. The row goes away once the chapter is complete. */
@Entity(
    tableName = "download",
    foreignKeys = [ForeignKey(Chapter::class, ["id"], ["chapterId"], onDelete = ForeignKey.CASCADE)],
)
data class Download(
    @PrimaryKey val chapterId: Long,
    val state: DownloadState = DownloadState.Queued,
    val done: Int = 0,
    val total: Int = 0,
    val error: String? = null,
    val addedAt: Long,
)

/** What AniList knows about a title, kept as JSON. An empty [json] means it was looked up and not found. */
@Entity(
    tableName = "insight",
    foreignKeys = [ForeignKey(Manga::class, ["id"], ["mangaId"], onDelete = ForeignKey.CASCADE)],
)
data class InsightRow(@PrimaryKey val mangaId: Long, val json: String, val fetchedAt: Long)

/** Reading totals for one day, counted from the epoch. */
@Entity(tableName = "reading_day")
@Serializable
data class ReadingDay(@PrimaryKey val day: Long, val pages: Int, val seconds: Int)

data class DownloadItem(
    @Embedded val download: Download,
    val chapterName: String,
    @Embedded(prefix = "m_") val manga: Manga,
)

/** A title with saved chapters. */
data class SavedTitle(@Embedded val manga: Manga, val chapters: Int)

data class LibraryItem(@Embedded val manga: Manga, val unread: Int, val saved: Int, val newestAt: Long, val total: Int)

data class ReadingItem(
    @Embedded val manga: Manga,
    val chapterId: Long,
    val chapterName: String,
    val lastPage: Int,
    val pageCount: Int,
) {
    val progress: Float get() = if (pageCount > 0) ((lastPage + 1f) / pageCount).coerceIn(0f, 1f) else 0f
}

private const val MANGA_COLUMNS = "m.id AS m_id, m.source AS m_source, m.url AS m_url, m.title AS m_title, m.cover AS m_cover, m.author AS m_author, m.description AS m_description, m.genre AS m_genre, m.status AS m_status, m.rating AS m_rating, m.inLibrary AS m_inLibrary, m.addedAt AS m_addedAt, m.lastReadAt AS m_lastReadAt, m.fetchedAt AS m_fetchedAt, m.seenAt AS m_seenAt, m.readerMode AS m_readerMode, m.seed AS m_seed, m.publicUrl AS m_publicUrl, m.altTitles AS m_altTitles, m.adult AS m_adult, m.remoteId AS m_remoteId, m.branch AS m_branch, m.newChapters AS m_newChapters, m.novel AS m_novel, m.notes AS m_notes, m.locked AS m_locked, m.favourite AS m_favourite, m.nextAt AS m_nextAt, m.hiddenGroups AS m_hiddenGroups, m.genreKeys AS m_genreKeys, m.myScore AS m_myScore"

@Dao
interface MangaDao {
    @Query("SELECT * FROM manga WHERE id = :id")
    fun observe(id: Long): Flow<Manga?>

    @Query("SELECT * FROM manga WHERE id = :id")
    suspend fun get(id: Long): Manga?

    @Query(
        """SELECT m.*, (SELECT COUNT(*) FROM chapter c WHERE c.mangaId = m.id AND c.read = 0 AND c.branch IS COALESCE(m.branch, c.branch)) AS unread,
        (SELECT COUNT(*) FROM chapter c WHERE c.mangaId = m.id AND c.downloaded = 1) AS saved,
        COALESCE((SELECT MAX(uploadedAt) FROM chapter c WHERE c.mangaId = m.id), 0) AS newestAt,
        (SELECT COUNT(*) FROM chapter c WHERE c.mangaId = m.id) AS total
        FROM manga m WHERE m.inLibrary = 1 ORDER BY MAX(m.lastReadAt, m.addedAt) DESC""",
    )
    fun library(): Flow<List<LibraryItem>>

    @Query("SELECT * FROM manga WHERE inLibrary = 1")
    suspend fun libraryOnce(): List<Manga>

    @Query(
        """SELECT m.*, c.id AS chapterId, c.name AS chapterName, c.lastPage AS lastPage, c.pageCount AS pageCount
        FROM manga m JOIN chapter c ON c.id =
            (SELECT id FROM chapter WHERE mangaId = m.id AND lastReadAt > 0 ORDER BY lastReadAt DESC LIMIT 1)
        WHERE m.lastReadAt > 0 ORDER BY m.lastReadAt DESC LIMIT :limit""",
    )
    fun reading(limit: Int): Flow<List<ReadingItem>>

    @Query("SELECT * FROM manga WHERE id IN (SELECT mangaId FROM track)")
    fun tracked(): Flow<List<Manga>>

    @Query("SELECT * FROM manga WHERE inLibrary = 0 AND lastReadAt > :since")
    suspend fun readLately(since: Long): List<Manga>

    @Query("SELECT * FROM manga WHERE inLibrary = 1 OR lastReadAt > 0")
    suspend fun worthKeeping(): List<Manga>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(items: List<Manga>): List<Long>

    @Query("SELECT * FROM manga WHERE source = :source AND url IN (:urls)")
    suspend fun byUrls(source: Long, urls: List<String>): List<Manga>

    /** Stores listing results and returns the matching rows in listing order. */
    @Transaction
    suspend fun upsertListing(source: Long, items: List<Manga>): List<Manga> {
        insertIgnore(items)
        val rows = byUrls(source, items.map { it.url }).associateBy { it.url }
        return items.mapNotNull { rows[it.url] }
    }

    @Update
    suspend fun update(manga: Manga)

    @Query("SELECT * FROM manga WHERE RTRIM(publicUrl, '/') = :url ORDER BY inLibrary DESC LIMIT 1")
    suspend fun byPublicUrl(url: String): Manga?

    /** Titles seen before whose name has [text] in it, known ones first. */
    @Query("SELECT title FROM manga WHERE novel = :novel AND (adult = 0 OR :adult) AND title LIKE '%' || :text || '%' GROUP BY title ORDER BY MAX(inLibrary) DESC, MAX(lastReadAt) DESC, LENGTH(title) LIMIT 8")
    suspend fun suggest(text: String, novel: Boolean, adult: Boolean): List<String>

    @Query("SELECT DISTINCT author FROM manga WHERE (adult = 0 OR :adult) AND author LIKE '%' || :text || '%' ORDER BY LENGTH(author) LIMIT 8")
    suspend fun suggestAuthors(text: String, adult: Boolean): List<String>

    @Query("UPDATE manga SET inLibrary = :value, addedAt = :now WHERE id = :id")
    suspend fun setInLibrary(id: Long, value: Boolean, now: Long)

    @Query("UPDATE manga SET readerMode = :mode WHERE id = :id")
    suspend fun setReaderMode(id: Long, mode: String?)

    @Query("UPDATE manga SET seed = :seed WHERE id = :id")
    suspend fun setSeed(id: Long, seed: Int)

    @Query("UPDATE manga SET lastReadAt = :now WHERE id = :id")
    suspend fun touch(id: Long, now: Long)

    @Query("UPDATE manga SET lastReadAt = 0 WHERE id = :id")
    suspend fun forget(id: Long)

    @Query("UPDATE manga SET lastReadAt = 0")
    suspend fun forgetAll()

    @Query("UPDATE manga SET branch = :branch WHERE id = :id")
    suspend fun setBranch(id: Long, branch: String?)

    @Query("UPDATE manga SET newChapters = newChapters + :count WHERE id = :id")
    suspend fun addNew(id: Long, count: Int)

    @Query("UPDATE manga SET newChapters = 0 WHERE id = :id AND newChapters > 0")
    suspend fun clearNew(id: Long)

    @Query("SELECT * FROM insight WHERE mangaId = :id")
    fun observeInsight(id: Long): Flow<InsightRow?>

    @Query("SELECT * FROM insight WHERE mangaId = :id")
    suspend fun insight(id: Long): InsightRow?

    @Upsert
    suspend fun putInsight(row: InsightRow)

    @Query("SELECT i.* FROM insight i JOIN manga m ON m.id = i.mangaId WHERE i.json != '' AND (m.inLibrary = 1 OR m.lastReadAt > 0) ORDER BY m.lastReadAt DESC LIMIT 60")
    fun insights(): Flow<List<InsightRow>>

    @Query("UPDATE manga SET notes = :notes WHERE id = :id")
    suspend fun setNotes(id: Long, notes: String?)

    @Query("UPDATE manga SET hiddenGroups = :groups WHERE id = :id")
    suspend fun setHiddenGroups(id: Long, groups: String?)

    @Query("UPDATE manga SET nextAt = :at WHERE id = :id")
    suspend fun setNext(id: Long, at: Long)

    @Query("UPDATE manga SET favourite = :rank WHERE id = :id")
    suspend fun setFavourite(id: Long, rank: Int)

    @Query("SELECT * FROM manga WHERE favourite > 0 ORDER BY favourite")
    fun favourites(): Flow<List<Manga>>

    @Query("SELECT * FROM manga WHERE inLibrary = 1 AND nextAt > 0 ORDER BY nextAt")
    fun upcoming(): Flow<List<Manga>>

    @Query("SELECT source, COUNT(*) AS titles FROM manga WHERE inLibrary = 1 GROUP BY source")
    fun sourceCounts(): Flow<List<SourceCount>>

    @Query("SELECT * FROM manga WHERE inLibrary = 1 AND source = :source ORDER BY title")
    fun ofSource(source: Long): Flow<List<Manga>>

    /** Listing leftovers the user never opened again. */
    @Query("DELETE FROM manga WHERE inLibrary = 0 AND lastReadAt = 0 AND seenAt < :before AND NOT EXISTS (SELECT 1 FROM chapter c WHERE c.mangaId = manga.id AND c.downloaded = 1)")
    suspend fun prune(before: Long)
}

@Dao
interface ChapterDao {
    @Query("SELECT * FROM chapter WHERE mangaId = :mangaId ORDER BY position")
    fun observe(mangaId: Long): Flow<List<Chapter>>

    @Query("SELECT * FROM chapter WHERE mangaId = :mangaId ORDER BY position")
    suspend fun list(mangaId: Long): List<Chapter>

    @Query("SELECT * FROM chapter WHERE id = :id")
    suspend fun get(id: Long): Chapter?

    /** The next chapter of the same translation. Other groups' copies of the same number are skipped. */
    @Query(
        """SELECT * FROM chapter WHERE mangaId = :mangaId AND position < :position AND branch IS :branch
        AND (:number < 0 OR number < 0 OR number > :number) ORDER BY position DESC LIMIT 1""",
    )
    suspend fun next(mangaId: Long, position: Int, branch: String?, number: Float): Chapter?

    @Query(
        """SELECT * FROM chapter WHERE mangaId = :mangaId AND position > :position AND branch IS :branch
        AND (:number < 0 OR number < 0 OR number < :number) ORDER BY position LIMIT 1""",
    )
    suspend fun previous(mangaId: Long, position: Int, branch: String?, number: Float): Chapter?

    @Query("UPDATE chapter SET downloaded = :value WHERE id = :id")
    suspend fun setDownloaded(id: Long, value: Boolean)

    @Query("SELECT id FROM chapter WHERE downloaded = 1")
    suspend fun downloadedIds(): List<Long>

    @Query("SELECT COUNT(*) FROM chapter WHERE read = 1")
    fun readCount(): Flow<Int>

    @Insert
    suspend fun insert(items: List<Chapter>)

    @Update
    suspend fun update(items: List<Chapter>)

    @Query("DELETE FROM chapter WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    /** Merges a freshly fetched list, keeping reading progress. */
    @Transaction
    suspend fun sync(mangaId: Long, fetched: List<Chapter>): Int {
        val old = list(mangaId).associateBy { it.url }
        val merged = fetched.map { new ->
            val o = old[new.url] ?: return@map new
            new.copy(
                id = o.id, read = o.read, lastPage = o.lastPage,
                pageCount = o.pageCount, lastReadAt = o.lastReadAt, downloaded = o.downloaded, bookmarked = o.bookmarked, foundAt = o.foundAt,
            )
        }
        val fresh = merged.filter { it.id == 0L }
        // What came with the title is not news; what appears later is.
        val now = System.currentTimeMillis()
        insert(if (old.isEmpty()) fresh else fresh.map { it.copy(foundAt = now) })
        update(merged.filter { it.id != 0L && it != old[it.url] })
        val keep = fetched.mapTo(HashSet()) { it.url }
        // Chapters saved on the device outlive their removal from the site.
        val (saved, gone) = old.values.filter { it.url !in keep }.partition { it.downloaded }
        gone.map { it.id }.chunked(500).forEach { delete(it) }
        update(saved.mapIndexed { i, c -> c.copy(position = fetched.size + i) })
        return if (old.isEmpty()) 0 else fresh.size
    }

    @Query(
        """UPDATE chapter SET lastPage = :page, pageCount = :count, lastReadAt = :now,
        read = (read OR :finished) WHERE id = :id""",
    )
    suspend fun saveProgress(id: Long, page: Int, count: Int, finished: Boolean, now: Long)

    @Query("UPDATE chapter SET read = :read, lastPage = 0 WHERE id = :id")
    suspend fun setRead(id: Long, read: Boolean)

    /** Marks this chapter and everything older. */
    @Query("UPDATE chapter SET read = 1 WHERE mangaId = :mangaId AND position >= :position")
    suspend fun markReadUpTo(mangaId: Long, position: Int)

    @Query("UPDATE chapter SET bookmarked = :value WHERE id IN (:ids)")
    suspend fun setBookmarked(ids: List<Long>, value: Boolean)

    @Query("UPDATE chapter SET read = :read, lastPage = 0 WHERE id IN (:ids)")
    suspend fun setReadAll(ids: List<Long>, read: Boolean)

    @Query(
        """SELECT c.*, $MANGA_COLUMNS FROM chapter c JOIN manga m ON m.id = c.mangaId
        WHERE (m.inLibrary = 1 OR m.newChapters > 0) AND c.foundAt > 0 ORDER BY c.foundAt DESC, c.position LIMIT :limit""",
    )
    fun updates(limit: Int): Flow<List<UpdateItem>>

    @Query("UPDATE chapter SET foundAt = 0 WHERE foundAt > 0")
    suspend fun clearUpdates()

    @Query("UPDATE chapter SET read = 1 WHERE mangaId = :mangaId AND url IN (:urls)")
    suspend fun markReadByUrl(mangaId: Long, urls: List<String>)
}

@Dao
interface DownloadDao {
    @Query(
        """SELECT d.*, c.name AS chapterName, $MANGA_COLUMNS
        FROM download d JOIN chapter c ON c.id = d.chapterId JOIN manga m ON m.id = c.mangaId ORDER BY d.addedAt, c.position DESC""",
    )
    fun queue(): Flow<List<DownloadItem>>

    @Query("SELECT d.* FROM download d JOIN chapter c ON c.id = d.chapterId WHERE c.mangaId = :mangaId")
    fun of(mangaId: Long): Flow<List<Download>>

    @Query("SELECT d.* FROM download d JOIN chapter c ON c.id = d.chapterId WHERE d.state != 'Failed' ORDER BY d.addedAt, c.position DESC LIMIT 1")
    suspend fun next(): Download?

    @Query("SELECT COUNT(*) FROM download WHERE state != 'Failed'")
    suspend fun waiting(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(items: List<Download>)

    @Query("UPDATE download SET state = :state, done = :done, total = :total, error = :error WHERE chapterId = :id")
    suspend fun update(id: Long, state: DownloadState, done: Int, total: Int, error: String? = null)

    @Query("UPDATE download SET state = 'Queued', error = NULL WHERE state != 'Queued'")
    suspend fun requeue()

    @Query("DELETE FROM download WHERE chapterId IN (:ids)")
    suspend fun remove(ids: List<Long>)

    @Query("DELETE FROM download")
    suspend fun clear()

    @Query(
        """SELECT m.*, COUNT(*) AS chapters FROM manga m JOIN chapter c ON c.mangaId = m.id
        WHERE c.downloaded = 1 GROUP BY m.id ORDER BY m.title""",
    )
    fun saved(): Flow<List<SavedTitle>>

    /** Saved chapters that were finished and are not kept on purpose. */
    @Query("SELECT * FROM chapter WHERE downloaded = 1 AND read = 1 AND bookmarked = 0")
    suspend fun finished(): List<Chapter>
}

@Dao
interface StatsDao {
    @Query("SELECT * FROM reading_day ORDER BY day DESC")
    fun days(): Flow<List<ReadingDay>>

    @Query(
        """INSERT INTO reading_day (day, pages, seconds) VALUES (:day, :pages, :seconds)
        ON CONFLICT(day) DO UPDATE SET pages = pages + excluded.pages, seconds = seconds + excluded.seconds""",
    )
    suspend fun add(day: Long, pages: Int, seconds: Int)
}

/** Version 1 stored the status numbers of one parser family. Titles are also fetched again, for the new fields. */
class From1 : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) = db.execSQL(
        """UPDATE manga SET fetchedAt = 0, status =
        CASE status WHEN 1 THEN 1 WHEN 2 THEN 2 WHEN 4 THEN 2 WHEN 5 THEN 4 WHEN 6 THEN 3 ELSE 0 END""",
    )
}

@Database(
    entities = [Manga::class, Chapter::class, Download::class, InsightRow::class, ReadingDay::class,
        Category::class, MangaCategory::class, Track::class, Quote::class,
        PageMark::class, Session::class, Dismissed::class, Health::class, HiddenPage::class],
    version = 4,
    autoMigrations = [AutoMigration(1, 2, From1::class), AutoMigration(2, 3), AutoMigration(3, 4)],
)
abstract class Db : RoomDatabase() {
    abstract fun manga(): MangaDao
    abstract fun chapters(): ChapterDao
    abstract fun downloads(): DownloadDao
    abstract fun stats(): StatsDao
    abstract fun categories(): CategoryDao
    abstract fun tracks(): TrackDao
    abstract fun quotes(): QuoteDao
    abstract fun marks(): MarkDao
    abstract fun taste(): TasteDao
    abstract fun health(): HealthDao
}

@Dao
interface CategoryDao {
    @Query("SELECT c.*, (SELECT COUNT(*) FROM manga_category x JOIN manga m ON m.id = x.mangaId WHERE x.categoryId = c.id AND m.inLibrary = 1) AS titles FROM category c ORDER BY position")
    fun observe(): Flow<List<CategoryCount>>

    @Query("SELECT * FROM category ORDER BY position")
    suspend fun all(): List<Category>

    @Query("SELECT * FROM manga_category")
    fun links(): Flow<List<MangaCategory>>

    @Query("SELECT categoryId FROM manga_category WHERE mangaId = :mangaId")
    suspend fun of(mangaId: Long): List<Long>

    @Insert
    suspend fun insert(category: Category): Long

    @Update
    suspend fun update(categories: List<Category>)

    @Query("DELETE FROM category WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE category SET parent = 0 WHERE parent = :id")
    suspend fun orphan(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun link(links: List<MangaCategory>)

    @Query("DELETE FROM manga_category WHERE mangaId = :mangaId")
    suspend fun unlink(mangaId: Long)

    @Query("DELETE FROM manga_category WHERE mangaId = :mangaId AND categoryId = :categoryId")
    suspend fun unlink(mangaId: Long, categoryId: Long)

    @Transaction
    suspend fun set(mangaId: Long, categoryIds: Collection<Long>) {
        unlink(mangaId)
        link(categoryIds.map { MangaCategory(mangaId, it) })
    }
}

@Dao
interface TrackDao {
    @Query("SELECT * FROM track WHERE mangaId = :mangaId ORDER BY service")
    fun observe(mangaId: Long): Flow<List<Track>>

    @Query("SELECT * FROM track WHERE mangaId = :mangaId")
    suspend fun of(mangaId: Long): List<Track>

    @Query("SELECT * FROM track")
    fun all(): Flow<List<Track>>

    @Query("SELECT * FROM track")
    suspend fun everything(): List<Track>

    @Query("SELECT * FROM track WHERE pending = 1")
    suspend fun pending(): List<Track>

    @Upsert
    suspend fun put(track: Track)

    @Query("DELETE FROM track WHERE mangaId = :mangaId AND service = :service")
    suspend fun delete(mangaId: Long, service: Int)
}

@Dao
interface QuoteDao {
    @Query("SELECT * FROM quote WHERE mangaId = :mangaId ORDER BY at DESC")
    fun of(mangaId: Long): Flow<List<Quote>>

    @Query("SELECT * FROM quote WHERE mangaId = :mangaId")
    suspend fun list(mangaId: Long): List<Quote>

    @Insert
    suspend fun add(quote: Quote)

    @Query("DELETE FROM quote WHERE id = :id")
    suspend fun delete(id: Long)
}

data class MarkItem(@Embedded val mark: PageMark, val chapterName: String, val pageCount: Int, @Embedded(prefix = "m_") val manga: Manga)

@Dao
interface MarkDao {
    @Query("SELECT p.*, c.name AS chapterName, c.pageCount AS pageCount, $MANGA_COLUMNS FROM page_mark p JOIN chapter c ON c.id = p.chapterId JOIN manga m ON m.id = p.mangaId ORDER BY p.at DESC")
    fun all(): Flow<List<MarkItem>>

    @Query("SELECT p.*, c.name AS chapterName, c.pageCount AS pageCount, $MANGA_COLUMNS FROM page_mark p JOIN chapter c ON c.id = p.chapterId JOIN manga m ON m.id = p.mangaId WHERE p.mangaId = :mangaId ORDER BY c.position DESC, p.page")
    fun of(mangaId: Long): Flow<List<MarkItem>>

    @Query("SELECT page FROM page_mark WHERE chapterId = :chapterId")
    fun pages(chapterId: Long): Flow<List<Int>>

    @Query("SELECT * FROM page_mark WHERE mangaId = :mangaId")
    suspend fun list(mangaId: Long): List<PageMark>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(mark: PageMark)

    @Query("DELETE FROM page_mark WHERE chapterId = :chapterId AND page = :page")
    suspend fun remove(chapterId: Long, page: Int)

    @Query("SELECT * FROM hidden_page WHERE source = :source")
    fun hidden(source: Long): Flow<List<HiddenPage>>

    @Query("SELECT COUNT(*) FROM hidden_page")
    fun hiddenCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun hide(page: HiddenPage)

    @Query("DELETE FROM hidden_page WHERE source = :source")
    suspend fun unhide(source: Long)

    @Query("DELETE FROM hidden_page WHERE source = :source AND print IN (:prints)")
    suspend fun unhide(source: Long, prints: List<Long>)

    @Query("DELETE FROM hidden_page")
    suspend fun unhideAll()
}

@Dao
interface TasteDao {
    @Insert
    suspend fun add(session: Session)

    @Query("SELECT * FROM session WHERE startedAt >= :from AND startedAt < :until ORDER BY startedAt")
    suspend fun sessions(from: Long, until: Long): List<Session>

    @Query("SELECT * FROM session WHERE mangaId = :mangaId")
    suspend fun of(mangaId: Long): List<Session>

    @Query("SELECT MIN(startedAt) FROM session")
    suspend fun first(): Long?

    @Query("SELECT COALESCE(SUM(seconds), 0) FROM session WHERE mangaId = :mangaId")
    fun seconds(mangaId: Long): Flow<Int>

    /** Seconds a page has taken lately, over enough pages to mean something. */
    @Query("SELECT CASE WHEN SUM(pages) >= 20 THEN CAST(SUM(seconds) AS REAL) / SUM(pages) END FROM (SELECT seconds, pages FROM session WHERE pages > 0 ORDER BY startedAt DESC LIMIT 60)")
    fun pace(): Flow<Float?>

    @Query("SELECT * FROM dismissed ORDER BY at DESC")
    fun dismissed(): Flow<List<Dismissed>>

    @Upsert
    suspend fun dismiss(item: Dismissed)

    @Query("DELETE FROM dismissed WHERE name = :name")
    suspend fun forgive(name: String)

    @Query("UPDATE manga SET myScore = :score WHERE id = :id")
    suspend fun score(id: Long, score: Int)
}

@Dao
interface HealthDao {
    @Query("SELECT * FROM health")
    fun all(): Flow<List<Health>>

    @Query("SELECT * FROM health WHERE source = :source")
    suspend fun get(source: Long): Health?

    @Upsert
    suspend fun put(row: Health)

    @Transaction
    suspend fun report(source: Long, ok: Boolean, millis: Int) {
        val old = get(source) ?: Health(source, 0f, 0f, millis, 0)
        put(Health(source, old.good * 0.95f + if (ok) 1 else 0, old.bad * 0.95f + if (ok) 0 else 1, if (ok) (old.millis * 3 + millis) / 4 else old.millis, System.currentTimeMillis()))
    }

    @Query("DELETE FROM health")
    suspend fun clear()
}
