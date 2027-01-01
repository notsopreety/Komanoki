package app.komanoki.ui.you

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.items
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.komanoki.App
import app.komanoki.BuildConfig
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Backup
import app.komanoki.data.Manga
import app.komanoki.data.News
import app.komanoki.data.Settings
import app.komanoki.data.friendly
import app.komanoki.extension.UpdateState
import app.komanoki.track.Trackers
import app.komanoki.ui.AboutKey
import app.komanoki.ui.CategoriesKey
import app.komanoki.ui.DownloadsKey
import app.komanoki.ui.Go
import app.komanoki.ui.NewsKey
import app.komanoki.ui.SettingsKey
import app.komanoki.ui.SettingsPageKey
import app.komanoki.ui.MarksKey
import app.komanoki.ui.StatsKey
import app.komanoki.ui.WrapKey
import app.komanoki.ui.TrackersKey
import app.komanoki.ui.UpdateKey
import app.komanoki.ui.browse.Pick
import app.komanoki.ui.components.Ask
import app.komanoki.ui.components.Backdrop
import app.komanoki.ui.components.Column720
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.MangaTile
import app.komanoki.ui.components.Markdown
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Page
import app.komanoki.ui.components.SearchField
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.SubPage
import app.komanoki.ui.components.SwitchLine
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.TileCells
import app.komanoki.ui.coverKey
import app.komanoki.ui.detail.Number
import app.komanoki.ui.settings.Group
import app.komanoki.ui.theme.LocalSettings
import app.komanoki.work.Downloads
import coil3.compose.AsyncImage
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Composable
fun YouScreen(go: Go) {
    val c = LocalContainer.current
    val s = LocalSettings.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val favourites by remember { c.db.manga().favourites() }.collectAsStateWithLifecycle(emptyList())
    val days by remember { c.db.stats().days() }.collectAsStateWithLifecycle(emptyList())
    val read by remember { c.db.chapters().readCount() }.collectAsStateWithLifecycle(0)
    val library by remember { c.db.manga().library() }.collectAsStateWithLifecycle(emptyList())
    val waiting by remember { c.downloads.queue.map { it.size } }.collectAsStateWithLifecycle(0)
    val update by c.updater.available.collectAsStateWithLifecycle()
    var rename by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val picture = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            runCatching {
                val file = context.filesDir.resolve("picture-${System.currentTimeMillis()}")
                context.contentResolver.openInputStream(uri)!!.use { input -> file.outputStream().use(input::copyTo) }
                File(c.settings.state.value.picture).takeIf { it.isFile }?.delete()
                c.settings.update { copy(picture = file.path) }
            }
        }
    }
    val list = rememberLazyListState()
    Page(veil = { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 40 }) { padding ->
        Box(Modifier.fillMaxSize()) {
            Backdrop(favourites.firstOrNull() ?: library.maxByOrNull { it.manga.lastReadAt }?.manga, Modifier.fillMaxWidth().height(320.dp))
            Column720 {
                LazyColumn(
                    Modifier.fillMaxSize(), list, contentPadding = PaddingValues(16.dp, padding.calculateTopPadding() + 24.dp, 16.dp, padding.calculateBottomPadding() + 24.dp),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    item {
                        Row(Arrangement.spacedBy(20.dp).let { Modifier.padding(bottom = 16.dp) }, Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
                            Box(
                                Modifier.size(96.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(MaterialTheme.colorScheme.primaryContainer)
                                    .clickable(onClickLabel = "Change picture") { picture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                Alignment.Center,
                            ) {
                                if (s.picture.isNotEmpty()) AsyncImage(File(s.picture), "Your picture", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                else Symbol(R.drawable.ic_person_fill, "Add a picture", Modifier.size(44.dp))
                            }
                            Column(Modifier.weight(1f).clickable(onClickLabel = "Change name") { rename = true }) {
                                Text(s.name.ifEmpty { "Reader" }, style = MaterialTheme.typography.headlineMediumEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (s.name.isEmpty()) "Tap to add your name" else "Every panel is a leaf", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    update?.let { r -> item { Line("Komanoki ${r.version} is ready", 0, 1, R.drawable.ic_update, "See what is new and install it") { go.to(UpdateKey) } } }
                    item {
                        Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
                            Number("${library.size}", "Titles", Modifier.weight(1f))
                            Number("$read", "Chapters", Modifier.weight(1f))
                            Number("${days.sumOf { it.seconds } / 3600} h", "Reading", Modifier.weight(1f))
                        }
                    }
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionTitle("Your top five", Modifier.weight(1f))
                            if (library.isNotEmpty()) TextButton({ picking = true }, shapes = ButtonDefaults.shapes()) { Text("Edit") }
                        }
                    }
                    item {
                        if (favourites.isEmpty()) Text("The stories you would save from a fire. Pick them with Edit.", Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            itemsIndexed(favourites, key = { _, m -> m.id }) { i, m -> MangaTile(m, { go.open(m, "top") }, Modifier.width(116.dp), coverKey("top", m.id), badge = "${i + 1}") }
                        }
                    }
                    item { Box(Modifier.height(12.dp)) }
                    val rows = listOf(
                        Row4(R.drawable.ic_download, "Downloads", if (waiting > 0) "$waiting waiting" else "Saved chapters") { go.to(DownloadsKey) },
                        Row4(R.drawable.ic_label, "Shelves", "Group your library") { go.to(CategoriesKey) },
                        Row4(R.drawable.ic_sync, "Trackers", "AniList, MyAnimeList, Kitsu and more") { go.to(TrackersKey) },
                        Row4(R.drawable.ic_bookmark, "Bookmarks", "Pages you marked while reading") { go.to(MarksKey) },
                        Row4(R.drawable.ic_local_library, "Reading stats", "Pages, time and streak") { go.to(StatsKey) },
                        Row4(R.drawable.ic_auto_awesome, "Your year", "Your reading as a story to share") { go.to(WrapKey) },
                        Row4(R.drawable.ic_cloud_sync, "Backup and sync", "Keep your library safe") { go.to(SettingsPageKey("data")) },
                        Row4(R.drawable.ic_newspaper, "News", "From the world of manga and anime") { go.to(NewsKey) },
                        Row4(R.drawable.ic_settings, "Settings", "Look, reader, privacy") { go.to(SettingsKey) },
                        Row4(R.drawable.ic_info, "About", "Version ${BuildConfig.VERSION_NAME}") { go.to(AboutKey) },
                    )
                    itemsIndexed(rows) { i, r -> Line(r.title, i, rows.size, r.icon, r.body, onClick = r.onClick) }
                    item { Box(Modifier.height(12.dp)) }
                    item { SwitchLine("Incognito", s.incognito, icon = R.drawable.ic_visibility_off, body = "Keep nothing about what you read from now on") { on -> c.settings.update { copy(incognito = on) } } }
                }
            }
        }
    }
    if (rename) Ask("Your name", "Name", s.name, close = { rename = false }) { n -> c.settings.update { copy(name = n) } }
    if (picking) FavouritePicker(library.map { it.manga }, favourites, { picking = false }) { list ->
        scope.launch { favourites.forEach { c.db.manga().setFavourite(it.id, 0) }; list.forEachIndexed { i, id -> c.db.manga().setFavourite(id, i + 1) } }
    }
}

private class Row4(val icon: Int, val title: String, val body: String, val onClick: () -> Unit)

@Composable
private fun FavouritePicker(library: List<Manga>, now: List<Manga>, close: () -> Unit, save: (List<Long>) -> Unit) {
    var picked by remember { mutableStateOf(now.map { it.id }) }
    var find by remember { mutableStateOf("") }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Your top five", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmallEmphasized)
                Button({ save(picked); close() }, shapes = ButtonDefaults.shapes()) { Text("Save ${picked.size} of 5") }
            }
            SearchField(find, { find = it }, "Find in your library", Modifier.padding(vertical = 12.dp))
            LazyVerticalGrid(TileCells, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(library.filter { it.title.contains(find, true) }, key = { it.id }) { m ->
                    val place = picked.indexOf(m.id)
                    MangaTile(m, { picked = if (place >= 0) picked - m.id else if (picked.size < 5) picked + m.id else picked }, badge = if (place >= 0) "${place + 1}" else null, selected = place >= 0)
                }
            }
        }
    }
}

@Composable
fun UpdateScreen(back: () -> Unit) {
    val c = LocalContainer.current
    val release by c.updater.available.collectAsStateWithLifecycle()
    val state by c.updater.state.collectAsStateWithLifecycle()
    var checking by remember { mutableStateOf(release == null) }
    var error by remember { mutableStateOf<String?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    LaunchedEffect(turn) {
        checking = true
        error = null
        try { c.updater.check(force = true) } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.friendly() }
        checking = false
    }
    SubPage("App update", back) {
        val r = release
        when {
            checking && r == null -> item { Loading(Modifier.height(320.dp)) }
            r == null -> item {
                if (error != null) Message(R.drawable.ic_cloud_off, "Could not check", error!!, action = "Try again", onAction = { turn++ })
                else Message(R.drawable.ic_verified, "You are up to date", "Komanoki ${BuildConfig.VERSION_NAME} is the newest version.", action = "Check again", onAction = { turn++ })
            }
            else -> {
                item {
                    Column(Modifier.padding(vertical = 20.dp)) {
                        Text("Komanoki ${r.version}", style = MaterialTheme.typography.displaySmallEmphasized)
                        Text("You have ${BuildConfig.VERSION_NAME} · ${Formatter.formatShortFileSize(context, r.size)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item {
                    when (val now = state) {
                        is UpdateState.Loading -> Column {
                            Text("Downloading ${(now.progress * 100).toInt()} %", Modifier.padding(bottom = 8.dp))
                            LinearWavyProgressIndicator({ now.progress }, Modifier.fillMaxWidth())
                        }
                        UpdateState.Installing -> Row(Modifier, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { LoadingIndicator(); Text("Handing over to Android") }
                        else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (now is UpdateState.Failed) Text(now.reason, color = MaterialTheme.colorScheme.error)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val uri = LocalUriHandler.current
                                Button({ if (c.updater.possible) c.scope.launch { c.updater.install(r) } else uri.openUri(r.page) }, ButtonDefaults.shapes(), Modifier.weight(1f).heightIn(min = 52.dp)) { Text(if (c.updater.possible) "Install" else "Open on GitHub") }
                                OutlinedButton({ c.updater.skip(); back() }, ButtonDefaults.shapes(), Modifier.heightIn(min = 52.dp)) { Text("Skip this one") }
                            }
                        }
                    }
                }
                item { SectionTitle("What is new") }
                item { Markdown(r.notes) }
            }
        }
    }
}
