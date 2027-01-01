package app.komanoki.data

import android.content.SharedPreferences
import androidx.core.content.edit
import app.komanoki.source.Catalogs
import app.komanoki.source.Status
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.network.awaitSuccess
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** The records of Kotatsu and its relatives, as their backups and their sync server write them. */
object KotatsuFormat {
    @Serializable
    class Tag(@SerialName("id") val id: Long = 0, @SerialName("tag_id") val tagId: Long = 0, val title: String = "", val key: String = "", val source: String = "", val pinned: Boolean = false)

    @Serializable
    class Title(
        // Backups say "id", the server says "manga_id".
        @SerialName("id") val id: Long = 0, @SerialName("manga_id") val mangaId: Long = 0, val title: String = "", @SerialName("alt_title") val alt: String? = null, val url: String = "",
        @SerialName("public_url") val publicUrl: String = "", val rating: Float = -1f, val nsfw: Boolean = false, @SerialName("content_rating") val contentRating: String? = null,
        @SerialName("cover_url") val cover: String = "", @SerialName("large_cover_url") val largeCover: String? = null, val state: String? = null, val author: String? = null, val source: String = "", val tags: List<Tag> = emptyList(),
    )

    @Serializable
    class Place(
        @SerialName("manga_id") val mangaId: Long = 0, @SerialName("created_at") val createdAt: Long = 0, @SerialName("updated_at") val updatedAt: Long = 0, @SerialName("chapter_id") val chapterId: Long = 0,
        val page: Int = 0, val scroll: Float = 0f, val percent: Float = -1f, @SerialName("deleted_at") val deletedAt: Long = 0, val chapters: Int = 0, val manga: Title? = null,
    )

    @Serializable
    class Shelf(
        @SerialName("category_id") val id: Int = 0, @SerialName("created_at") val createdAt: Long = 0, @SerialName("sort_key") val sortKey: Int = 0, val title: String = "", val order: String = "NEWEST",
        val track: Boolean = true, @SerialName("show_in_lib") val visible: Boolean = true, @SerialName("deleted_at") val deletedAt: Long = 0,
    )

    @Serializable
    class Favourite(
        @SerialName("manga_id") val mangaId: Long = 0, val manga: Title? = null, @SerialName("category_id") val shelf: Int = 0, @SerialName("sort_key") val sortKey: Int = 0, val pinned: Boolean = false,
        @SerialName("created_at") val createdAt: Long = 0, @SerialName("deleted_at") val deletedAt: Long = 0,
    )

    @Serializable
    class Scrobble(val scrobbler: Int = 0, @SerialName("manga_id") val mangaId: Long = 0, @SerialName("target_id") val target: Long = 0, val status: String? = null, val chapter: Int = 0, val rating: Float = 0f)

    @Serializable
    class Packet(val history: List<Place>? = null, val categories: List<Shelf>? = null, val favourites: List<Favourite>? = null, val timestamp: Long = 0)

    /** Their number for a title or chapter: made from the source's name and the address. */
    fun uid(source: String, url: String): Long {
        var h = 1125899906842597L
        source.forEach { h = 31 * h + it.code }
        url.forEach { h = 31 * h + it.code }
        return h
    }

    val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false; encodeDefaults = true }

    class Contents(val history: List<Place>, val shelves: List<Shelf>, val favourites: List<Favourite>, val scrobbles: List<Scrobble>)

    /** Null when the archive is something else. */
    fun read(zip: ByteArray): Contents? {
        val parts = HashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(zip)).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val name = e.name.replace('\\', '/').substringAfterLast('/').removeSuffix(".json").lowercase()
                if (!e.isDirectory && name in setOf("history", "categories", "favourites", "scrobbling", "index")) parts[name] = z.readBytes().decodeToString()
            }
        }
        if ("history" !in parts && "favourites" !in parts) return null
        fun <T> list(name: String, s: kotlinx.serialization.KSerializer<T>) = parts[name]?.takeIf { it.isNotBlank() }?.let { json.decodeFromString(ListSerializer(s), it) }.orEmpty()
        return Contents(list("history", Place.serializer()), list("categories", Shelf.serializer()), list("favourites", Favourite.serializer()), list("scrobbling", Scrobble.serializer()))
    }
}

/** Where someone was in a title, known before its chapters are. */
@Serializable
data class Waiting(val chapter: Long, val page: Int, val percent: Float, val at: Long)

/** Brings titles over from Kotatsu, by file or through a sync server of one's own. */
class Kotatsu(
    private val db: Db, private val catalogs: Catalogs, private val settings: Settings, private val prefs: SharedPreferences, private val secrets: SharedPreferences, private val http: () -> OkHttpClient,
) {
    private val lock = Mutex()
    private val waitingType = MapSerializer(String.serializer(), Waiting.serializer())

    private fun waiting(): Map<String, Waiting> = prefs.getString("waiting", null)?.let { runCatching { KotatsuFormat.json.decodeFromString(waitingType, it) }.getOrNull() }.orEmpty()
    private fun keep(map: Map<String, Waiting>) = prefs.edit { putString("waiting", KotatsuFormat.json.encodeToString(waitingType, map)) }

    suspend fun import(c: KotatsuFormat.Contents): Int = withContext(Dispatchers.IO) { take(c.shelves, c.favourites, c.history, c.scrobbles) }

    private suspend fun take(shelves: List<KotatsuFormat.Shelf>, favourites: List<KotatsuFormat.Favourite>, history: List<KotatsuFormat.Place>, scrobbles: List<KotatsuFormat.Scrobble>): Int {
        val shelf = HashMap<Int, Long>()
        shelves.filter { it.deletedAt == 0L }.sortedBy { it.sortKey }.forEach { s ->
            val here = db.categories().all()
            shelf[s.id] = here.firstOrNull { it.name.equals(s.title, true) }?.id ?: db.categories().insert(Category(name = s.title, position = here.size))
        }
        val rows = HashMap<Long, Manga>()
        suspend fun row(t: KotatsuFormat.Title?, id: Long): Manga? {
            rows[id]?.let { return it }
            if (t == null || t.url.isEmpty() || !catalogs.knows(t.source)) return null
            val source = catalogs.idOf(t.source)
            val status = when (t.state) { "ONGOING" -> Status.Ongoing; "FINISHED" -> Status.Completed; "ABANDONED" -> Status.Cancelled; "PAUSED" -> Status.Hiatus; else -> Status.Unknown }
            return db.manga().upsertListing(
                source, listOf(
                    Manga(
                        source = source, url = t.url, title = t.title, cover = t.largeCover ?: t.cover.ifEmpty { null }, author = t.author, publicUrl = t.publicUrl.ifEmpty { null }, altTitles = t.alt,
                        adult = t.nsfw || t.contentRating == "ADULT", genre = t.tags.joinToString(", ") { it.title }.ifEmpty { null }, status = status.ordinal, rating = t.rating.takeIf { it > 0 }?.let { it * 10.0 },
                        novel = catalogs.info(source)?.novel == true,
                    ),
                ),
            ).first().also { rows[id] = it }
        }
        favourites.filter { it.deletedAt == 0L }.forEach { f ->
            val m = row(f.manga, f.mangaId) ?: return@forEach
            if (db.manga().get(m.id)?.inLibrary != true) db.manga().setInLibrary(m.id, true, f.createdAt)
            shelf[f.shelf]?.let { db.categories().link(listOf(MangaCategory(m.id, it))) }
        }
        val places = HashMap(waiting())
        history.filter { it.deletedAt == 0L }.forEach { h ->
            val m = row(h.manga, h.mangaId) ?: return@forEach
            val now = db.manga().get(m.id) ?: return@forEach
            if (h.updatedAt <= now.lastReadAt) return@forEach
            db.manga().touch(m.id, h.updatedAt)
            val place = Waiting(h.chapterId, h.page, h.percent, h.updatedAt)
            if (!settle(m, place)) places["${m.source}|${m.url}"] = place
        }
        keep(places)
        val services = mapOf(1 to 6, 2 to 1, 3 to 2, 4 to 3, 5 to 9, 6 to 7, 7 to 8)
        scrobbles.forEach { s ->
            val m = rows[s.mangaId] ?: return@forEach
            val service = services[s.scrobbler] ?: return@forEach
            if (db.tracks().of(m.id).any { it.service == service }) return@forEach
            db.tracks().put(Track(mangaId = m.id, service = service, remoteId = s.target, title = m.title, url = "", status = if (s.chapter > 0) TrackStatus.Reading else TrackStatus.Planned, score = (s.rating * 100).toInt(), progress = s.chapter.toFloat()))
        }
        return rows.size
    }

    /** Called when a title's chapters arrive, to put the reader back where they were. */
    suspend fun arrived(id: Long) {
        val m = db.manga().get(id) ?: return
        val all = waiting()
        val place = all["${m.source}|${m.url}"] ?: return
        if (settle(m, place)) keep(all - "${m.source}|${m.url}")
    }

    private suspend fun settle(m: Manga, w: Waiting): Boolean {
        val list = db.chapters().list(m.id)
        if (list.isEmpty()) return false
        val name = catalogs.parserName(m.source) ?: return true
        val exact = list.firstOrNull { KotatsuFormat.uid(name, it.url) == w.chapter }
        // Some sources number chapters in their own way; then the share of the title read says enough.
        val branch = list.groupBy { it.branch }.maxBy { it.value.size }.value.sortedByDescending { it.position }
        val at = exact ?: if (w.percent in 0f..1f) branch[(w.percent * branch.size).toInt().coerceAtMost(branch.lastIndex)] else return true
        val before = list.filter { it.branch == at.branch && it.position > at.position && !it.read }.map { it.id }
        before.chunked(500).forEach { db.chapters().setReadAll(it, true) }
        if (at.lastReadAt < w.at) db.chapters().saveProgress(at.id, if (exact != null) w.page else 0, at.pageCount, w.percent >= 0.999f, w.at)
        return true
    }

    // The sync server. Its rules follow Kotatsu-Redo (GPL-3.0).

    val account: String get() = secrets.getString("kotatsu_user", "").orEmpty()
    val server: String get() = secrets.getString("kotatsu_server", "").orEmpty()

    suspend fun signIn(server: String, email: String, password: String) {
        val base = server.trim().trimEnd('/').let { if ("://" in it) it else "https://$it" }
        secrets.edit { putString("kotatsu_server", base) }
        secrets.edit { putString("kotatsu_token", token(base, email.trim(), password)); putString("kotatsu_user", email.trim()); putString("kotatsu_password", password) }
    }

    fun signOut() = secrets.edit { listOf("kotatsu_server", "kotatsu_token", "kotatsu_user", "kotatsu_password").forEach(::remove) }

    private suspend fun token(base: String, email: String, password: String): String {
        val body = buildJsonObject { put("email", email); put("password", password) }.toString().toRequestBody(Json_)
        val answer = withContext(Dispatchers.IO) { http().newCall(Request.Builder().url("$base/auth").post(body).build()).awaitSuccess().use { it.body.string() } }
        return Json.parseToJsonElement(answer).jsonObject["token"]?.jsonPrimitive?.content ?: error("The server did not accept that")
    }

    private suspend fun post(table: String, packet: KotatsuFormat.Packet): KotatsuFormat.Packet? {
        suspend fun once(): KotatsuFormat.Packet? = withContext(Dispatchers.IO) {
            val request = Request.Builder().url("$server/resource/$table").header("Authorization", "Bearer ${secrets.getString("kotatsu_token", "")}")
                .post(KotatsuFormat.json.encodeToString(KotatsuFormat.Packet.serializer(), packet).toRequestBody(Json_)).build()
            // Nothing newer there is an empty answer.
            http().newCall(request).awaitSuccess().use { r -> r.body.string().takeIf { it.isNotBlank() }?.let { KotatsuFormat.json.decodeFromString(KotatsuFormat.Packet.serializer(), it) } }
        }
        return try { once() } catch (e: HttpException) {
            if (e.code != 401) throw e
            secrets.edit { putString("kotatsu_token", token(server, account, secrets.getString("kotatsu_password", "").orEmpty())) }
            once()
        }
    }

    suspend fun sync(): String = lock.withLock {
        if (account.isEmpty()) error("Sign in first")
        val now = System.currentTimeMillis()
        val mine = collect(now)
        val a = post("favourites", KotatsuFormat.Packet(categories = mine.shelves, favourites = mine.favourites, timestamp = now))
        val b = post("history", KotatsuFormat.Packet(history = mine.history, timestamp = now))
        withContext(Dispatchers.IO) { take(a?.categories.orEmpty(), a?.favourites.orEmpty(), b?.history.orEmpty(), emptyList()) }
        prefs.edit { putLong("synced", now) }
        "In step with your server"
    }

    val syncedAt: Long get() = prefs.getLong("synced", 0)

    /** Only titles from sources Kotatsu has too; it could not open the others. */
    private suspend fun collect(now: Long): KotatsuFormat.Contents = withContext(Dispatchers.IO) {
        fun title(m: Manga, name: String): KotatsuFormat.Title {
            val id = KotatsuFormat.uid(name, m.url)
            return KotatsuFormat.Title(
                id, id, m.title, m.altTitles?.lineSequence()?.firstOrNull(), m.url, m.publicUrl.orEmpty(), (m.rating?.toFloat() ?: -10f) / 10, m.adult, if (m.adult) "ADULT" else "SAFE", m.cover.orEmpty(), null,
                when (m.state) { Status.Ongoing -> "ONGOING"; Status.Completed -> "FINISHED"; Status.Cancelled -> "ABANDONED"; Status.Hiatus -> "PAUSED"; else -> null }, m.author, name,
            )
        }
        val shelves = db.categories().all()
        val history = ArrayList<KotatsuFormat.Place>()
        val favourites = ArrayList<KotatsuFormat.Favourite>()
        // Titles without a shelf need one over there.
        val loose = 1_000_000
        db.manga().worthKeeping().forEach { m ->
            val name = catalogs.parserName(m.source) ?: return@forEach
            val t = title(m, name)
            if (m.inLibrary) db.categories().of(m.id).map { it.toInt() }.ifEmpty { listOf(loose) }.forEach { favourites += KotatsuFormat.Favourite(t.id, t, it, 0, m.favourite > 0, m.addedAt) }
            if (m.lastReadAt > 0 && !settings.state.value.secret(m)) {
                val list = db.chapters().list(m.id)
                val at = list.filter { it.lastReadAt > 0 }.maxByOrNull { it.lastReadAt } ?: return@forEach
                val same = list.filter { it.branch == at.branch }.sortedByDescending { it.position }
                val index = same.indexOfFirst { it.id == at.id }
                val within = if (at.read) 1f else if (at.pageCount > 0) at.lastPage / at.pageCount.toFloat() else 0f
                history += KotatsuFormat.Place(t.id, m.lastReadAt, m.lastReadAt, KotatsuFormat.uid(name, at.url), at.lastPage, 0f, ((index + within) / same.size).coerceIn(0f, 1f), 0, same.size, t)
            }
        }
        val rows = shelves.map { KotatsuFormat.Shelf(it.id.toInt(), now, it.position, it.name) } + if (favourites.any { it.shelf == loose }) listOf(KotatsuFormat.Shelf(loose, now, shelves.size, "Komanoki")) else emptyList()
        KotatsuFormat.Contents(history, rows, favourites, emptyList())
    }

    private companion object {
        @Suppress("ktlint:standard:property-naming")
        val Json_ = "application/json; charset=utf-8".toMediaType()
    }
}
