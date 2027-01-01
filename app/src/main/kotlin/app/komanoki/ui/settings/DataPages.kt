package app.komanoki.ui.settings

import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import app.komanoki.Container
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.AppSettings
import app.komanoki.data.ImageService
import app.komanoki.data.friendly
import app.komanoki.net.ProxyKind
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.Tool
import app.komanoki.ui.theme.LocalSettings
import app.komanoki.work.SyncWorker
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** The name people know a picked folder by. */
fun folderName(uri: String): String = Uri.decode(uri).substringAfterLast(':').ifEmpty { "Chosen folder" }

/** Opens Android's folder picker and keeps the right to use what was chosen. */
@Composable
fun rememberFolderPicker(onFolder: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            onFolder(uri.toString())
        }
    }
    return { launcher.launch(null) }
}

/** A dialog with a few fields and one action that may fail. */
@Composable
private fun Form(title: String, action: String, ready: Boolean, close: () -> Unit, run: suspend () -> Unit, extra: @Composable (() -> Unit)? = null, fields: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        close, title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                fields()
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button({ scope.launch { busy = true; error = try { run(); null } catch (e: Exception) { e.friendly() }; busy = false; if (error == null) close() } }, ButtonDefaults.shapes(), enabled = ready && !busy) { Text(action) }
        },
        dismissButton = { Row { extra?.invoke(); TextButton(close, shapes = ButtonDefaults.shapes()) { Text("Cancel") } } },
    )
}

@Composable
private fun Field(value: String, label: String, hint: String? = null, secret: Boolean = false, number: Boolean = false, set: (String) -> Unit) = OutlinedTextField(
    value, set, label = { Text(label) }, placeholder = hint?.let { { Text(it) } }, singleLine = true, shape = MaterialTheme.shapes.large,
    visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
    keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else if (secret) KeyboardType.Password else KeyboardType.Text),
)

@Composable
fun ProxyLine(s: AppSettings, say: (String) -> Unit) {
    val c = LocalContainer.current
    var open by remember { mutableStateOf(false) }
    Line("Proxy", 1, 3, R.drawable.ic_hub, if (s.proxyKind == ProxyKind.None) "None" else "${s.proxyKind.label} · ${s.proxyHost}:${s.proxyPort}") { open = true }
    if (!open) return
    var kind by rememberSaveable { mutableStateOf(s.proxyKind) }
    var host by rememberSaveable { mutableStateOf(s.proxyHost) }
    var port by rememberSaveable { mutableStateOf(s.proxyPort.toString()) }
    var user by rememberSaveable { mutableStateOf(s.proxyUser) }
    var password by remember { mutableStateOf(c.secrets.getString("proxy_password", "").orEmpty()) }
    val ok = kind == ProxyKind.None || (host.isNotBlank() && port.toIntOrNull() in 1..65535)
    Form("Proxy", "Save", ok, { open = false }, {
        val before = c.settings.state.value
        val old = c.secrets.getString("proxy_password", "").orEmpty()
        c.secrets.edit { putString("proxy_password", password) }
        c.settings.update { copy(proxyKind = kind, proxyHost = host.trim(), proxyPort = port.toIntOrNull() ?: 8080, proxyUser = user.trim()) }
        // Open connections still go the old way.
        withContext(Dispatchers.IO) { c.network.client.connectionPool.evictAll() }
        if (kind != ProxyKind.None) try {
            withTimeout(15_000) { withContext(Dispatchers.IO) { c.network.client.newCall(GET("https://api.github.com/zen")).awaitSuccess().close() } }
        } catch (e: Exception) {
            c.secrets.edit { putString("proxy_password", old) }
            c.settings.update { copy(proxyKind = before.proxyKind, proxyHost = before.proxyHost, proxyPort = before.proxyPort, proxyUser = before.proxyUser) }
            error("The proxy did not work, so nothing was changed. ${e.friendly()}")
        }
        say(if (kind == ProxyKind.None) "Connecting directly" else "The proxy works")
    }) {
        Choice(ProxyKind.entries, kind, { kind = it }, { it.label })
        if (kind != ProxyKind.None) {
            Field(host, "Address") { host = it }
            Field(port, "Port", number = true) { port = it.filter(Char::isDigit).take(5) }
            Field(user, "User name, if needed") { user = it }
            Field(password, "Password", secret = true) { password = it }
            Text("It is tried before it is saved. Pages opened in the built-in browser do not use it.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun ImageServerLine(s: AppSettings) {
    val c = LocalContainer.current
    if (s.imageService != ImageService.Own) return
    var open by remember { mutableStateOf(false) }
    Line("My image server", icon = R.drawable.ic_dns, body = s.imageServer.ifEmpty { "No address yet, so wsrv.nl is used" }) { open = true }
    if (!open) return
    var text by rememberSaveable { mutableStateOf(s.imageServer) }
    Form("My image server", "Save", text.trim().toHttpUrlOrNull() != null, { open = false }, { c.settings.update { copy(imageServer = text.trim()) } }) { Field(text, "Address", "https://images.example.org/") { text = it } }
}

@Composable
fun TelegramLine(i: Int, n: Int, say: (String) -> Unit) {
    val c = LocalContainer.current
    var open by remember { mutableStateOf(false) }
    var on by remember { mutableStateOf(c.autoBackup.telegram) }
    Line("Send to Telegram", i, n, R.drawable.ic_share, if (on) "To your own chat" else "Through a bot of your own") { open = true }
    if (!open) return
    var bot by rememberSaveable { mutableStateOf(c.autoBackup.bot) }
    var chat by rememberSaveable { mutableStateOf(c.autoBackup.chat) }
    Form("Send backups to Telegram", "Test and save", bot.isNotBlank() && chat.isNotBlank(), { open = false }, {
        val old = c.autoBackup.bot to c.autoBackup.chat
        c.autoBackup.bot = bot; c.autoBackup.chat = chat
        try { c.autoBackup.test() } catch (e: Exception) { c.autoBackup.bot = old.first; c.autoBackup.chat = old.second; throw e }
        on = true
        say("A test message is in your chat")
    }, if (on) ({ TextButton({ c.autoBackup.bot = ""; c.autoBackup.chat = ""; on = false; open = false }, shapes = ButtonDefaults.shapes()) { Text("Stop") } }) else null) {
        Text("Create a bot with @BotFather, send your bot a message, then enter its token and your chat number (@userinfobot tells you). The backup holds your library and history.", style = MaterialTheme.typography.bodyMedium)
        Field(bot, "Bot token", secret = true) { bot = it }
        Field(chat, "Chat number") { chat = it }
    }
}

@Composable
fun KotatsuSyncLine(say: (String) -> Unit) {
    val c = LocalContainer.current
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf(c.kotatsu.account) }
    var busy by remember { mutableStateOf(false) }
    fun sync() { busy = true; c.scope.launch { say(try { c.kotatsu.sync() } catch (e: Exception) { e.friendly() }); busy = false } }
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        if (account.isEmpty()) Line("Kotatsu sync server", icon = R.drawable.ic_dns, body = "Keep in step with Kotatsu through a server of your own") { open = true }
        else {
            Line("Sync with Kotatsu now", 0, 2, R.drawable.ic_sync, if (busy) "Syncing" else if (c.kotatsu.syncedAt == 0L) account else "$account · ${DateUtils.getRelativeTimeSpanString(c.kotatsu.syncedAt)}", enabled = !busy) { sync() }
            Line("Sign out of the server", 1, 2, R.drawable.ic_close, Uri.parse(c.kotatsu.server).host) { c.kotatsu.signOut(); account = ""; SyncWorker.schedule(context) }
        }
    }
    if (!open) return
    var server by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Form("Kotatsu sync server", "Sign in", server.isNotBlank() && email.isNotBlank() && password.isNotEmpty(), { open = false }, {
        c.kotatsu.signIn(server, email, password)
        account = c.kotatsu.account
        SyncWorker.schedule(context)
        sync()
    }) {
        Text("For people who run the Kotatsu sync server. Titles from sources both apps know are shared, with shelves and your place. Removing a title here does not remove it there.", style = MaterialTheme.typography.bodyMedium)
        Field(server, "Server address", "https://sync.example.org") { server = it }
        Field(email, "Email") { email = it }
        Field(password, "Password", secret = true) { password = it }
        if (server.trim().startsWith("http://")) Text("This address is not encrypted, so others on the network could read the password.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun WatchedFolders(say: (String) -> Unit) {
    val c = LocalContainer.current
    val s = LocalSettings.current
    var busy by remember { mutableStateOf(false) }
    fun scan() { busy = true; c.scope.launch { val n = c.folders.scan(c); busy = false; say(if (n == 0) "Nothing new in your folders" else if (n == 1) "1 file added" else "$n files added") } }
    val pick = rememberFolderPicker { f -> c.settings.update { copy(watched = (watched + f).distinct()) }; scan() }
    val n = s.watched.size + if (s.watched.isEmpty()) 1 else 2
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        s.watched.forEachIndexed { i, f ->
            Line(folderName(f), i, n, R.drawable.ic_folder, trail = { Tool(R.drawable.ic_close, "Stop watching ${folderName(f)}") { c.settings.update { copy(watched = watched - f) } } }) { scan() }
        }
        if (s.watched.isNotEmpty()) Line(if (busy) "Looking" else "Look for new files now", n - 2, n, R.drawable.ic_refresh, enabled = !busy) { scan() }
        Line("Watch a folder", n - 1, n, R.drawable.ic_add, "New books and comics in it are added when Komanoki starts") { pick() }
    }
}

/** What each kind of stored file takes up. */
class Store(val name: String, val body: String, val icon: Int, val size: Long, val clear: (suspend () -> Unit)?)

suspend fun stores(c: Container): List<Store> = withContext(Dispatchers.IO) {
    fun java.io.File.weigh() = walkBottomUp().filter { it.isFile }.sumOf { it.length() }
    fun java.io.File.empty() = listFiles().orEmpty().forEach { it.deleteRecursively() }
    val cache = c.app.cacheDir
    listOf(
        Store("Cached images", "Covers and pages seen lately", R.drawable.ic_image, c.diskCache.size) { c.diskCache.clear(); c.imageLoader.memoryCache?.clear() },
        Store("Half-loaded pages", "Continue where a slow line stopped", R.drawable.ic_data_saver, c.files.partial.weigh()) { c.files.partial.empty() },
        Store("Answers from websites", "Lists and details", R.drawable.ic_public, cache.resolve("network_cache").weigh()) { c.network.client.cache?.evictAll() },
        Store("Translations", "Made again when needed", R.drawable.ic_translate, cache.resolve("translations").weigh()) { cache.resolve("translations").empty() },
    )
}
