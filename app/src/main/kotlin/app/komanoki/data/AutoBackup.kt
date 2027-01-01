package app.komanoki.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.edit
import eu.kanade.tachiyomi.network.await
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Backups nobody has to think of: into a folder, to a Telegram chat of one's own, or both. */
class AutoBackup(private val app: Context, private val settings: Settings, private val backup: Backup, private val secrets: SharedPreferences, private val http: () -> OkHttpClient) {
    var bot: String
        get() = secrets.getString("telegram_bot", "").orEmpty()
        set(v) = secrets.edit { putString("telegram_bot", v.trim()) }
    var chat: String
        get() = secrets.getString("telegram_chat", "").orEmpty()
        set(v) = secrets.edit { putString("telegram_chat", v.trim()) }
    val telegram get() = bot.isNotEmpty() && chat.isNotEmpty()

    suspend fun run(): String = withContext(Dispatchers.IO) {
        val s = settings.state.value
        if (s.backupFolder.isEmpty() && !telegram) error("Choose a folder first")
        val bytes = ByteArrayOutputStream().also { backup.write(it) }.toByteArray()
        val name = "komanoki-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm"))}.json"
        if (s.backupFolder.isNotEmpty()) toFolder(Uri.parse(s.backupFolder), name, bytes, s.backupKeep)
        if (telegram) send(name, bytes)
        settings.update { copy(backupAt = System.currentTimeMillis()) }
        "Backed up"
    }

    private fun toFolder(tree: Uri, name: String, bytes: ByteArray, keep: Int) {
        val resolver = app.contentResolver
        val id = DocumentsContract.getTreeDocumentId(tree)
        val file = DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id), "application/json", name) ?: error("Could not write to the folder")
        resolver.openOutputStream(file, "wt")!!.use { it.write(bytes) }
        // Only files with our own naming are ever cleared away.
        val ours = Regex("""komanoki-\d{4}-\d\d-\d\d-\d{4}( \(\d+\))?\.json""")
        val old = ArrayList<Pair<String, String>>()
        resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            while (it.moveToNext()) if (ours.matches(it.getString(1).orEmpty())) old += it.getString(1) to it.getString(0)
        }
        old.sortedByDescending { it.first }.drop(keep.coerceAtLeast(1)).forEach { runCatching { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, it.second)) } }
    }

    private suspend fun call(method: String, body: MultipartBody) {
        http().newCall(Request.Builder().url("https://api.telegram.org/bot$bot/$method").post(body).build()).await().use { r ->
            if (!r.isSuccessful) error("Telegram: " + (runCatching { Json.parseToJsonElement(r.body.string()).jsonObject["description"]?.jsonPrimitive?.contentOrNull }.getOrNull() ?: "error ${r.code}"))
        }
    }

    private suspend fun send(name: String, bytes: ByteArray) = call(
        "sendDocument", MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("chat_id", chat).addFormDataPart("document", name, bytes.toRequestBody("application/json".toMediaType())).build(),
    )

    suspend fun test() = call("sendMessage", MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("chat_id", chat).addFormDataPart("text", "Komanoki can reach this chat. Backups will arrive here.").build())
}
