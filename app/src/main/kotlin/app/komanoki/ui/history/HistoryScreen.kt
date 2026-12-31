package app.komanoki.ui.history

import app.komanoki.ui.components.rowColors
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.LocalTextStyle
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.komanoki.Container
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Manga
import app.komanoki.data.ReadingItem
import app.komanoki.ui.components.CoverImage
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.Symbol
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HistoryViewModel(private val c: Container) : ViewModel() {
    val days = c.db.manga().reading(300).map { list ->
        list.groupBy {
            DateUtils.getRelativeTimeSpanString(
                it.manga.lastReadAt, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS,
            ).toString()
        }.toList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun forget(item: ReadingItem) = viewModelScope.launch { c.db.manga().forget(item.manga.id) }
    fun clear() = viewModelScope.launch { c.db.manga().forgetAll() }
    fun resume(item: ReadingItem, read: (Long, Int?) -> Unit) = viewModelScope.launch {
        read(c.library.resumeTarget(item.manga.id)?.id ?: item.chapterId, item.manga.seed)
    }
}

@Composable
fun HistoryScreen(open: (Manga, String) -> Unit, read: (Long, Int?) -> Unit) {
    val container = LocalContainer.current
    val vm = viewModel { HistoryViewModel(container) }
    val state by vm.days.collectAsStateWithLifecycle()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var confirm by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("History", style = LocalTextStyle.current.copy(fontWeight = FontWeight.ExtraBold)) },
                actions = {
                    if (!state.isNullOrEmpty()) {
                        IconButton(onClick = { confirm = true }, shapes = IconButtonDefaults.shapes()) {
                            Symbol(R.drawable.ic_delete, "Clear history")
                        }
                    }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        val days = state
        when {
            days == null -> Loading(Modifier.padding(padding))
            days.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                Message(R.drawable.ic_history, "No history yet", "Whatever you read lands here, so you can pick it up again.")
            }
            else -> Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
                LazyColumn(
                    modifier = Modifier.widthIn(max = 840.dp).fillMaxSize(),
                    contentPadding = PaddingValues(
                        16.dp, padding.calculateTopPadding(), 16.dp, padding.calculateBottomPadding() + 24.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    days.forEach { (day, items) ->
                        item(key = day, contentType = "day") { SectionTitle(day, Modifier.animateItem()) }
                        itemsIndexed(items, key = { _, it -> it.manga.id }, contentType = { _, _ -> "row" }) { i, item ->
                            Row(item, i, items.size, vm, open, read, Modifier.animateItem())
                        }
                    }
                }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Clear history?") },
            text = { Text("Your library and read marks stay as they are.") },
            confirmButton = { TextButton(onClick = { confirm = false; vm.clear() }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Keep") } },
        )
    }
}

@Composable
private fun Row(
    item: ReadingItem,
    index: Int,
    count: Int,
    vm: HistoryViewModel,
    open: (Manga, String) -> Unit,
    read: (Long, Int?) -> Unit,
    modifier: Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        SegmentedListItem(
            onClick = { open(item.manga, "history") },
            onLongClick = { menu = true },
            onLongClickLabel = "Options",
            shapes = ListItemDefaults.segmentedShapes(index, count),
            colors = rowColors(),
            leadingContent = {
                CoverImage(item.manga, Modifier.size(52.dp, 72.dp).clip(MaterialTheme.shapes.medium))
            },
            supportingContent = {
                Column {
                    Text(item.chapterName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    LinearProgressIndicator(
                        progress = { item.progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            },
            trailingContent = {
                FilledTonalIconButton(onClick = { vm.resume(item, read) }, shapes = IconButtonDefaults.shapes()) {
                    Symbol(R.drawable.ic_play_arrow, "Continue ${item.manga.title}")
                }
            },
        ) { Text(item.manga.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(
                text = { Text("Remove from history") },
                leadingIcon = { Symbol(R.drawable.ic_delete) },
                onClick = { menu = false; vm.forget(item) },
            )
        }
    }
}
