package app.komanoki.ui.track

import app.komanoki.ui.TrackedKey
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Update
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Chapter
import app.komanoki.data.Manga
import app.komanoki.data.Track
import app.komanoki.data.TrackStatus
import app.komanoki.data.friendly
import app.komanoki.extension.Offer
import app.komanoki.track.Hit
import app.komanoki.track.Login
import app.komanoki.track.Tracker
import app.komanoki.track.Trackers
import app.komanoki.ui.Go
import app.komanoki.ui.TrackersKey
import app.komanoki.ui.components.Artwork
import app.komanoki.ui.components.BackButton
import app.komanoki.ui.components.ChoiceStrip
import app.komanoki.ui.components.Confirm
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SearchField
import app.komanoki.ui.components.SubPage
import app.komanoki.ui.components.SwitchLine
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.Tool
import app.komanoki.ui.theme.LocalSettings
import eu.kanade.tachiyomi.network.HttpException
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Composable
fun TrackersScreen(go: Go) {
    val c = LocalContainer.current
    val accounts by c.trackers.accounts.collectAsStateWithLifecycle()
    val s = LocalSettings.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf<Tracker?>(null) }
    var leave by remember { mutableStateOf<Tracker?>(null) }
    SubPage("Trackers", go.back, snackbar = snackbar) {
        item { Text("Connect a service and Komanoki keeps your list there up to date as you read.", Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        val all = c.trackers.all
        itemsIndexed(all, key = { _, t -> t.id }) { i, t ->
            val account = accounts[t.id]
            Line(
                t.name, i, all.size, body = account?.let { "Connected as ${it.user.ifEmpty { "you" }}" } ?: "Not connected", lead = { Letter(t.name, account != null) },
                trail = { if (account != null) Symbol(R.drawable.ic_check, "Connected") },
            ) { if (account != null) leave = t else open = t }
        }
        item { Box(Modifier.height(12.dp)) }
        item { Line("Tracked titles", icon = R.drawable.ic_format_list, body = "Everything you follow, by service and status") { go.to(TrackedKey) } }
        item { Box(Modifier.height(12.dp)) }
        item { SwitchLine("Update progress after reading", s.trackOnRead, 0, 2) { v -> c.settings.update { copy(trackOnRead = v) } } }
        item { SwitchLine("Offer tracking for new titles", s.trackOnAdd, 1, 2) { v -> c.settings.update { copy(trackOnAdd = v) } } }
    }
    open?.let { t -> ConnectDialog(t, { open = null }) { scope.launch { snackbar.showSnackbar(it) } } }
    leave?.let { t -> ServiceSheet(t) { leave = null } }
}

/** What can be done with a connected service. */
@Composable
private fun ServiceSheet(t: Tracker, close: () -> Unit) {
    val c = LocalContainer.current
    val state by c.exchange.state.collectAsStateWithLifecycle()
    val mine = state?.takeIf { it.service == t.id }
    val busy = state?.running == true
    var ask by remember { mutableStateOf<Int?>(null) }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(4.dp)) {
            Text(t.name, Modifier.padding(8.dp), style = MaterialTheme.typography.headlineSmallEmphasized)
            if (mine != null) {
                if (mine.running) { if (mine.total == 0) LinearWavyProgressIndicator(Modifier.fillMaxWidth().padding(8.dp)) else LinearWavyProgressIndicator({ mine.done / mine.total.toFloat() }, Modifier.fillMaxWidth().padding(8.dp)) }
                Text(
                    mine.error ?: if (mine.total == 0) (if (mine.running) "Reading the list" else "Everything is connected already") else "${mine.done} of ${mine.total} looked at, ${mine.hits} matched",
                    Modifier.padding(8.dp), color = if (mine.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (mine?.running == true) Line("Stop", icon = R.drawable.ic_stop) { c.exchange.stop() }
            else {
                val n = if (t.lists) 3 else 2
                if (t.lists) Line("Bring my list here", 0, n, R.drawable.ic_download, "Finds your titles in your sources and saves them, with your progress", enabled = !busy) { ask = 0 }
                Line("Put my library there", n - 2, n, R.drawable.ic_upload_file, "Adds your saved titles to your list on ${t.name}", enabled = !busy) { ask = 1 }
                Line("Disconnect", n - 1, n, R.drawable.ic_close, "Your list there stays as it is") { ask = 2 }
            }
            if (mine != null && mine.missed.isNotEmpty()) {
                Text("No sure match. Add these by hand from their pages:", Modifier.padding(8.dp, 12.dp, 8.dp, 4.dp), style = MaterialTheme.typography.titleSmall)
                Text(mine.missed.take(60).joinToString("\n") + if (mine.missed.size > 60) "\nand ${mine.missed.size - 60} more" else "", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    when (ask) {
        0 -> Confirm("Bring your list here?", "Every title on your ${t.name} list is searched in your sources. A long list takes a while; you can leave this page.", "Bring it", close = { ask = null }) { c.exchange.bring(t) }
        1 -> Confirm("Change your list on ${t.name}?", "Titles of your library that are not connected yet are added to your list there. Where both sides know a title, the further progress wins.", "Add them", close = { ask = null }) { c.exchange.send(t) }
        2 -> Confirm("Disconnect ${t.name}?", "Your list there stays as it is.", "Disconnect", close = { ask = null }) { c.trackers.setAccount(t.id, null); close() }
    }
}

@Composable
fun Letter(name: String, on: Boolean) = Box(
    Modifier.size(40.dp).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, MaterialShapes.Cookie9Sided.toShape()), Alignment.Center,
) { Text(name.take(1), color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMediumEmphasized) }

@Composable
private fun ConnectDialog(t: Tracker, close: () -> Unit, say: (String) -> Unit) {
    val c = LocalContainer.current
    val links = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var a by rememberSaveable { mutableStateOf(if (t.login == Login.Browser) c.trackers.client(t.id) else "") }
    var b by rememberSaveable { mutableStateOf(if (t.secretToo) c.trackers.secret(t.id) else "") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val builtIn = t.login == Login.Browser && c.trackers.client(t.id).isNotEmpty() && !t.secretToo
    LaunchedEffect(Unit) { if (builtIn) { runCatching { links.openUri(t.authUrl()) }; close() } }
    if (builtIn) return
    AlertDialog(
        close, title = { Text("Connect ${t.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                when (t.login) {
                    Login.Browser -> {
                        Text("${t.name} only talks to registered apps. Registering is free and takes a minute: create one on their page, enter this as the redirect address, then paste the client ID it gives you.")
                        SelectionContainer { Text("komanoki://track/${t.id}", fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.primary) }
                        TextButton({ links.openUri(t.setupUrl) }, shapes = ButtonDefaults.shapes()) { Text("Open their page") }
                        OutlinedTextField(a, { a = it }, label = { Text("Client ID") }, singleLine = true, shape = MaterialTheme.shapes.large)
                        if (t.secretToo) OutlinedTextField(b, { b = it }, label = { Text("Client secret") }, singleLine = true, shape = MaterialTheme.shapes.large)
                    }
                    Login.Password -> {
                        Text("Your password goes to ${t.name} only and is not kept.")
                        OutlinedTextField(a, { a = it }, label = { Text(if (t.id == 3) "Email or name" else "User name") }, singleLine = true, shape = MaterialTheme.shapes.large)
                        OutlinedTextField(b, { b = it }, label = { Text("Password") }, singleLine = true, shape = MaterialTheme.shapes.large, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    }
                    Login.Token -> {
                        Text("Create an access token on their page and paste it here.")
                        TextButton({ links.openUri(t.setupUrl) }, shapes = ButtonDefaults.shapes()) { Text("Open their page") }
                        OutlinedTextField(b, { b = it }, label = { Text("Access token") }, singleLine = true, shape = MaterialTheme.shapes.large)
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button({
                scope.launch {
                    busy = true
                    error = try {
                        if (t.login == Login.Browser) { c.trackers.setClient(t.id, a, b); links.openUri(t.authUrl()) } else { t.signIn(a.trim(), b); say("Connected to ${t.name}") }
                        null
                    } catch (e: Exception) {
                        if (e is HttpException && e.code in 400..403) "${t.name} did not accept that" else e.friendly()
                    }
                    busy = false
                    if (error == null) close()
                }
            }, ButtonDefaults.shapes(), enabled = !busy && (a.isNotBlank() || t.login == Login.Token) && (b.isNotBlank() || (t.login == Login.Browser && !t.secretToo))) { Text("Connect") }
        },
        dismissButton = { TextButton(close, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
    )
}

/** The title's entries on every connected service. */
@Composable
fun TrackSheet(manga: Manga, go: Go, close: () -> Unit) {
    val c = LocalContainer.current
    val accounts by c.trackers.accounts.collectAsStateWithLifecycle()
    val tracks by remember(manga.id) { c.db.tracks().observe(manga.id) }.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf<Tracker?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { c.trackers.refresh(manga.id) }
    fun attempt(block: suspend () -> Unit) = scope.launch { error = try { block(); null } catch (e: CancellationException) { throw e } catch (e: Exception) { e.friendly() } }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(8.dp)) {
            val finding = search
            if (finding != null) {
                Finder(finding, manga, { search = null }) { hit -> attempt { c.trackers.link(manga, finding, hit); search = null } }
            } else {
                Text("Tracking", style = MaterialTheme.typography.headlineSmallEmphasized)
                if (accounts.isEmpty()) Message(R.drawable.ic_sync, "No service connected", "Connect AniList, MyAnimeList, Kitsu or another to follow this title there.", action = "Connect one", onAction = { close(); go.to(TrackersKey) })
                c.trackers.all.filter { it.id in accounts }.forEach { t ->
                    val track = tracks.firstOrNull { it.service == t.id }
                    if (track == null) Line(t.name, lead = { Letter(t.name, false) }, body = "Add this title", trail = { Symbol(R.drawable.ic_add) }) { search = t }
                    else TrackCard(t, track, { attempt { c.trackers.save(it) } }) { there -> attempt { if (there) t.delete(track); c.db.tracks().delete(manga.id, t.id) } }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

@Composable
private fun TrackCard(t: Tracker, track: Track, save: (Track) -> Unit, remove: (Boolean) -> Unit) {
    val links = LocalUriHandler.current
    var menu by remember { mutableStateOf(false) }
    var gone by remember { mutableStateOf(false) }
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Row(Modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Letter(t.name, true)
                Column(Modifier.weight(1f)) {
                    Text(track.title, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(if (track.pending) "${t.name} · waiting to be sent" else t.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Tool(R.drawable.ic_open_in_new, "Open on ${t.name}") { links.openUri(track.url) }
                Tool(R.drawable.ic_delete, "Stop tracking on ${t.name}") { gone = true }
            }
            ChoiceStrip(TrackStatus.entries, track.status, { save(track.copy(status = it, finishedAt = if (it == TrackStatus.Completed && track.finishedAt == 0L) System.currentTimeMillis() else track.finishedAt)) }, { it.label })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Chapter", Modifier.weight(1f))
                FilledTonalIconButton({ save(track.copy(progress = (track.progress.toInt() - 1).coerceAtLeast(0).toFloat())) }, IconButtonDefaults.shapes()) { Symbol(R.drawable.ic_keyboard_arrow_down, "One less") }
                Text("${track.progress.toInt()}" + if (track.total > 0) " of ${track.total}" else "", Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.titleMediumEmphasized)
                FilledTonalIconButton({ save(track.copy(progress = track.progress.toInt() + 1f)) }, IconButtonDefaults.shapes()) { Symbol(R.drawable.ic_keyboard_arrow_up, "One more") }
            }
            var score by remember(track.score) { mutableFloatStateOf(track.score / 10f) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (score == 0f) "No score" else "Score ${"%.1f".format(score)}", Modifier.width(96.dp))
                Slider(score, { score = it }, Modifier.weight(1f).semantics { contentDescription = "Score" }, valueRange = 0f..10f, steps = 19, onValueChangeFinished = { save(track.copy(score = (score * 10).roundToInt())) })
            }
        }
    }
    if (gone) AlertDialog(
        { gone = false }, title = { Text("Stop tracking?") }, text = { Text("Remove it here only, or from your list on ${t.name} too?") },
        confirmButton = { Button({ gone = false; remove(true) }, shapes = ButtonDefaults.shapes()) { Text("From both") } },
        dismissButton = { TextButton({ gone = false; remove(false) }, shapes = ButtonDefaults.shapes()) { Text("Only here") } },
    )
}

@Composable
private fun Finder(t: Tracker, manga: Manga, back: () -> Unit, pick: (Hit) -> Unit) {
    var text by rememberSaveable { mutableStateOf(manga.title) }
    var asked by remember { mutableStateOf(manga.title) }
    val hits by produceState<Result<List<Hit>>?>(null, asked) { value = null; value = runCatching { t.search(asked, manga.novel) } }
    SearchField(text, { text = it }, "Search ${t.name}", onSearch = { asked = text }, lead = { BackButton(back) })
    val now = hits
    when {
        now == null -> Box(Modifier.fillMaxWidth().height(200.dp), Alignment.Center) { LoadingIndicator(Modifier.size(56.dp)) }
        now.isFailure -> Message(R.drawable.ic_cloud_off, "${t.name} did not answer", now.exceptionOrNull()!!.friendly())
        now.getOrThrow().isEmpty() -> Message(R.drawable.ic_search, "Not found", "Try the original or a shorter name.")
        else -> Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            val list = now.getOrThrow()
            list.forEachIndexed { i, h ->
                Line(h.title, i, list.size, body = listOf(h.about, if (h.total > 0) "${h.total} chapters" else "").filter { it.isNotEmpty() }.joinToString(" · "), lead = { Artwork(0, h.cover, Modifier.width(48.dp).aspectRatio(0.7f).clip(MaterialTheme.shapes.medium)) }) { pick(h) }
            }
        }
    }
}
