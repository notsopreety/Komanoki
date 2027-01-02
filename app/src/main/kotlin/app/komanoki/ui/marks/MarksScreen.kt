package app.komanoki.ui.marks

import app.komanoki.ui.NovelKey
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.komanoki.Container
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.MarkItem
import app.komanoki.image.PageImage
import app.komanoki.ui.Go
import app.komanoki.ui.ReaderKey
import app.komanoki.ui.components.BackButton
import app.komanoki.ui.home.Ghost
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Page
import app.komanoki.ui.components.SearchField
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.SectionTitle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Size
import kotlinx.coroutines.launch

/** Every page the user marked, by title. */
@Composable
fun MarksScreen(go: Go) {
    val c = LocalContainer.current
    val all by remember { c.db.marks().all() }.collectAsStateWithLifecycle(null)
    var find by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    Page(
        Modifier.nestedScroll(scroll.nestedScrollConnection), snackbar = snackbar,
        topBar = { TopAppBar({ Text("Bookmarks") }, navigationIcon = { BackButton(go.back) }, scrollBehavior = scroll) },
    ) { padding ->
        val list = all
        if (list == null) return@Page Loading(Modifier.padding(padding))
        if (list.isEmpty()) return@Page Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
            Message(R.drawable.ic_bookmark, "No bookmarks yet", "Mark a page while you read and it waits for you here, with its picture.")
        }
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, padding.calculateTopPadding(), 16.dp, padding.calculateBottomPadding() + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("find", { GridItemSpan(maxLineSpan) }) { SearchField(find, { find = it }, "Find in bookmarks") }
            list.filter { it.manga.title.contains(find.trim(), true) || it.chapterName.contains(find.trim(), true) }.groupBy { it.manga.id }.forEach { (id, marks) ->
                item("t$id", { GridItemSpan(maxLineSpan) }, "title") {
                    Surface({ go.open(marks[0].manga, "marks") }, color = androidx.compose.ui.graphics.Color.Transparent) { SectionTitle(marks[0].manga.title, Modifier.fillMaxWidth()) }
                }
                items(marks, key = { it.mark.id }, contentType = { "mark" }) { m ->
                    MarkTile(m, go, Modifier.animateItem()) {
                        scope.launch {
                            c.db.marks().remove(m.mark.chapterId, m.mark.page)
                            if (snackbar.showSnackbar("Bookmark removed", "Undo") == SnackbarResult.ActionPerformed) c.db.marks().add(m.mark)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MarkTile(m: MarkItem, go: Go, modifier: Modifier = Modifier, remove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Column(modifier.clip(MaterialTheme.shapes.large).combinedClickable(onLongClickLabel = "More", onLongClick = { menu = true }, onClickLabel = "Read from here") { go.to(if (m.manga.novel) NovelKey(m.mark.chapterId, m.manga.seed, m.mark.page) else ReaderKey(m.mark.chapterId, m.manga.seed, m.mark.page)) }) {
        if (m.manga.novel) Box(Modifier.fillMaxWidth().aspectRatio(0.7f).clip(MaterialTheme.shapes.large)) { app.komanoki.ui.components.CoverImage(m.manga, Modifier.fillMaxSize()) }
        else PageThumb(m, Modifier.fillMaxWidth().aspectRatio(0.7f).clip(MaterialTheme.shapes.large))
        Text(m.chapterName, Modifier.padding(4.dp, 6.dp, 4.dp, 0.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (m.manga.novel) "${(m.mark.page + 1) * 100 / m.pageCount.coerceAtLeast(m.mark.page + 1)} % in" else "Page ${m.mark.page + 1}", Modifier.padding(4.dp, 0.dp, 4.dp, 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        DropdownMenu(menu, { menu = false }) { DropdownMenuItem({ Text("Remove bookmark") }, { menu = false; remove() }, leadingIcon = { Symbol(R.drawable.ic_delete) }) }
    }
}

/** The marked page, small. Its address is only asked for when the picture is not on the device any more. */
@Composable
private fun PageThumb(m: MarkItem, modifier: Modifier) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val image by produceState<Result<PageImage>?>(null, m.mark.id) { value = runCatching { find(c, m) } }
    when {
        image == null -> Ghost(modifier)
        image!!.isFailure -> Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainerHighest) { Box(contentAlignment = Alignment.Center) { Symbol(R.drawable.ic_cloud_off, "Picture not available") } }
        else -> AsyncImage(
            remember(image) { ImageRequest.Builder(context).data(image!!.getOrThrow()).size(Size(300, 430)).build() }, null, modifier, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
            placeholder = androidx.compose.ui.graphics.painter.ColorPainter(MaterialTheme.colorScheme.surfaceContainerHighest), error = androidx.compose.ui.graphics.painter.ColorPainter(MaterialTheme.colorScheme.surfaceContainerHighest),
        )
    }
}

private suspend fun find(c: Container, m: MarkItem): PageImage {
    val bare = PageImage(m.manga.source, m.manga.id, m.mark.chapterId, m.mark.page, "", null)
    if (c.images.has(bare)) return bare
    val chapter = c.db.chapters().get(m.mark.chapterId) ?: error("gone")
    val page = c.library.pages(m.manga, chapter)[m.mark.page]
    return bare.copy(url = page.url, imageUrl = page.imageUrl)
}
