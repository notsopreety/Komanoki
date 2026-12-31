package app.komanoki.data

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
import kotlinx.coroutines.flow.Flow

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
) {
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
)

data class LibraryItem(@Embedded val manga: Manga, val unread: Int)

data class ReadingItem(
    @Embedded val manga: Manga,
    val chapterId: Long,
    val chapterName: String,
    val lastPage: Int,
    val pageCount: Int,
) {
    val progress: Float get() = if (pageCount > 0) ((lastPage + 1f) / pageCount).coerceIn(0f, 1f) else 0f
}

@Dao
interface MangaDao {
    @Query("SELECT * FROM manga WHERE id = :id")
    fun observe(id: Long): Flow<Manga?>

    @Query("SELECT * FROM manga WHERE id = :id")
    suspend fun get(id: Long): Manga?

    @Query(
        """SELECT m.*, (SELECT COUNT(*) FROM chapter c WHERE c.mangaId = m.id AND c.read = 0) AS unread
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

    /** Listing leftovers the user never opened again. */
    @Query("DELETE FROM manga WHERE inLibrary = 0 AND lastReadAt = 0 AND seenAt < :before")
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

    @Query("SELECT * FROM chapter WHERE mangaId = :mangaId AND position < :position ORDER BY position DESC LIMIT 1")
    suspend fun next(mangaId: Long, position: Int): Chapter?

    @Query("SELECT * FROM chapter WHERE mangaId = :mangaId AND position > :position ORDER BY position LIMIT 1")
    suspend fun previous(mangaId: Long, position: Int): Chapter?

    @Insert
    suspend fun insert(items: List<Chapter>)

    @Update
    suspend fun update(items: List<Chapter>)

    @Query("DELETE FROM chapter WHERE id IN (:ids)")
    suspend fun delete(ids: List<Long>)

    /** Merges a freshly fetched list, keeping reading progress. */
    @Transaction
    suspend fun sync(mangaId: Long, fetched: List<Chapter>) {
        val old = list(mangaId).associateBy { it.url }
        val merged = fetched.map { new ->
            val o = old[new.url] ?: return@map new
            new.copy(
                id = o.id, read = o.read, lastPage = o.lastPage,
                pageCount = o.pageCount, lastReadAt = o.lastReadAt,
            )
        }
        insert(merged.filter { it.id == 0L })
        update(merged.filter { it.id != 0L && it != old[it.url] })
        val keep = fetched.mapTo(HashSet()) { it.url }
        old.values.filter { it.url !in keep }.map { it.id }.chunked(500).forEach { delete(it) }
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
}

@Database(entities = [Manga::class, Chapter::class], version = 1)
abstract class Db : RoomDatabase() {
    abstract fun manga(): MangaDao
    abstract fun chapters(): ChapterDao
}
