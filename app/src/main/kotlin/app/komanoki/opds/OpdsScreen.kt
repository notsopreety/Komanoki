package app.komanoki.opds

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.friendly
import app.komanoki.ui.Go
import app.komanoki.ui.ServerKey
import app.komanoki.ui.components.Confirm
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SearchField
import app.komanoki.ui.components.SubPage
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.Tool
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ServersScreen(go: Go) {
    val c = LocalContainer.current
    val servers by c.opds.servers.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf<BookServer?>(null) }
    var drop by remember { mutableStateOf<BookServer?>(null) }
    SubPage("Book catalogues", go.back) {
        item { Text("Browse and download from OPDS servers: your own Calibre, Kavita or Komga, or public libraries.", Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        itemsIndexed(servers, key = { _, s -> s.id }) { i, s ->
            Line(s.name, i, servers.size, R.drawable.ic_local_library, Uri.parse(s.url).host, trail = {
                Row {
                    Tool(R.drawable.ic_edit, "Edit ${s.name}") { edit = s }
                    Tool(R.drawable.ic_delete, "Remove ${s.name}") { drop = s }
                }
            }) { go.to(ServerKey(s.id)) }
        }
        item { Box(Modifier.height(12.dp)) }
        item { Line("Add a catalogue", icon = R.drawable.ic_add) { edit = BookServer("", "", "") } }
    }
    edit?.let { s -> ServerDialog(s, { edit = null }) { c.opds.save(it) } }
    drop?.let { s -> Confirm("Remove ${s.name}?", "Books you already downloaded stay.", "Remove", close = { drop = null }) { c.opds.remove(s.id) } }
}

@Composable
private fun ServerDialog(old: BookServer, close: () -> Unit, save: (BookServer) -> Unit) {
    var name by rememberSaveable { mutableStateOf(old.name) }
    var url by rememberSaveable { mutableStateOf(old.url) }
    var user by rememberSaveable { mutableStateOf(old.user) }
    var password by rememberSaveable { mutableStateOf(old.password) }
    val address = url.trim().let { if (it.isEmpty() || "://" in it) it else "https://$it" }
    AlertDialog(
        close, title = { Text(if (old.id.isEmpty()) "Add a catalogue" else "Edit") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, shape = MaterialTheme.shapes.large)
                OutlinedTextField(url, { url = it }, label = { Text("Address") }, placeholder = { Text("https://server/opds") }, singleLine = true, shape = MaterialTheme.shapes.large)
                OutlinedTextField(user, { user = it }, label = { Text("User name, if needed") }, singleLine = true, shape = MaterialTheme.shapes.large)
                OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true, shape = MaterialTheme.shapes.large, visualTransformation = PasswordVisualTransformation())
                if (password.isNotEmpty() && address.startsWith("http://")) Text("This address is not encrypted, so others on the network could read the password.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button({ save(old.copy(name = name.trim().ifEmpty { Uri.parse(address).host ?: "Catalogue" }, url = address, user = user.trim(), password = password)); close() }, ButtonDefaults.shapes(), enabled = Uri.parse(address).host != null) { Text("Save") } },
        dismissButton = { TextButton(close, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
    )
}

@Composable
fun ServerScreen(id: String, go: Go) {
    val c = LocalContainer.current
    val server = remember(id) { c.opds.servers.value.firstOrNull { it.id == id } } ?: return
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val path = remember { mutableStateListOf(server.url) }
    var words by rememberSaveable { mutableStateOf("") }
    var sought by remember { mutableStateOf<String?>(null) }
    var feed by remember { mutableStateOf<Feed?>(null) }
    val entries = remember { mutableStateListOf<ShelfEntry>() }
    var next by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var round by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf<ShelfEntry?>(null) }
    LaunchedEffect(path.last(), sought, round) {
        error = null
        val before = feed
        feed = null
        entries.clear()
        try {
            val q = sought
            // The search link may stand only on the first page.
            val f = if (q == null) c.opds.feed(server, path.last()) else c.opds.search(server, before?.takeIf { it.search != null } ?: c.opds.feed(server, server.url), q)
            entries += f.entries.distinctBy { it.id + it.title }
            next = f.next
            feed = f
        } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.friendly() }
    }
    BackHandler(path.size > 1 || sought != null) { if (sought != null) { sought = null; words = "" } else path.removeAt(path.lastIndex) }
    SubPage(feed?.title?.ifEmpty { null } ?: server.name, go.back, snackbar = snackbar) {
        item(key = "find") { SearchField(words, { words = it; if (it.isEmpty()) sought = null }, "Search ${server.name}", Modifier.padding(bottom = 8.dp), { if (words.isNotBlank()) sought = words.trim() }) }
        when {
            error != null -> item(key = "error") { Message(R.drawable.ic_cloud_off, "The catalogue did not answer", error!!, action = "Try again", onAction = { round++ }) }
            feed == null -> item(key = "loading") { Loading(Modifier.height(320.dp)) }
            entries.isEmpty() -> item(key = "none") { Message(R.drawable.ic_search, "Nothing here", "This shelf holds nothing Komanoki can open.") }
            else -> {
                itemsIndexed(entries, key = { i, e -> "$i${e.id}" }) { i, e ->
                    Line(e.title, i, entries.size, body = e.authors.ifEmpty { e.about?.take(120) }, lead = {
                        if (e.files.isEmpty() && e.cover == null) Symbol(R.drawable.ic_folder) else Picture(server, e.cover)
                    }) { if (e.files.isNotEmpty()) open = e else { sought = null; words = ""; path += e.folder!! } }
                }
                next?.let { url ->
                    item(key = "more$url") {
                        LaunchedEffect(url) {
                            runCatching { c.opds.feed(server, url) }.onSuccess { f -> val seen = entries.mapTo(HashSet()) { it.id + it.title }; entries += f.entries.filter { it.id + it.title !in seen }; next = f.next?.takeIf { it != url } }.onFailure { next = null }
                        }
                        Loading(Modifier.height(72.dp))
                    }
                }
            }
        }
    }
    open?.let { e -> BookSheet(server, e, { open = null }) { scope.launch { snackbar.showSnackbar(it) } } }
}

@Composable
private fun Picture(server: BookServer, url: String?, width: Int = 44) {
    val c = LocalContainer.current
    val picture by produceState<ImageBitmap?>(null, url) {
        value = if (url == null) null else withContext(Dispatchers.IO) {
            runCatching { c.opds.picture(server, url).let { BitmapFactory.decodeByteArray(it, 0, it.size, BitmapFactory.Options().apply { inSampleSize = if (it.size > 400_000) 4 else 1 }) }?.asImageBitmap() }.getOrNull()
        }
    }
    Box(Modifier.width(width.dp).aspectRatio(0.7f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest), Alignment.Center) {
        picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } ?: Symbol(R.drawable.ic_menu_book)
    }
}

@Composable
private fun BookSheet(server: BookServer, e: ShelfEntry, close: () -> Unit, say: (String) -> Unit) {
    val c = LocalContainer.current
    var progress by remember { mutableStateOf<Float?>(null) }
    ModalBottomSheet(close) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
            Picture(server, e.cover, 120)
            Text(e.title, style = MaterialTheme.typography.headlineSmallEmphasized)
            if (e.authors.isNotEmpty()) Text(e.authors, color = MaterialTheme.colorScheme.onSurfaceVariant)
            progress?.let { p -> LinearWavyProgressIndicator({ p }, Modifier.fillMaxWidth()) }
            e.files.distinctBy { it.kind }.forEachIndexed { i, f ->
                Line("Add as ${f.kind!!.uppercase()}", i, e.files.distinctBy { it.kind }.size, R.drawable.ic_download, enabled = progress == null) {
                    progress = 0f
                    // Goes on when the sheet closes.
                    c.scope.launch {
                        val result = try {
                            val file = c.opds.download(server, e, f) { progress = it }
                            try { c.addBooks(listOf(Uri.fromFile(file))) } finally { file.delete() }
                        } catch (x: Exception) { x.friendly() }
                        progress = null
                        say(result)
                        close()
                    }
                }
            }
            // Catalogues tell everything here, so it comes after the buttons.
            e.about?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 14, overflow = TextOverflow.Ellipsis) }
        }
    }
}
