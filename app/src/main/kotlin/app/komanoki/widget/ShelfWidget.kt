package app.komanoki.widget

import android.content.Context
import android.content.Intent
import app.komanoki.R
import androidx.glance.layout.size
import androidx.glance.ColorFilter
import androidx.compose.runtime.Composable
import android.os.Build
import android.graphics.Bitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.GridCells
import androidx.glance.appwidget.lazy.LazyVerticalGrid
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.komanoki.App
import app.komanoki.MainActivity
import app.komanoki.data.Manga
import app.komanoki.image.Cover
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Covers of one shelf, those with new chapters first. */
class ShelfWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Single

    private class Entry(val id: Long, val title: String, val fresh: Int, val cover: Bitmap?)

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val c = (context.applicationContext as App).container
        val s = c.settings.state.value
        val hidden = s.appLock || s.hideInRecents
        val shelf = c.db.categories().all().firstOrNull { it.id == s.widgetShelf }
        val on = if (shelf == null) null else c.db.categories().links().first().filter { it.categoryId == shelf.id }.mapTo(HashSet()) { it.mangaId }
        // A widget may only carry so much picture data, so a dozen small covers is the limit.
        val entries = if (hidden) emptyList() else c.db.manga().libraryOnce().filter { (on == null || it.id in on) && !(s.adultQuiet && it.adult) }
            .sortedWith(compareByDescending<Manga> { it.newChapters > 0 }.thenByDescending { maxOf(it.lastReadAt, it.addedAt) }).take(12).map { Entry(it.id, it.title, it.newChapters, context.cover(it, 120, 172)) }
        provideContent {
            GlanceTheme {
                val colors = GlanceTheme.colors
                Column(GlanceModifier.fillMaxSize().appWidgetBackground().background(colors.widgetBackground).cornerRadius(24.dp).padding(12.dp)) {
                    Text(shelf?.name ?: "Library", GlanceModifier.padding(4.dp, 0.dp, 4.dp, 8.dp), TextStyle(colors.onSurface, 16.sp, FontWeight.Bold))
                    if (entries.isEmpty()) Box(GlanceModifier.fillMaxSize().clickable(actionStartActivity(Intent(context, MainActivity::class.java))), Alignment.Center) {
                        Text(if (hidden) "Open Komanoki" else "Nothing on this shelf yet", style = TextStyle(colors.onSurfaceVariant, 14.sp))
                    } else LazyVerticalGrid(if (Build.VERSION.SDK_INT >= 31) GridCells.Adaptive(84.dp) else GridCells.Fixed(3)) {
                        items(entries, { it.id }) { e ->
                            Column(GlanceModifier.fillMaxWidth().padding(4.dp).clickable(actionStartActivity(context.title(e.id)))) {
                                if (e.cover != null) Image(ImageProvider(e.cover), e.title, GlanceModifier.fillMaxWidth().height(112.dp).cornerRadius(14.dp), ContentScale.Crop)
                                else Blank(GlanceModifier.fillMaxWidth().height(112.dp).cornerRadius(14.dp))
                                Text(if (e.fresh > 0) "${e.fresh} new" else e.title, style = TextStyle(if (e.fresh > 0) colors.primary else colors.onSurface, 12.sp, FontWeight.Medium), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

class ShelfWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ShelfWidget()
}

/** Keeps the place of a cover that is not there. */
@Composable
internal fun Blank(modifier: GlanceModifier) = Box(modifier.background(GlanceTheme.colors.secondaryContainer), Alignment.Center) {
    Image(ImageProvider(R.drawable.ic_menu_book), null, GlanceModifier.size(24.dp), colorFilter = ColorFilter.tint(GlanceTheme.colors.onSecondaryContainer))
}

private suspend fun Context.cover(m: Manga, width: Int, height: Int): Bitmap? {
    val c = (applicationContext as App).container
    val request = ImageRequest.Builder(this).data(m.cover?.let { Cover(m.source, it) }).size(width, height).allowHardware(false).build()
    return withTimeoutOrNull(4_000) { (c.imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap() }
}

private fun Context.title(id: Long) = Intent(this, MainActivity::class.java).setAction("title.$id").putExtra(MainActivity.TITLE, id)

/** The titles read last, when the launcher icon is held down. */
/** Asks the launcher for an icon that opens [link] of the app. */
fun pinIcon(context: Context, id: String, name: String, picture: Bitmap?, intent: Intent): Boolean {
    if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
    val icon = if (picture != null) IconCompat.createWithAdaptiveBitmap(picture) else IconCompat.createWithResource(context, app.komanoki.R.mipmap.ic_launcher)
    return ShortcutManagerCompat.requestPinShortcut(context, ShortcutInfoCompat.Builder(context, id).setShortLabel(name.take(24)).setIntent(intent).setIcon(icon).build(), null)
}

suspend fun pinTitle(context: Context, m: Manga): Boolean = pinIcon(context, "pin-${m.id}", m.title, context.square(m), context.title(m.id))

fun pinSource(context: Context, id: Long, name: String): Boolean =
    pinIcon(context, "source-$id", name, null, Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).putExtra(MainActivity.SOURCE, id))

private suspend fun Context.square(m: Manga): Bitmap? = cover(m, 216, 216)?.let { b -> val side = minOf(b.width, b.height); Bitmap.createScaledBitmap(Bitmap.createBitmap(b, (b.width - side) / 2, 0, side, side), 216, 216, true) }

internal suspend fun shortcuts(context: Context) {
    val c = (context.applicationContext as App).container
    val s = c.settings.state.value
    if (!s.recentShortcuts || s.appLock || s.hideInRecents || s.incognito) return ShortcutManagerCompat.removeAllDynamicShortcuts(context)
    val list = c.db.manga().reading(8).first().map { it.manga }.filterNot { s.adultQuiet && it.adult }.take(2)
    ShortcutManagerCompat.setDynamicShortcuts(context, list.mapIndexed { i, m ->
        val square = context.square(m)
        ShortcutInfoCompat.Builder(context, "title-${m.id}").setShortLabel(m.title.take(24)).setRank(i).setIntent(context.title(m.id))
            .apply { if (square != null) setIcon(IconCompat.createWithAdaptiveBitmap(square)) }.build()
    })
}
