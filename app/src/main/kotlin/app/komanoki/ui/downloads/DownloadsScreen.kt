package app.komanoki.ui.downloads

import app.komanoki.ui.components.Tool
import app.komanoki.ui.components.Confirm
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.DownloadState
import app.komanoki.data.SavedTitle
import app.komanoki.ui.Go
import app.komanoki.ui.components.CoverImage
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Page
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.rowColors
import app.komanoki.ui.theme.LocalSettings
import app.komanoki.work.Downloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DownloadsScreen(go: Go) {
    val open = go.open
    val back = go.back
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val queue by c.downloads.queue.collectAsStateWithLifecycle(null)
    val saved by c.downloads.saved.collectAsStateWithLifecycle(null)
    val online by c.net.online.collectAsStateWithLifecycle()
    val settings = LocalSettings.current
    val paused = settings.downloadsPaused
    var delete by remember { mutableStateOf<SavedTitle?>(null) }
    val context = LocalContext.current
    val sizes by produceState(emptyMap<Long, Long>(), saved) { value = withContext(Dispatchers.IO) { saved.orEmpty().associate { it.manga.id to c.files.size(it.manga.id) } } }
    val size = sizes.values.sum()
    val trouble by c.downloads.copyTrouble.collectAsStateWithLifecycle()
    var sweep by remember { mutableStateOf(false) }
    var cancel by remember { mutableStateOf(false) }

    Page(
        topBar = {
            TopAppBar(
                title = { Text("Downloads") },
                navigationIcon = {
                    IconButton(onClick = back, shapes = IconButtonDefaults.shapes()) { Symbol(R.drawable.ic_arrow_back, "Back") }
                },
                actions = {
                    if (!saved.isNullOrEmpty()) Tool(R.drawable.ic_delete_sweep, "Delete chapters you have read") { sweep = true }
                    if (!queue.isNullOrEmpty()) {
                        Tool(R.drawable.ic_close, "Cancel all") { cancel = true }
                        val stopped = paused || queue!!.all { it.download.state == DownloadState.Failed }
                        IconButton(
                            onClick = { if (stopped) scope.launch { c.downloads.resume() } else c.downloads.pause() },
                            shapes = IconButtonDefaults.shapes(),
                        ) { Symbol(if (stopped) R.drawable.ic_play_arrow else R.drawable.ic_pause, if (stopped) "Resume" else "Pause") }
                    }
                },
            )
        },
    ) { padding ->
        val waiting = queue
        val titles = saved
        if (waiting == null || titles == null) {
            Loading(Modifier.padding(padding))
            return@Page
        }
        if (waiting.isEmpty() && titles.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                Message(R.drawable.ic_download, "Nothing saved yet", "Open a title and tap the download button. Saved chapters open without a connection.")
            }
            return@Page
        }
        Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
                contentPadding = PaddingValues(16.dp, padding.calculateTopPadding(), 16.dp, padding.calculateBottomPadding() + 32.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                trouble?.let { item(key = "trouble") { Text("The last copy to your folder failed: $it", Modifier.padding(8.dp), color = MaterialTheme.colorScheme.error) } }
                if (waiting.isNotEmpty()) {
                    item(key = "queue") {
                        SectionTitle(
                            when {
                                paused -> "Paused"
                                !online -> "Waiting for a connection"
                                settings.wifiOnly && c.net.metered -> "Waiting for Wi-Fi"
                                else -> "Downloading"
                            },
                        )
                    }
                    itemsIndexed(waiting, key = { _, d -> "q${d.download.chapterId}" }) { i, item ->
                        val d = item.download
                        SegmentedListItem(
                            onClick = { open(item.manga, "downloads") },
                            shapes = ListItemDefaults.segmentedShapes(i, waiting.size),
                            colors = rowColors(),
                            leadingContent = { CoverImage(item.manga, Modifier.width(44.dp).aspectRatio(0.7f).clip(MaterialTheme.shapes.medium)) },
                            supportingContent = {
                                Column {
                                    Text(
                                        when {
                                            d.state == DownloadState.Failed -> d.error ?: "Failed"
                                            d.total > 0 -> "${item.chapterName} · ${d.done} of ${d.total}"
                                            else -> item.chapterName
                                        },
                                        color = if (d.state == DownloadState.Failed) MaterialTheme.colorScheme.error else Color.Unspecified,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    )
                                    if (d.state == DownloadState.Running && d.total > 0) {
                                        LinearWavyProgressIndicator({ d.done / d.total.toFloat() }, Modifier.fillMaxWidth().padding(top = 8.dp))
                                    }
                                }
                            },
                            trailingContent = {
                                IconButton(onClick = { scope.launch { c.downloads.cancel(listOf(d.chapterId)) } }, shapes = IconButtonDefaults.shapes()) {
                                    Symbol(R.drawable.ic_close, "Remove from queue")
                                }
                            },
                        ) { Text(item.manga.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
                if (titles.isNotEmpty()) {
                    item(key = "saved") {
                        SectionTitle("On this device" + if (size > 0) " · ${Formatter.formatShortFileSize(context, size)}" else "")
                    }
                    // The biggest first: that is where space can be won.
                    itemsIndexed(titles.sortedByDescending { sizes[it.manga.id] ?: 0 }, key = { _, t -> "s${t.manga.id}" }) { i, title ->
                        SegmentedListItem(
                            onClick = { open(title.manga, "downloads") },
                            shapes = ListItemDefaults.segmentedShapes(i, titles.size),
                            colors = rowColors(),
                            leadingContent = { CoverImage(title.manga, Modifier.width(44.dp).aspectRatio(0.7f).clip(MaterialTheme.shapes.medium)) },
                            supportingContent = {
                                Text((if (title.chapters == 1) "1 chapter" else "${title.chapters} chapters") + sizes[title.manga.id]?.let { " · ${Formatter.formatShortFileSize(context, it)}" }.orEmpty())
                            },
                            trailingContent = {
                                IconButton(onClick = { delete = title }, shapes = IconButtonDefaults.shapes()) { Symbol(R.drawable.ic_delete, "Delete") }
                            },
                        ) { Text(title.manga.title, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
    if (cancel) Confirm("Cancel all downloads?", "The queue is emptied. Chapters already saved stay.", "Cancel all", R.drawable.ic_close, { cancel = false }) { c.scope.launch { c.downloads.cancelAll() } }
    if (sweep) Confirm("Delete chapters you have read?", "Saved chapters you finished leave this device. Bookmarked ones stay, and you can download them again.", "Delete", R.drawable.ic_delete_sweep, { sweep = false }) { scope.launch { c.downloads.deleteFinished() } }
    delete?.let { title ->
        AlertDialog(
            onDismissRequest = { delete = null },
            icon = { Symbol(R.drawable.ic_delete) },
            title = { Text("Delete saved chapters?") },
            text = { Text("${title.manga.title} stays in your library. Only the files on this device go.") },
            confirmButton = {
                Button({ scope.launch { c.downloads.deleteTitle(title.manga.id) }; delete = null }, shapes = ButtonDefaults.shapes()) { Text("Delete") }
            },
            dismissButton = { TextButton({ delete = null }, shapes = ButtonDefaults.shapes()) { Text("Keep") } },
        )
    }
}
