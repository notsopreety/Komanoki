package app.komanoki.track

import app.komanoki.data.secret
import java.security.MessageDigest
import android.content.SharedPreferences
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.key
import androidx.compose.ui.input.key.type
import androidx.core.content.edit
import app.komanoki.BuildConfig
import app.komanoki.data.Db
import app.komanoki.data.Manga
import app.komanoki.data.Settings
import app.komanoki.data.Track
import app.komanoki.data.TrackStatus
import app.komanoki.ui.components.Page
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.model.rating
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class Hit(val id: Long, val title: String, val url: String, val cover: String?, val total: Int, val about: String)

/** How a user proves who they are: a page in the browser, a name and password, or a key they paste. */
enum class Login { Browser, Password, Token }

/** A service that keeps a reading list. Scores run from 0 to 100 here, whatever the service uses. */
abstract class Tracker(val id: Int, val name: String, val login: Login, protected val t: Trackers) {
    /** True when the service only talks to registered apps, so a client id is needed. */
    open val needsClient: Boolean get() = false
    open val setupUrl: String get() = ""
    open val secretToo: Boolean get() = false

    abstract suspend fun search(text: String, novel: Boolean): List<Hit>

    /** Reads the user's entry, or null when the title is not on their list. */
    abstract suspend fun read(track: Track): Track?
    abstract suspend fun write(track: Track): Track
    abstract suspend fun delete(track: Track)

    /** True when [mine] works. */
    open val lists: Boolean get() = false
    /** Everything on the user's list. The tracks belong to no title yet. */
    open suspend fun mine(): List<Pair<Hit, Track>> = emptyList()
    protected fun entry(hit: Hit, status: TrackStatus, progress: Float, score: Int, entryId: Long? = null) = hit to Track(mangaId = 0, service = id, remoteId = hit.id, title = hit.title, url = hit.url, total = hit.total, status = status, progress = progress, score = score, entryId = entryId)

    open fun authUrl(): String = error("$name has no login page")
    open suspend fun finish(link: Uri) {}
    open suspend fun signIn(user: String, password: String) {}

    val account: Account? get() = t.account(id)
    protected val token get() = account?.token ?: error("Connect $name first")
    protected val redirect get() = "komanoki://track/$id"
    protected fun client() = t.client(id).ifEmpty { error("$name needs a client ID") }

    protected suspend fun call(request: Request.Builder, auth: Boolean = true): JsonElement {
        if (auth) refreshIfNeeded()
        return t.send(if (auth) request.header("Authorization", "Bearer $token") else request)
    }
    protected open suspend fun refreshIfNeeded() {}
}

@Serializable
data class Account(val token: String, val refresh: String = "", val expires: Long = 0, val user: String = "", val userId: String = "")

class Trackers(private val db: Db, private val settings: Settings, private val prefs: SharedPreferences, private val scope: CoroutineScope, private val http: () -> OkHttpClient) {
    internal val json = Json { ignoreUnknownKeys = true }
    val all: List<Tracker> = listOf(AniList(this), MyAnimeList(this), Kitsu(this), MangaUpdates(this), Bangumi(this), Shikimori(this), MangaBaka(this), Hardcover(this), ComicK(this))
    val accounts = MutableStateFlow(all.mapNotNull { x -> prefs.getString("account${x.id}", null)?.let { x.id to json.decodeFromString(Account.serializer(), it) } }.toMap())

    fun get(id: Int) = all.first { it.id == id }
    fun account(id: Int) = accounts.value[id]

    fun setAccount(id: Int, account: Account?) {
        accounts.update { if (account == null) it - id else it + (id to account) }
        prefs.edit { if (account == null) remove("account$id") else putString("account$id", json.encodeToString(Account.serializer(), account)) }
    }

    /** The user's own key wins over one the app was built with. */
    fun client(id: Int): String = prefs.getString("client$id", null)?.takeIf { it.isNotBlank() } ?: when (id) { 1 -> BuildConfig.ANILIST_CLIENT; 2 -> BuildConfig.MAL_CLIENT; else -> "" }
    fun secret(id: Int): String = prefs.getString("secret$id", "").orEmpty()
    fun setClient(id: Int, client: String, secret: String = "") = prefs.edit { putString("client$id", client.trim()); putString("secret$id", secret.trim()) }

    internal suspend fun send(request: Request.Builder): JsonElement = withContext(Dispatchers.IO) {
        http().newCall(request.header("Accept", request.build().header("Accept") ?: "application/json").build()).awaitSuccess().use { r ->
            r.body.string().let { if (it.isBlank()) JsonNull else runCatching { json.parseToJsonElement(it) }.getOrDefault(JsonNull) }
        }
    }

    suspend fun finish(link: Uri): String {
        val tracker = link.lastPathSegment?.toIntOrNull()?.let { id -> all.firstOrNull { it.id == id } } ?: error("That link belongs to no service")
        tracker.finish(link)
        return "Connected to ${tracker.name}"
    }

    suspend fun link(manga: Manga, tracker: Tracker, hit: Hit) {
        val read = db.chapters().list(manga.id).filter { it.read }.maxOfOrNull { it.number }?.coerceAtLeast(0f) ?: 0f
        val base = Track(mangaId = manga.id, service = tracker.id, remoteId = hit.id, title = hit.title, url = hit.url, total = hit.total, status = if (read > 0) TrackStatus.Reading else TrackStatus.Planned)
        val there = tracker.read(base)
        // Whichever side is further along wins.
        val track = if (there == null) tracker.write(base.copy(progress = read, startedAt = if (read > 0) System.currentTimeMillis() else 0))
        else if (read > there.progress) tracker.write(there.copy(progress = read)) else there
        db.tracks().put(track.copy(mangaId = manga.id))
    }

    suspend fun save(track: Track) {
        db.tracks().put(track.copy(pending = true))
        val done = get(track.service).write(track)
        db.tracks().of(track.mangaId).firstOrNull { it.service == track.service }?.let { db.tracks().put(done.copy(id = it.id, pending = false)) }
    }

    suspend fun refresh(mangaId: Long) = db.tracks().of(mangaId).filter { account(it.service) != null && !it.pending }.forEach { old ->
        runCatching { get(old.service).read(old) }.getOrNull()?.let { db.tracks().put(it.copy(id = old.id, mangaId = mangaId)) }
    }

    /** A chapter was finished: moves every entry of the title forward. What cannot be sent waits for the next time. */
    fun finished(mangaId: Long, number: Float) {
        if (number < 0 || !settings.state.value.trackOnRead || settings.state.value.incognito) return
        scope.launch {
            if (db.manga().get(mangaId)?.let { settings.state.value.secret(it) } != false) return@launch
            db.tracks().of(mangaId).filter { number > it.progress }.forEach { old ->
                val now = System.currentTimeMillis()
                val done = old.total > 0 && number >= old.total
                val next = old.copy(
                    progress = number, startedAt = old.startedAt.takeIf { it > 0 } ?: now, finishedAt = if (done) now else old.finishedAt,
                    status = if (done) TrackStatus.Completed else if (old.status == TrackStatus.Rereading) old.status else TrackStatus.Reading,
                )
                runCatching { save(next) }.onFailure { db.tracks().put(next.copy(pending = true)) }
            }
            retry()
        }
    }

    suspend fun retry() = db.tracks().pending().forEach { if (account(it.service) != null) runCatching { save(it) } }
}

// Small readers for loosely shaped answers.
internal operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)
internal fun JsonElement?.list(): List<JsonElement> = (this as? JsonArray).orEmpty()
internal fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull
internal fun JsonElement?.long(): Long? = text()?.toDoubleOrNull()?.toLong()
internal fun JsonElement?.num(): Float? = text()?.toFloatOrNull()
private val JsonType = "application/json".toMediaType()
private fun body(build: JsonObjectBuilder.() -> Unit) = buildJsonObject(build).toString().toRequestBody(JsonType)
private fun day(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
private fun millis(date: String?): Long = runCatching { LocalDate.parse(date!!.take(10)).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrDefault(0)
private fun challenge(verifier: String) = Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
private fun verifier() = Base64.encodeToString(ByteArray(48).also { SecureRandom().nextBytes(it) }, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

private class AniList(t: Trackers) : Tracker(1, "AniList", Login.Browser, t) {
    override val needsClient get() = true
    override val setupUrl get() = "https://anilist.co/settings/developer"
    private val names = listOf(TrackStatus.Reading to "CURRENT", TrackStatus.Completed to "COMPLETED", TrackStatus.OnHold to "PAUSED", TrackStatus.Dropped to "DROPPED", TrackStatus.Planned to "PLANNING", TrackStatus.Rereading to "REPEATING")

    private suspend fun ask(query: String, auth: Boolean = true, vars: JsonObjectBuilder.() -> Unit): JsonElement? {
        val r = Request.Builder().url("https://graphql.anilist.co").post(body { put("query", query); putJsonObject("variables", vars) })
        return call(r, auth)["data"]
    }

    override fun authUrl() = "https://anilist.co/api/v2/oauth/authorize?client_id=${client()}&response_type=token"
    override suspend fun finish(link: Uri) {
        val parts = Uri.parse("x://x?" + link.fragment.orEmpty())
        val key = parts.getQueryParameter("access_token") ?: error("AniList did not send a key")
        t.setAccount(id, Account(key))
        val me = ask("{ Viewer { id name } }") {}["Viewer"]
        t.setAccount(id, Account(key, user = me["name"].text().orEmpty(), userId = me["id"].text().orEmpty()))
    }

    override suspend fun search(text: String, novel: Boolean) = ask(
        "query(\$q: String) { Page(perPage: 20) { media(search: \$q, type: MANGA, ${if (novel) "format: NOVEL" else "format_not: NOVEL"}) { id siteUrl chapters format startDate { year } title { userPreferred } coverImage { large } } } }", account != null,
    ) { put("q", text) }["Page"]["media"].list().map {
        Hit(it["id"].long()!!, it["title"]["userPreferred"].text().orEmpty(), it["siteUrl"].text().orEmpty(), it["coverImage"]["large"].text(), it["chapters"].long()?.toInt() ?: 0, listOfNotNull(it["format"].text()?.lowercase(), it["startDate"]["year"].text()).joinToString(" · "))
    }

    private fun date(d: JsonElement?): Long = d["year"].long()?.let { y -> millis("%04d-%02d-%02d".format(y, d["month"].long() ?: 1, d["day"].long() ?: 1)) } ?: 0

    override suspend fun read(track: Track): Track? {
        val e = ask("query(\$m: Int, \$u: Int) { Page { mediaList(mediaId: \$m, userId: \$u, type: MANGA) { id status progress score(format: POINT_100) startedAt { year month day } completedAt { year month day } media { chapters } } } }") {
            put("m", track.remoteId); put("u", account!!.userId.toInt())
        }["Page"]["mediaList"].list().firstOrNull() ?: return null
        return track.copy(
            entryId = e["id"].long(), status = names.firstOrNull { it.second == e["status"].text() }?.first ?: TrackStatus.Reading, progress = e["progress"].num() ?: 0f, score = e["score"].num()?.toInt() ?: 0,
            total = e["media"]["chapters"].long()?.toInt() ?: track.total, startedAt = date(e["startedAt"]), finishedAt = date(e["completedAt"]),
        )
    }

    override suspend fun write(track: Track): Track {
        fun JsonObjectBuilder.fuzzy(key: String, at: Long) = putJsonObject(key) { if (at > 0) day(at).let { put("year", it.year); put("month", it.monthValue); put("day", it.dayOfMonth) } }
        val e = ask("mutation(\$m: Int, \$p: Int, \$s: MediaListStatus, \$r: Int, \$a: FuzzyDateInput, \$z: FuzzyDateInput) { SaveMediaListEntry(mediaId: \$m, progress: \$p, status: \$s, scoreRaw: \$r, startedAt: \$a, completedAt: \$z) { id } }") {
            put("m", track.remoteId); put("p", track.progress.toInt()); put("s", names.first { it.first == track.status }.second); put("r", track.score); fuzzy("a", track.startedAt); fuzzy("z", track.finishedAt)
        }
        return track.copy(entryId = e["SaveMediaListEntry"]["id"].long())
    }

    override val lists get() = true
    override suspend fun mine() = ask("query(\$u: Int) { MediaListCollection(userId: \$u, type: MANGA) { lists { isCustomList entries { id status progress score(format: POINT_100) media { id siteUrl chapters title { userPreferred } coverImage { large } } } } } }") {
        put("u", account!!.userId.toInt())
    }["MediaListCollection"]["lists"].list().filter { it["isCustomList"].text() != "true" }.flatMap { it["entries"].list() }.map { e ->
        val m = e["media"]
        entry(
            Hit(m["id"].long()!!, m["title"]["userPreferred"].text().orEmpty(), m["siteUrl"].text().orEmpty(), m["coverImage"]["large"].text(), m["chapters"].long()?.toInt() ?: 0, ""),
            names.firstOrNull { it.second == e["status"].text() }?.first ?: TrackStatus.Reading, e["progress"].num() ?: 0f, e["score"].num()?.toInt() ?: 0, e["id"].long(),
        )
    }

    override suspend fun delete(track: Track) {
        val entry = track.entryId ?: read(track)?.entryId ?: return
        ask("mutation(\$i: Int) { DeleteMediaListEntry(id: \$i) { deleted } }") { put("i", entry) }
    }
}

private class MyAnimeList(t: Trackers) : Tracker(2, "MyAnimeList", Login.Browser, t) {
    override val needsClient get() = true
    override val setupUrl get() = "https://myanimelist.net/apiconfig"
    private var challenge = ""
    private val api = "https://api.myanimelist.net/v2"
    private val names = listOf(TrackStatus.Reading to "reading", TrackStatus.Completed to "completed", TrackStatus.OnHold to "on_hold", TrackStatus.Dropped to "dropped", TrackStatus.Planned to "plan_to_read")

    override fun authUrl(): String {
        challenge = verifier()
        return "https://myanimelist.net/v1/oauth2/authorize?client_id=${client()}&code_challenge=$challenge&response_type=code&redirect_uri=${Uri.encode(redirect)}"
    }

    private suspend fun take(form: FormBody.Builder) {
        val r = t.send(Request.Builder().url("https://myanimelist.net/v1/oauth2/token").post(form.add("client_id", client()).build()))
        val old = account
        t.setAccount(id, Account(r["access_token"].text() ?: error("MyAnimeList did not send a key"), r["refresh_token"].text().orEmpty(), System.currentTimeMillis() + (r["expires_in"].long() ?: 3600) * 1000, old?.user.orEmpty()))
    }

    override suspend fun finish(link: Uri) {
        take(FormBody.Builder().add("code", link.getQueryParameter("code") ?: error("MyAnimeList did not send a code")).add("code_verifier", challenge).add("redirect_uri", redirect).add("grant_type", "authorization_code"))
        t.setAccount(id, account!!.copy(user = call(Request.Builder().url("$api/users/@me"))["name"].text().orEmpty()))
    }

    override suspend fun refreshIfNeeded() {
        val a = account ?: return
        if (a.expires in 1 until System.currentTimeMillis() + 60_000) take(FormBody.Builder().add("refresh_token", a.refresh).add("grant_type", "refresh_token"))
    }

    override suspend fun search(text: String, novel: Boolean): List<Hit> {
        val r = Request.Builder().url("$api/manga?q=${Uri.encode(text.take(64))}&nsfw=true&limit=30&fields=num_chapters,media_type,start_date")
        return call(r)["data"].list().map { it["node"] }.filter { it["media_type"].text()?.contains("novel") == novel }.map {
            Hit(it["id"].long()!!, it["title"].text().orEmpty(), "https://myanimelist.net/manga/${it["id"].text()}", it["main_picture"]["large"].text(), it["num_chapters"].long()?.toInt() ?: 0, listOfNotNull(it["media_type"].text()?.replace('_', ' '), it["start_date"].text()?.take(4)).joinToString(" · "))
        }
    }

    private fun parse(track: Track, s: JsonElement?) = track.copy(
        status = if (s["is_rereading"].text() == "true") TrackStatus.Rereading else names.firstOrNull { it.second == s["status"].text() }?.first ?: TrackStatus.Reading,
        progress = s["num_chapters_read"].num() ?: 0f, score = (s["score"].long()?.toInt() ?: 0) * 10, startedAt = millis(s["start_date"].text()), finishedAt = millis(s["finish_date"].text()),
    )

    override suspend fun read(track: Track): Track? {
        val r = call(Request.Builder().url("$api/manga/${track.remoteId}?fields=num_chapters,my_list_status{start_date,finish_date}"))
        val s = r["my_list_status"] ?: return null
        return parse(track.copy(total = r["num_chapters"].long()?.toInt() ?: track.total), s)
    }

    override suspend fun write(track: Track): Track {
        val form = FormBody.Builder().add("status", names.firstOrNull { it.first == track.status }?.second ?: "reading").add("is_rereading", "${track.status == TrackStatus.Rereading}")
            .add("score", "${track.score / 10}").add("num_chapters_read", "${track.progress.toInt()}")
            .add("start_date", if (track.startedAt > 0) "${day(track.startedAt)}" else "").add("finish_date", if (track.finishedAt > 0) "${day(track.finishedAt)}" else "")
        call(Request.Builder().url("$api/manga/${track.remoteId}/my_list_status").put(form.build()))
        return track
    }

    override val lists get() = true
    override suspend fun mine(): List<Pair<Hit, Track>> {
        val out = ArrayList<Pair<Hit, Track>>()
        var next: String? = "$api/users/@me/mangalist?fields=list_status,num_chapters&nsfw=true&limit=500"
        while (next != null) {
            val r = call(Request.Builder().url(next))
            r["data"].list().forEach { row ->
                val n = row["node"]
                val (hit, blank) = entry(Hit(n["id"].long()!!, n["title"].text().orEmpty(), "https://myanimelist.net/manga/${n["id"].text()}", n["main_picture"]["large"].text(), n["num_chapters"].long()?.toInt() ?: 0, ""), TrackStatus.Reading, 0f, 0)
                out += hit to parse(blank, row["list_status"])
            }
            // The key goes along, so only their own address is followed.
            next = r["paging"]["next"].text()?.takeIf { it.startsWith("$api/") }
        }
        return out
    }

    override suspend fun delete(track: Track) { call(Request.Builder().url("$api/manga/${track.remoteId}/my_list_status").delete()) }
}

private class Kitsu(t: Trackers) : Tracker(3, "Kitsu", Login.Password, t) {
    private val api = "https://kitsu.app/api/edge"
    private val type = "application/vnd.api+json"
    private val names = listOf(TrackStatus.Reading to "current", TrackStatus.Completed to "completed", TrackStatus.OnHold to "on_hold", TrackStatus.Dropped to "dropped", TrackStatus.Planned to "planned")

    private suspend fun take(form: FormBody.Builder) {
        // Kitsu publishes this pair in its API documentation for every client to use.
        val r = t.send(
            Request.Builder().url("https://kitsu.app/api/oauth/token").post(
                form.add("client_id", "dd031b32d2f56c990b1425efe6c42ad847e7fe3ab46bf1299f05ecd856bdb7dd").add("client_secret", "54d7307928f63414defd96399fc31ba847961ceaecef3a5fd93144e960c0e151").build(),
            ),
        )
        t.setAccount(id, Account(r["access_token"].text() ?: error("Kitsu did not accept that"), r["refresh_token"].text().orEmpty(), System.currentTimeMillis() + (r["expires_in"].long() ?: 3600) * 1000, account?.user.orEmpty(), account?.userId.orEmpty()))
    }

    override suspend fun signIn(user: String, password: String) {
        take(FormBody.Builder().add("username", user).add("password", password).add("grant_type", "password"))
        val me = call(get("$api/users?filter[self]=true"))["data"].list().first()
        t.setAccount(id, account!!.copy(user = me["attributes"]["name"].text().orEmpty(), userId = me["id"].text().orEmpty()))
    }

    override suspend fun refreshIfNeeded() {
        val a = account ?: return
        if (a.expires in 1 until System.currentTimeMillis() + 60_000) take(FormBody.Builder().add("refresh_token", a.refresh).add("grant_type", "refresh_token"))
    }

    private fun get(url: String) = Request.Builder().url(url).header("Accept", type)

    override suspend fun search(text: String, novel: Boolean) = call(get("$api/manga?filter[text]=${Uri.encode(text)}&page[limit]=20"), account != null)["data"].list()
        .filter { (it["attributes"]["subtype"].text() == "novel") == novel }.map {
            val a = it["attributes"]
            Hit(it["id"].long()!!, a["canonicalTitle"].text().orEmpty(), "https://kitsu.app/manga/${it["id"].text()}", a["posterImage"]["medium"].text(), a["chapterCount"].long()?.toInt() ?: 0, listOfNotNull(a["subtype"].text(), a["startDate"].text()?.take(4)).joinToString(" · "))
        }

    override suspend fun read(track: Track): Track? {
        val r = call(get("$api/library-entries?filter[manga_id]=${track.remoteId}&filter[user_id]=${account!!.userId}&include=manga"))
        val e = r["data"].list().firstOrNull() ?: return null
        val a = e["attributes"]
        return track.copy(
            entryId = e["id"].long(), status = if (a["reconsuming"].text() == "true") TrackStatus.Rereading else names.firstOrNull { it.second == a["status"].text() }?.first ?: TrackStatus.Reading,
            progress = a["progress"].num() ?: 0f, score = (a["ratingTwenty"].long()?.toInt() ?: 0) * 5, startedAt = millis(a["startedAt"].text()), finishedAt = millis(a["finishedAt"].text()),
            total = r["included"].list().firstOrNull()["attributes"]["chapterCount"].long()?.toInt() ?: track.total,
        )
    }

    override suspend fun write(track: Track): Track {
        val entry = track.entryId ?: read(track)?.entryId
        val data = buildJsonObject {
            putJsonObject("data") {
                put("type", "libraryEntries")
                if (entry != null) put("id", "$entry")
                putJsonObject("attributes") {
                    put("status", names.firstOrNull { it.first == track.status }?.second ?: "current"); put("reconsuming", track.status == TrackStatus.Rereading); put("progress", track.progress.toInt())
                    put("ratingTwenty", if (track.score >= 10) JsonPrimitive(track.score / 5) else JsonNull)
                    if (track.startedAt > 0) put("startedAt", Instant.ofEpochMilli(track.startedAt).toString())
                    if (track.finishedAt > 0) put("finishedAt", Instant.ofEpochMilli(track.finishedAt).toString())
                }
                if (entry == null) putJsonObject("relationships") {
                    putJsonObject("user") { putJsonObject("data") { put("id", account!!.userId); put("type", "users") } }
                    putJsonObject("media") { putJsonObject("data") { put("id", "${track.remoteId}"); put("type", "manga") } }
                }
            }
        }.toString().toRequestBody(type.toMediaType())
        val r = call(if (entry == null) get("$api/library-entries").post(data) else get("$api/library-entries/$entry").patch(data))
        return track.copy(entryId = entry ?: r["data"]["id"].long())
    }

    override val lists get() = true
    override suspend fun mine(): List<Pair<Hit, Track>> {
        val out = ArrayList<Pair<Hit, Track>>()
        while (true) {
            val r = call(get("$api/library-entries?filter[kind]=manga&filter[user_id]=${account!!.userId}&include=manga&page[limit]=100&page[offset]=${out.size}"))
            val titles = r["included"].list().associateBy { it["id"].text() }
            val rows = r["data"].list()
            rows.forEach { e ->
                val a = e["attributes"]
                val key = e["relationships"]["manga"]["data"]["id"].text()
                val m = titles[key]["attributes"]
                out += entry(
                    Hit(key?.toLongOrNull() ?: 0, m["canonicalTitle"].text().orEmpty(), "https://kitsu.app/manga/$key", m["posterImage"]["medium"].text(), m["chapterCount"].long()?.toInt() ?: 0, ""),
                    names.firstOrNull { it.second == a["status"].text() }?.first ?: TrackStatus.Reading, a["progress"].num() ?: 0f, (a["ratingTwenty"].long()?.toInt() ?: 0) * 5, e["id"].long(),
                )
            }
            if (rows.size < 100) return out.filter { it.first.id > 0 && it.first.title.isNotEmpty() }
        }
    }

    override suspend fun delete(track: Track) { (track.entryId ?: read(track)?.entryId)?.let { call(get("$api/library-entries/$it").delete()) } }
}

private class MangaUpdates(t: Trackers) : Tracker(4, "MangaUpdates", Login.Password, t) {
    private val api = "https://api.mangaupdates.com/v1"
    // Their lists are numbered; there is none for rereading.
    private val shelves = listOf(TrackStatus.Reading, TrackStatus.Planned, TrackStatus.Completed, TrackStatus.Dropped, TrackStatus.OnHold)

    override suspend fun signIn(user: String, password: String) {
        val r = t.send(Request.Builder().url("$api/account/login").put(body { put("username", user); put("password", password) }))
        t.setAccount(id, Account(r["context"]["session_token"].text() ?: error("MangaUpdates did not accept that"), user = user))
    }

    override suspend fun search(text: String, novel: Boolean) = call(
        Request.Builder().url("$api/series/search").post(body { put("search", text); putJsonArray(if (novel) "type" else "filter_types") { add("Novel") } }), false,
    )["results"].list().map { it["record"] }.map {
        Hit(it["series_id"].long()!!, it["title"].text().orEmpty(), it["url"].text().orEmpty(), it["image"]["url"]["original"].text(), 0, listOfNotNull(it["type"].text(), it["year"].text()).joinToString(" · "))
    }

    override suspend fun read(track: Track): Track? = try {
        val r = call(Request.Builder().url("$api/lists/series/${track.remoteId}"))
        val rating = runCatching { call(Request.Builder().url("$api/series/${track.remoteId}/rating"))["rating"].num() }.getOrNull()
        track.copy(status = shelves.getOrElse(r["list_id"].long()?.toInt() ?: 0) { TrackStatus.Reading }, progress = r["status"]["chapter"].num() ?: 0f, score = ((rating ?: 0f) * 10).toInt())
    } catch (e: HttpException) {
        if (e.code == 404) null else throw e
    }

    override suspend fun write(track: Track): Track {
        val list = shelves.indexOf(if (track.status == TrackStatus.Rereading) TrackStatus.Reading else track.status)
        fun entry(progress: Boolean) = buildJsonArray { addJsonObject { putJsonObject("series") { put("id", track.remoteId) }; put("list_id", list); if (progress) putJsonObject("status") { put("chapter", track.progress.toInt()) } } }.toString().toRequestBody(JsonType)
        if (read(track) == null) call(Request.Builder().url("$api/lists/series").post(entry(false)))
        call(Request.Builder().url("$api/lists/series/update").post(entry(true)))
        if (track.score > 0) call(Request.Builder().url("$api/series/${track.remoteId}/rating").put(body { put("rating", track.score / 10.0) }))
        return track
    }

    override suspend fun delete(track: Track) { call(Request.Builder().url("$api/lists/series/delete").post("[${track.remoteId}]".toRequestBody(JsonType))) }
}

private class Bangumi(t: Trackers) : Tracker(5, "Bangumi", Login.Token, t) {
    override val setupUrl get() = "https://next.bgm.tv/demo/access-token"
    private val api = "https://api.bgm.tv/v0"
    private val names = listOf(TrackStatus.Planned to 1, TrackStatus.Completed to 2, TrackStatus.Reading to 3, TrackStatus.OnHold to 4, TrackStatus.Dropped to 5)
    private fun at(path: String) = Request.Builder().url("$api/$path").header("User-Agent", "notsopreety/Komanoki (https://github.com/notsopreety/Komanoki)")

    override suspend fun signIn(user: String, password: String) {
        t.setAccount(id, Account(password.trim()))
        try {
            val me = call(at("me"))
            t.setAccount(id, Account(password.trim(), user = me["nickname"].text().orEmpty(), userId = me["username"].text().orEmpty()))
        } catch (e: Exception) {
            t.setAccount(id, null)
            throw e
        }
    }

    override suspend fun search(text: String, novel: Boolean) = call(
        at("search/subjects?limit=20").post(body { put("keyword", text); put("sort", "match"); putJsonObject("filter") { putJsonArray("type") { add(1) } } }), account != null,
    )["data"].list().filter { it["platform"].text().let { p -> p == null || p == if (novel) "小说" else "漫画" } }.map {
        Hit(it["id"].long()!!, it["name_cn"].text()?.ifEmpty { null } ?: it["name"].text().orEmpty(), "https://bgm.tv/subject/${it["id"].text()}", it["images"]["common"].text(), it["eps"].long()?.toInt() ?: 0, it["date"].text()?.take(4).orEmpty())
    }

    override suspend fun read(track: Track): Track? = try {
        val r = call(at("users/${account!!.userId}/collections/${track.remoteId}"))
        track.copy(status = names.firstOrNull { it.second.toLong() == r["type"].long() }?.first ?: TrackStatus.Reading, progress = r["ep_status"].num() ?: 0f, score = (r["rate"].long()?.toInt() ?: 0) * 10, total = r["subject"]["eps"].long()?.toInt() ?: track.total)
    } catch (e: HttpException) {
        if (e.code == 404) null else throw e
    }

    override suspend fun write(track: Track): Track {
        call(at("users/-/collections/${track.remoteId}").post(body { put("type", names.firstOrNull { it.first == track.status }?.second ?: 3); put("rate", track.score / 10); put("ep_status", track.progress.toInt()) }))
        return track
    }

    // Bangumi has no way to delete an entry through its API, so it stays on their side.
    override suspend fun delete(track: Track) {}
}

private class Shikimori(t: Trackers) : Tracker(6, "Shikimori", Login.Browser, t) {
    override val needsClient get() = true
    override val secretToo get() = true
    override val setupUrl get() = "https://shikimori.one/oauth/applications"
    private val site = "https://shikimori.one"
    private val names = listOf(TrackStatus.Reading to "watching", TrackStatus.Completed to "completed", TrackStatus.OnHold to "on_hold", TrackStatus.Dropped to "dropped", TrackStatus.Planned to "planned", TrackStatus.Rereading to "rewatching")
    private fun at(path: String) = Request.Builder().url("$site/$path").header("User-Agent", "Komanoki")

    override fun authUrl() = "$site/oauth/authorize?client_id=${client()}&redirect_uri=${Uri.encode(redirect)}&response_type=code&scope=user_rates"
    private suspend fun take(form: FormBody.Builder) {
        val r = t.send(at("oauth/token").post(form.add("client_id", client()).add("client_secret", t.secret(id)).build()))
        t.setAccount(id, Account(r["access_token"].text() ?: error("Shikimori did not send a key"), r["refresh_token"].text().orEmpty(), System.currentTimeMillis() + (r["expires_in"].long() ?: 3600) * 1000, account?.user.orEmpty(), account?.userId.orEmpty()))
    }
    override suspend fun finish(link: Uri) {
        take(FormBody.Builder().add("grant_type", "authorization_code").add("code", link.getQueryParameter("code") ?: error("Shikimori did not send a code")).add("redirect_uri", redirect))
        val me = call(at("api/users/whoami"))
        t.setAccount(id, account!!.copy(user = me["nickname"].text().orEmpty(), userId = me["id"].text().orEmpty()))
    }
    override suspend fun refreshIfNeeded() {
        val a = account ?: return
        if (a.expires in 1 until System.currentTimeMillis() + 60_000) take(FormBody.Builder().add("grant_type", "refresh_token").add("refresh_token", a.refresh))
    }

    override suspend fun search(text: String, novel: Boolean) = call(at("api/${if (novel) "ranobe" else "mangas"}?search=${Uri.encode(text)}&limit=20"), account != null).list().map {
        Hit(it["id"].long()!!, it["name"].text().orEmpty(), site + it["url"].text().orEmpty(), it["image"]["original"].text()?.let { p -> site + p }, it["chapters"].long()?.toInt() ?: 0, listOfNotNull(it["kind"].text(), it["aired_on"].text()?.take(4)).joinToString(" · "))
    }

    override suspend fun read(track: Track): Track? {
        val r = call(at("api/v2/user_rates?user_id=${account!!.userId}&target_id=${track.remoteId}&target_type=Manga")).list().firstOrNull() ?: return null
        return track.copy(entryId = r["id"].long(), status = names.firstOrNull { it.second == r["status"].text() }?.first ?: TrackStatus.Reading, progress = r["chapters"].num() ?: 0f, score = (r["score"].long()?.toInt() ?: 0) * 10)
    }

    override suspend fun write(track: Track): Track {
        val r = call(at("api/v2/user_rates").post(body { putJsonObject("user_rate") { put("user_id", account!!.userId); put("target_id", track.remoteId); put("target_type", "Manga"); put("chapters", track.progress.toInt()); put("score", track.score / 10); put("status", names.first { it.first == track.status }.second) } }))
        return track.copy(entryId = r["id"].long() ?: track.entryId)
    }

    override suspend fun delete(track: Track) { (track.entryId ?: read(track)?.entryId)?.let { call(at("api/v2/user_rates/$it").delete()) } }
}

// The three below follow the way Kotatsu-Redo (GPL-3.0) talks to these services.

/** Sign-in in the browser where the app proves itself with a one-time secret instead of a stored one. */
private abstract class Proven(id: Int, name: String, t: Trackers) : Tracker(id, name, Login.Browser, t) {
    override val needsClient get() = true
    protected abstract val authorize: String
    protected abstract val exchange: String
    protected abstract val scopes: String
    protected open val extra: Map<String, String> get() = emptyMap()
    protected abstract suspend fun who(): Pair<String, String>
    private var proof = ""
    private var state = ""

    override fun authUrl(): String {
        proof = verifier()
        state = verifier().take(24)
        val all = mapOf("response_type" to "code", "client_id" to client(), "redirect_uri" to redirect, "scope" to scopes, "state" to state, "code_challenge" to challenge(proof), "code_challenge_method" to "S256") + extra
        return authorize + "?" + all.entries.joinToString("&") { "${it.key}=${Uri.encode(it.value)}" }
    }

    private suspend fun take(vararg parts: Pair<String, String>) {
        val form = FormBody.Builder().add("client_id", client())
        (parts.toList() + extra.toList()).forEach { (k, v) -> form.add(k, v) }
        val r = t.send(Request.Builder().url(exchange).post(form.build()))
        val old = account
        t.setAccount(id, Account(r["access_token"].text() ?: error("$name did not send a key"), r["refresh_token"].text() ?: old?.refresh.orEmpty(), System.currentTimeMillis() + (r["expires_in"].long() ?: 3600) * 1000, old?.user.orEmpty(), old?.userId.orEmpty()))
    }

    override suspend fun finish(link: Uri) {
        if (proof.isEmpty() || link.getQueryParameter("state") != state) error("This sign-in did not start here. Try again")
        take("grant_type" to "authorization_code", "code" to (link.getQueryParameter("code") ?: error("$name did not send a code")), "redirect_uri" to redirect, "code_verifier" to proof)
        proof = ""
        val (key, user) = who()
        t.setAccount(id, account!!.copy(user = user, userId = key))
    }

    override suspend fun refreshIfNeeded() {
        val a = account ?: return
        if (a.refresh.isNotEmpty() && a.expires in 1 until System.currentTimeMillis() + 60_000) take("grant_type" to "refresh_token", "refresh_token" to a.refresh)
    }

    /** Null where the service says there is no such entry. */
    protected suspend fun maybe(request: Request.Builder): JsonElement? = try { call(request) } catch (e: HttpException) { if (e.code == 404) null else throw e }
}

private class MangaBaka(t: Trackers) : Proven(7, "MangaBaka", t) {
    override val setupUrl get() = "https://mangabaka.org/my/settings/developer"
    override val authorize get() = "https://mangabaka.org/auth/oauth2/authorize"
    override val exchange get() = "https://mangabaka.org/auth/oauth2/token"
    override val scopes get() = "library.read library.write offline_access openid profile"
    private val api = "https://api.mangabaka.org"
    private val names = listOf(TrackStatus.Reading to "reading", TrackStatus.Completed to "completed", TrackStatus.OnHold to "paused", TrackStatus.Dropped to "dropped", TrackStatus.Planned to "plan_to_read", TrackStatus.Rereading to "rereading")

    override suspend fun who(): Pair<String, String> {
        val me = call(Request.Builder().url("$api/v1/my/profile")).let { it["data"] ?: it }
        return me["id"].text().orEmpty() to (me["nickname"].text() ?: me["preferred_username"].text() ?: me["username"].text() ?: me["name"].text()).orEmpty()
    }

    private fun hit(s: JsonElement?) = Hit(s["id"].long() ?: 0, s["title"].text().orEmpty(), s["canonical_url"].text() ?: "https://mangabaka.org/${s["id"].text()}", s["cover"]["x250"]["x1"].text(), s["total_chapters"].num()?.toInt() ?: 0, listOfNotNull(s["type"].text(), s["year"].text()).joinToString(" · "))

    override suspend fun search(text: String, novel: Boolean) = call(Request.Builder().url("$api/v1/series/search?q=${Uri.encode(text)}&page=1&limit=20"), account != null)["data"].list().filter { (it["type"].text() == "novel") == novel }.map(::hit)

    private fun status(name: String?) = if (name == "considering") TrackStatus.Planned else names.firstOrNull { it.second == name }?.first ?: TrackStatus.Reading

    override suspend fun read(track: Track): Track? {
        val e = maybe(Request.Builder().url("$api/v1/my/library/${track.remoteId}"))["data"].takeIf { it is JsonObject } ?: return null
        return track.copy(status = status(e["state"].text()), progress = e["progress_chapter"].num() ?: 0f, score = e["rating"].num()?.toInt() ?: 0)
    }

    override suspend fun write(track: Track): Track {
        val entry = body {
            put("state", names.first { it.first == track.status }.second)
            put("progress_chapter", track.progress.toInt())
            if (track.score > 0) put("rating", track.score)
        }
        val r = Request.Builder().url("$api/v1/my/library/${track.remoteId}")
        call(if (read(track) == null) r.post(entry) else r.put(entry))
        return track
    }

    override suspend fun delete(track: Track) { maybe(Request.Builder().url("$api/v1/my/library/${track.remoteId}").delete()) }

    override val lists get() = true
    override suspend fun mine(): List<Pair<Hit, Track>> {
        val out = ArrayList<Pair<Hit, Track>>()
        for (page in 1..200) {
            val r = call(Request.Builder().url("$api/v2/my/library?page=$page&limit=50&schema=full"))
            val rows = r["data"].list()
            rows.forEach { row -> val e = row["entry"] ?: row; out += entry(hit(row["series"] ?: row["Series"]), status(e["state"].text()), e["progress_chapter"].num() ?: 0f, e["rating"].num()?.toInt() ?: 0) }
            if (rows.isEmpty() || r["pagination"]["next"].let { it == null || it is JsonNull }) break
        }
        return out.filter { it.first.id > 0 }
    }
}

/** A shelf for books. It knows pages rather than chapters, so only the list, the score and finishing are kept in step. */
private class Hardcover(t: Trackers) : Tracker(8, "Hardcover", Login.Token, t) {
    override val setupUrl get() = "https://hardcover.app/account/api"
    private val numbers = listOf(TrackStatus.Planned to 1, TrackStatus.Reading to 2, TrackStatus.Completed to 3, TrackStatus.OnHold to 4, TrackStatus.Dropped to 5)
    private fun status(n: Long?) = numbers.firstOrNull { it.second.toLong() == n }?.first ?: TrackStatus.Reading
    private fun number(s: TrackStatus) = numbers.firstOrNull { it.first == s }?.second ?: 2

    private suspend fun ask(query: String, vars: JsonObjectBuilder.() -> Unit = {}): JsonElement? {
        val r = call(Request.Builder().url("https://api.hardcover.app/v1/graphql").post(body { put("query", query); putJsonObject("variables", vars) }))
        r["errors"].list().firstOrNull()?.let { error("Hardcover: ${it["message"].text()}") }
        return r["data"]
    }

    override suspend fun signIn(user: String, password: String) {
        // Their page shows the key with "Bearer" in front.
        val key = password.trim().removePrefix("Bearer ").trim()
        t.setAccount(id, Account(key))
        try {
            val me = ask("{ me { id username } }")["me"].let { it.list().firstOrNull() ?: it }
            t.setAccount(id, Account(key, user = me["username"].text().orEmpty(), userId = me["id"].text() ?: error("Hardcover did not accept that")))
        } catch (e: Exception) {
            t.setAccount(id, null)
            throw e
        }
    }

    override suspend fun search(text: String, novel: Boolean) = ask("query(\$q: String!) { search(query: \$q, query_type: \"Book\", per_page: 20, page: 1) { results } }") { put("q", text) }["search"]["results"]["hits"].list().map { it["document"] }.mapNotNull {
        Hit(it["id"].long() ?: return@mapNotNull null, it["title"].text().orEmpty(), "https://hardcover.app/books/${it["slug"].text() ?: it["id"].text()}", it["image"]["url"].text(), 0, listOfNotNull(it["author_names"].list().firstOrNull().text(), it["release_year"].text()).joinToString(" · "))
    }

    override suspend fun read(track: Track): Track? {
        val e = ask("query(\$u: Int!, \$b: Int!) { user_books(where: {user_id: {_eq: \$u}, book_id: {_eq: \$b}}, limit: 1) { id status_id rating } }") { put("u", account!!.userId.toInt()); put("b", track.remoteId.toInt()) }["user_books"].list().firstOrNull() ?: return null
        return track.copy(entryId = e["id"].long(), status = status(e["status_id"].long()), score = ((e["rating"].num() ?: 0f) * 20).toInt())
    }

    override suspend fun write(track: Track): Track {
        val there = read(track)?.entryId
        val entry: JsonObjectBuilder.() -> Unit = {
            put("status_id", number(track.status))
            // Half stars are the finest they take.
            if (track.score > 0) put("rating", (track.score / 10) / 2.0)
        }
        val r = if (there == null) ask("mutation(\$o: UserBookCreateInput!) { insert_user_book(object: \$o) { id error } }") { putJsonObject("o") { put("book_id", track.remoteId.toInt()); entry() } }["insert_user_book"]
        else ask("mutation(\$i: Int!, \$o: UserBookUpdateInput!) { update_user_book(id: \$i, object: \$o) { id error } }") { put("i", there.toInt()); putJsonObject("o", entry) }["update_user_book"]
        r["error"].text()?.takeIf { it.isNotBlank() }?.let { error("Hardcover: $it") }
        return track.copy(entryId = there ?: r["id"].long())
    }

    override suspend fun delete(track: Track) {
        val entry = read(track)?.entryId ?: return
        ask("mutation(\$i: Int!) { delete_user_book(id: \$i) { id } }") { put("i", entry.toInt()) }
    }

    override val lists get() = true
    override suspend fun mine(): List<Pair<Hit, Track>> {
        val out = ArrayList<Pair<Hit, Track>>()
        while (true) {
            val rows = ask("query(\$u: Int!, \$o: Int!) { user_books(where: {user_id: {_eq: \$u}}, limit: 200, offset: \$o, order_by: {id: asc}) { id status_id rating book { id title slug image { url } } } }") { put("u", account!!.userId.toInt()); put("o", out.size) }["user_books"].list()
            rows.forEach { e -> val b = e["book"]; out += entry(Hit(b["id"].long() ?: 0, b["title"].text().orEmpty(), "https://hardcover.app/books/${b["slug"].text()}", b["image"]["url"].text(), 0, ""), status(e["status_id"].long()), 0f, ((e["rating"].num() ?: 0f) * 20).toInt(), e["id"].long()) }
            if (rows.size < 200) return out.filter { it.first.id > 0 }
        }
    }
}

private class ComicK(t: Trackers) : Proven(9, "ComicK", t) {
    override val setupUrl get() = "https://comick.dev/settings"
    override val authorize get() = "https://comick.dev/api/auth/oauth2/authorize"
    override val exchange get() = "https://comick.dev/api/auth/oauth2/token"
    override val scopes get() = "library:read library:write offline_access"
    private val api = "https://api.comick.dev/integrations/v1"
    override val extra get() = mapOf("resource" to api)
    private val numbers = listOf(TrackStatus.Reading to 1, TrackStatus.Completed to 2, TrackStatus.OnHold to 3, TrackStatus.Dropped to 4, TrackStatus.Planned to 5)

    // Their ids are eight letters that stand for six bytes, which fit a number.
    private fun name(id: Long) = Base64.encodeToString(ByteArray(6) { (id shr (40 - it * 8)).toByte() }, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    private fun id(name: String?): Long? = runCatching { Base64.decode(name, Base64.URL_SAFE).also { require(it.size == 6) }.fold(0L) { n, b -> (n shl 8) or (b.toLong() and 0xff) } }.getOrNull()

    override suspend fun who(): Pair<String, String> {
        val me = call(Request.Builder().url("$api/me")).let { it["data"] ?: it }
        return me["id"].text().orEmpty() to me["username"].text().orEmpty()
    }

    override suspend fun search(text: String, novel: Boolean) = if (novel) emptyList() else call(Request.Builder().url("$api/titles?q=${Uri.encode(text)}&media_type=manga&limit=20"), account != null)["data"].list().mapNotNull {
        Hit(id(it["hid"].text()) ?: return@mapNotNull null, it["title"].text().orEmpty(), it["url"].text() ?: "https://comick.dev/comic/${it["hid"].text()}", it["cover_url"].text(), 0, it["year"].text().orEmpty())
    }

    private fun parse(track: Track, e: JsonElement?) = track.copy(status = numbers.firstOrNull { it.second.toLong() == e["status"].long() }?.first ?: TrackStatus.Reading, progress = e["progress"]["number"].num() ?: 0f, score = ((e["rating"].num() ?: 0f) * 10).toInt())

    override suspend fun read(track: Track): Track? = maybe(Request.Builder().url("$api/me/library/${name(track.remoteId)}"))["data"].takeIf { it is JsonObject }?.let { parse(track, it) }

    override suspend fun write(track: Track): Track {
        val r = Request.Builder().url("$api/me/library/${name(track.remoteId)}")
        val entry = body {
            put("status", numbers.firstOrNull { it.first == track.status }?.second ?: 1)
            if (track.score >= 10) put("rating", track.score / 10)
            if (track.progress > 0) putJsonObject("progress") { put("number", "${track.progress.toInt()}") } else put("progress", JsonNull)
        }
        call(if (read(track) == null) r.put(entry) else r.patch(entry))
        return track
    }

    override suspend fun delete(track: Track) { maybe(Request.Builder().url("$api/me/library/${name(track.remoteId)}").delete()) }

    override val lists get() = true
    override suspend fun mine() = call(Request.Builder().url("$api/me/library"))["data"].list().mapNotNull { e ->
        val (hit, blank) = entry(Hit(id(e["hid"].text()) ?: return@mapNotNull null, e["title"].text().orEmpty(), e["url"].text() ?: "https://comick.dev/comic/${e["hid"].text()}", e["cover_url"].text(), 0, ""), TrackStatus.Reading, 0f, 0)
        hit to parse(blank, e)
    }
}
