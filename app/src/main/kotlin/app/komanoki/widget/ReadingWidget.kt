package app.komanoki.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.komanoki.App
import app.komanoki.MainActivity
import app.komanoki.R
import app.komanoki.image.Cover
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** The last few titles, one tap from the page they were left on. */
class ReadingWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(110.dp, 110.dp), DpSize(250.dp, 110.dp), DpSize(250.dp, 230.dp)))

    private class Entry(val id: Long, val title: String, val chapter: String, val cover: Bitmap?)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val c = (context.applicationContext as App).container
        val s = c.settings.state.value
        // A locked app should not tell on its owner from the home screen.
        val hidden = s.appLock || s.hideInRecents
        val entries = if (hidden) emptyList() else c.db.manga().reading(12).first().filterNot { s.adultQuiet && it.manga.adult }.take(6).map { r ->
            val request = ImageRequest.Builder(context).data(r.manga.cover?.let { Cover(r.manga.source, it) }).size(180, 260).allowHardware(false).build()
            Entry(r.manga.id, r.manga.title, r.chapterName, withTimeoutOrNull(4_000) { (c.imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap() })
        }
        provideContent { GlanceTheme { Content(entries, hidden) } }
    }

    private fun open(context: Context, entry: Entry?) = Intent(context, MainActivity::class.java).apply {
        action = "widget.${entry?.id}"
        if (entry != null) putExtra(MainActivity.TITLE, entry.id)
    }

    @Composable
    private fun Content(entries: List<Entry>, hidden: Boolean) {
        val context = LocalContext.current
        val size = LocalSize.current
        val colors = GlanceTheme.colors
        val root = GlanceModifier.fillMaxSize().appWidgetBackground().background(colors.widgetBackground).cornerRadius(24.dp).padding(12.dp)
        if (entries.isEmpty()) {
            Column(root.clickable(actionStartActivity(open(context, null))), Alignment.CenterVertically, Alignment.CenterHorizontally) {
                Image(ImageProvider(R.drawable.ic_notification), null, GlanceModifier.size(36.dp), colorFilter = ColorFilter.tint(colors.primary))
                Text(if (hidden) "Open Komanoki" else "Start a story", style = TextStyle(colors.onSurface, 14.sp, FontWeight.Medium))
            }
            return
        }
        val wide = size.width >= 250.dp
        if (!wide) { Tile(entries[0], root.clickable(actionStartActivity(open(context, entries[0]))), true); return }
        Column(root) {
            Text("Keep reading", GlanceModifier.padding(4.dp, 0.dp, 4.dp, 8.dp), TextStyle(colors.onSurface, 16.sp, FontWeight.Bold))
            LazyColumn {
                items(entries, { it.id }) { e ->
                    Row(GlanceModifier.fillMaxWidth().padding(vertical = 4.dp).clickable(actionStartActivity(open(context, e))), verticalAlignment = Alignment.CenterVertically) {
                        if (e.cover != null) Image(ImageProvider(e.cover), null, GlanceModifier.size(40.dp, 56.dp).cornerRadius(10.dp), ContentScale.Crop) else Blank(GlanceModifier.size(40.dp, 56.dp).cornerRadius(10.dp))
                        Column(GlanceModifier.padding(start = 12.dp).defaultWeight()) {
                            Text(e.title, style = TextStyle(colors.onSurface, 14.sp, FontWeight.Medium), maxLines = 1)
                            Text(e.chapter, style = TextStyle(colors.onSurfaceVariant, 12.sp), maxLines = 1)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Tile(e: Entry, modifier: GlanceModifier, small: Boolean) = Column(modifier, Alignment.Bottom) {
        if (e.cover != null) Image(ImageProvider(e.cover), null, GlanceModifier.fillMaxWidth().defaultWeight().cornerRadius(14.dp), ContentScale.Crop) else Blank(GlanceModifier.fillMaxWidth().defaultWeight().cornerRadius(14.dp))
        Text(e.title, GlanceModifier.padding(top = 6.dp), TextStyle(GlanceTheme.colors.onSurface, 13.sp, FontWeight.Medium), maxLines = if (small) 1 else 2)
    }

    companion object {
        /** Brings the widgets and the launcher shortcuts up to date. */
        suspend fun refresh(context: Context) {
            runCatching { ReadingWidget().updateAll(context) }
            runCatching { ShelfWidget().updateAll(context) }
            runCatching { shortcuts(context) }
        }
    }
}

class ReadingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ReadingWidget()
}
