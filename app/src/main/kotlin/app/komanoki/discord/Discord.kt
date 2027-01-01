package app.komanoki.discord

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import app.komanoki.BuildConfig
import app.komanoki.data.Chapter
import app.komanoki.data.Manga
import app.komanoki.data.Settings
import app.komanoki.data.secret
import com.discord.socialsdk.rpc.IDiscordRpcCallback
import com.discord.socialsdk.rpc.IDiscordRpcConnection
import com.discord.socialsdk.rpc.IDiscordRpcService
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Tells the Discord app on this device what is being read, so friends see it there. There is no sign-in and no
 * account key. The way it talks follows Kotatsu-Redo (GPL-3.0).
 */
class Discord(private val app: Context, private val settings: Settings, private val scope: CoroutineScope) {
    val available: Boolean get() = BuildConfig.DISCORD_ID.isNotEmpty() && runCatching { app.packageManager.getPackageInfo(PACKAGE, 0) }.isSuccess

    private val lock = Mutex()
    private var line: Line? = null
    private var job: Job? = null
    private var now: Pair<Long, Long>? = null
    private var since = 0L
    private var sentAt = 0L
    private var triedAt = 0L

    private class Line(val service: ServiceConnection, val connection: IDiscordRpcConnection)

    /** Safe to call for every page; only a new chapter is sent. */
    fun reading(manga: Manga, chapter: Chapter) {
        val s = settings.state.value
        if (!s.discord || s.secret(manga) || manga.adult || !available) return
        if (now == manga.id to chapter.id) return
        if (now?.first != manga.id) since = System.currentTimeMillis()
        now = manga.id to chapter.id
        job?.cancel()
        job = scope.launch {
            // Discord drops what comes faster than every 15 seconds.
            delay((sentAt + 15_000 - System.currentTimeMillis()).coerceIn(1_000, 15_000))
            send(activity(manga, chapter, s.discordPrivate))
        }
    }

    fun stop() {
        if (now == null) return
        now = null
        job?.cancel()
        job = scope.launch {
            // Going from one chapter's page to the title and back should not flicker.
            delay(4_000)
            lock.withLock {
                line?.let { runCatching { it.connection.sendFrame(frame(null)); it.connection.disconnect() }; runCatching { app.unbindService(it.service) } }
                line = null
            }
        }
    }

    private fun activity(m: Manga, c: Chapter, private: Boolean) = buildJsonObject {
        put("name", "Komanoki")
        put("type", 3)
        put("details", if (private) "Reading" else m.title.take(128).padEnd(2))
        if (!private) put("state", c.name.take(128).padEnd(2))
        putJsonObject("timestamps") { put("start", since) }
        val cover = m.cover?.takeIf { !private && it.startsWith("https://") && it.length <= 256 }
        if (cover != null) putJsonObject("assets") { put("large_image", cover); put("large_text", m.title.take(128).padEnd(2)) }
        val page = m.publicUrl?.takeIf { !private && it.startsWith("https://") && it.length <= 512 }
        if (page != null) putJsonArray("buttons") { addJsonObject { put("label", "Open the title"); put("url", page) } }
    }

    private fun frame(activity: kotlinx.serialization.json.JsonObject?) = buildJsonObject {
        put("cmd", "SET_ACTIVITY")
        putJsonObject("args") { put("pid", 0); put("activity", activity ?: JsonNull) }
        put("nonce", UUID.randomUUID().toString())
    }.toString()

    private suspend fun send(activity: kotlinx.serialization.json.JsonObject) = lock.withLock {
        val to = line ?: connect() ?: return@withLock
        if (runCatching { to.connection.sendFrame(frame(activity)) }.isFailure) { drop(to); return@withLock }
        sentAt = System.currentTimeMillis()
    }

    private fun drop(old: Line) { runCatching { app.unbindService(old.service) }; if (line === old) line = null }

    private suspend fun connect(): Line? {
        if (System.currentTimeMillis() - triedAt < 30_000) return null
        triedAt = System.currentTimeMillis()
        val binder = CompletableDeferred<IBinder?>()
        val service = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, b: IBinder?) { binder.complete(b) }
            override fun onServiceDisconnected(name: ComponentName?) { binder.complete(null); line?.let(::drop) }
            override fun onNullBinding(name: ComponentName?) { binder.complete(null) }
        }
        fun close() { runCatching { app.unbindService(service) } }
        val bound = runCatching { app.bindService(Intent(SERVICE).setPackage(PACKAGE), service, Context.BIND_AUTO_CREATE) }.getOrDefault(false)
        val b = if (bound) withTimeoutOrNull(5_000) { binder.await() } else null
        if (b == null) { close(); return null }
        val ready = CompletableDeferred<Boolean>()
        val callback = object : IDiscordRpcCallback.Stub() {
            override fun onFrame(frame: String?) {
                val event = runCatching { Json.parseToJsonElement(frame.orEmpty()).jsonObject["evt"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                if (event == "READY") ready.complete(true) else if (event == "ERROR") ready.complete(false)
            }
            override fun onClose(code: Int, reason: String?) { ready.complete(false); line?.let(::drop) }
        }
        val connection = runCatching { IDiscordRpcService.Stub.asInterface(b).connect(BuildConfig.DISCORD_ID.toLong(), "1", callback) }.getOrNull()
        if (connection == null || withTimeoutOrNull(5_000) { ready.await() } != true) { close(); return null }
        return Line(service, connection).also { line = it }
    }

    private companion object {
        const val PACKAGE = "com.discord"
        const val SERVICE = "com.discord.socialsdk.rpc.IDiscordRpcService"
    }
}
