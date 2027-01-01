package app.komanoki.ui.news

import android.content.Intent
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Article
import app.komanoki.data.NewsItem
import app.komanoki.data.friendly
import app.komanoki.novel.Block
import app.komanoki.ui.ArticleKey
import app.komanoki.ui.Go
import app.komanoki.ui.WebKey
import app.komanoki.ui.components.Artwork
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Pill
import app.komanoki.ui.components.SubPage
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.Tool
import app.komanoki.ui.home.Ghost
import kotlinx.coroutines.CancellationException
import me.saket.telephoto.zoomable.rememberZoomableState
import me.saket.telephoto.zoomable.zoomable

private fun NewsItem.meta() = "$from · ${DateUtils.getRelativeTimeSpanString(at)}"

@Composable
fun NewsScreen(go: Go) {
    val c = LocalContainer.current
    var items by remember { mutableStateOf(c.news.cached()) }
    var error by remember { mutableStateOf<String?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    var only by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(turn) { error = null; try { items = c.news.load() } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.friendly() } }
    val shown = remember(items, only) { items.filter { only == null || it.from == only } }
    SubPage("News", go.back, { Tool(R.drawable.ic_refresh, "Reload") { turn++ } }) {
        if (items.isEmpty()) item { if (error != null) Message(R.drawable.ic_cloud_off, "No news arrived", error!!, action = "Try again", onAction = { turn++ }) else Loading(Modifier.height(320.dp)) }
        else item(key = "from") {
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 4.dp), Arrangement.spacedBy(8.dp)) {
                FilterChip(only == null, { only = null }, { Text("Everything") })
                items.map { it.from }.distinct().sorted().forEach { from -> FilterChip(only == from, { only = from }, { Text(from) }) }
            }
        }
        items(shown, key = { it.url }, contentType = { "news" }) { n -> NewsCard(n, Modifier.padding(vertical = 6.dp).animateItem()) { go.to(ArticleKey(n.url)) } }
    }
}

/** The picture of a story. Asks the article for it the first time the card is on screen. */
@Composable
private fun Preview(item: NewsItem, modifier: Modifier) {
    val c = LocalContainer.current
    val image by produceState(item.image, item.url, item.image) { if (item.image == null) value = c.news.picture(item).orEmpty() }
    val scheme = MaterialTheme.colorScheme
    when {
        image == null -> Ghost(modifier)
        image!!.isNotEmpty() -> Artwork(0, image, modifier)
        else -> Box(modifier.background(scheme.tertiaryContainer), Alignment.Center) {
            Box(Modifier.size(84.dp).background(scheme.onTertiaryContainer.copy(alpha = 0.12f), MaterialShapes.Cookie9Sided.toShape()), Alignment.Center) { Symbol(R.drawable.ic_newspaper, modifier = Modifier.size(36.dp)) }
        }
    }
}

@Composable
private fun NewsCard(n: NewsItem, modifier: Modifier, onClick: () -> Unit) = Surface(
    onClick, modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer,
) {
    Column {
        Preview(n, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.extraLarge))
        Column(Modifier.padding(20.dp, 16.dp)) {
            if (n.tags.isNotEmpty()) Row(Modifier.padding(bottom = 8.dp).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { n.tags.forEach { Pill(it) } }
            Text(n.title, style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 4, overflow = TextOverflow.Ellipsis)
            if (n.summary.isNotBlank()) Text(n.summary, Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(n.meta(), Modifier.padding(top = 10.dp), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** A small story card, for rows. */
@Composable
fun NewsTile(n: NewsItem, modifier: Modifier, onClick: () -> Unit) = Surface(onClick, modifier, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
    Column {
        Preview(n, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.extraLarge))
        Column(Modifier.padding(14.dp, 10.dp)) {
            Text(n.title, style = MaterialTheme.typography.titleSmallEmphasized, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(n.meta(), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private class Story(val article: Article?, val error: String?)

@Composable
fun ArticleScreen(url: String, go: Go) {
    val c = LocalContainer.current
    val context = LocalContext.current
    val known = remember(url) { c.news.cached().firstOrNull { it.url == url } }
    var turn by remember { mutableIntStateOf(0) }
    val story by produceState<Story?>(null, url, turn) {
        value = null
        value = try { Story(c.news.article(url), null) } catch (e: CancellationException) { throw e } catch (e: Exception) { Story(null, e.friendly()) }
    }
    var big by remember { mutableStateOf<String?>(null) }
    val share = { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), null)) }
    SubPage(known?.from ?: "News", go.back, {
        Tool(R.drawable.ic_share, "Share", onClick = share)
        Tool(R.drawable.ic_public, "Open website") { go.to(WebKey(url)) }
    }) {
        val a = story?.article
        item(key = "head") {
            Column {
                val image = a?.image ?: known?.image?.ifEmpty { null }
                if (image != null) Artwork(0, image, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.extraLarge).clickable(onClickLabel = "Enlarge") { big = image })
                else if (story == null) Ghost(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                Text(known?.title ?: a?.title.orEmpty(), Modifier.padding(top = 20.dp), style = MaterialTheme.typography.headlineMediumEmphasized)
                Text(listOfNotNull(a?.byline, known?.meta()).joinToString(" · "), Modifier.padding(top = 8.dp, bottom = 16.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        when {
            story == null -> item(key = "wait") { Loading(Modifier.height(200.dp)) }
            a == null -> item(key = "none") {
                Message(
                    R.drawable.ic_newspaper, "Read it on the website", story?.error ?: "This story cannot be shown here.",
                    action = "Open website", onAction = { go.to(WebKey(url)) },
                )
            }
            else -> {
                itemsIndexed(a.blocks, key = { i, _ -> i }) { _, b ->
                    when (b) {
                        is Block.Words -> SelectionContainer {
                            Text(
                                b.text, Modifier.fillMaxWidth().padding(vertical = if (b.heading) 12.dp else 8.dp), textAlign = if (b.centre) TextAlign.Center else null,
                                style = if (b.heading) MaterialTheme.typography.titleLargeEmphasized else MaterialTheme.typography.bodyLarge,
                            )
                        }
                        is Block.Picture -> Artwork(0, b.url, Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(MaterialTheme.shapes.extraLarge).clickable(onClickLabel = "Enlarge") { big = b.url }, ContentScale.FillWidth)
                        Block.Rule -> HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
                items(a.videos, key = { "video-$it" }) { id -> Trailer(id) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, "https://www.youtube.com/watch?v=$id".toUri())) } } }
                item(key = "foot") { Button({ go.to(WebKey(url)) }, ButtonDefaults.shapes(), Modifier.padding(top = 16.dp)) { Text("Open on ${known?.from ?: "the website"}") } }
            }
        }
    }
    big?.let { Enlarged(it) { big = null } }
}

@Composable
private fun Trailer(id: String, play: () -> Unit) = Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.extraLarge).clickable(onClickLabel = "Play video", onClick = play), Alignment.Center) {
    Artwork(0, "https://i.ytimg.com/vi/$id/hqdefault.jpg", Modifier.fillMaxSize())
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) { Symbol(R.drawable.ic_play_arrow, "Play video", Modifier.padding(16.dp).size(32.dp)) }
}

/** A picture on its own, to look at closely. */
@Composable
fun Enlarged(url: String, source: Long = 0, close: () -> Unit) = Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Artwork(source, url, Modifier.fillMaxSize().zoomable(rememberZoomableState(), onClick = { close() }), ContentScale.Fit)
        Surface(close, Modifier.align(Alignment.TopEnd).padding(16.dp, 40.dp), shape = CircleShape, color = Color.Black.copy(alpha = 0.5f), contentColor = Color.White) { Symbol(R.drawable.ic_close, "Close", Modifier.padding(12.dp)) }
    }
}
