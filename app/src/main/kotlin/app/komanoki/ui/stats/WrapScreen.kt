package app.komanoki.ui.stats

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Reading
import app.komanoki.ui.Go
import app.komanoki.ui.components.CoverImage
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Tool
import java.time.LocalDate
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private class Slide(val back: @Composable () -> Color, val ink: @Composable () -> Color, val body: @Composable ColumnScope.() -> Unit)

/** The reading year told one page at a time. Tap the right side to go on, the left to go back, hold to stay. */
@Composable
fun WrapScreen(go: Go) {
    val c = LocalContainer.current
    val year = remember { LocalDate.now().let { if (it.monthValue == 1) it.year - 1 else it.year } }
    val now = remember { LocalDate.now().year }
    var shown by rememberSaveable { mutableIntStateOf(now) }
    val reading by produceState<Reading?>(null, shown) {
        value = null
        val days = c.db.stats().days().first()
        var r = Reading.of(c.db, days, LocalDate.of(shown, 1, 1), LocalDate.of(shown, 12, 31))
        // In January the year worth telling is the one that just ended.
        if (shown == now && year != now && r.seconds < 3600) Reading.of(c.db, days, LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31)).let { if (!it.isEmpty) { r = it; shown = year } }
        value = r
    }
    val r = reading
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        when {
            r == null -> Loading()
            r.isEmpty -> Box(Modifier.fillMaxSize(), Alignment.Center) { Message(R.drawable.ic_auto_awesome, "Your year is still blank", "Read a little and come back. Everything is counted on this device only.", action = "Back", onAction = go.back) }
            else -> Story(r, go)
        }
    }
}

@Composable
private fun Story(r: Reading, go: Go) {
    val slides = slides(r)
    var at by rememberSaveable { mutableIntStateOf(0) }
    var held by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val motion = MaterialTheme.motionScheme
    LaunchedEffect(at) { progress.snapTo(0f) }
    LaunchedEffect(at, held) {
        if (held) return@LaunchedEffect
        progress.animateTo(1f, tween(((1f - progress.value) * 7_000).toInt(), easing = LinearEasing))
        if (at < slides.lastIndex) at++
    }
    fun next() { if (at < slides.lastIndex) at++ else go.back() }
    Box(
        Modifier.fillMaxSize().pointerInput(slides.size) {
            detectTapGestures(onPress = { held = true; tryAwaitRelease(); held = false }, onTap = { if (it.x < size.width / 3) at = (at - 1).coerceAtLeast(0) else next() }, onLongPress = {})
        }.semantics { onClick("Next page") { next(); true } },
    ) {
        Box(Modifier.fillMaxSize().drawWithContent { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) }) {
            AnimatedContent(at, transitionSpec = { (fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.slowSpatialSpec(), 0.92f)) togetherWith fadeOut(motion.fastEffectsSpec()) }, label = "slide") { i ->
                val slide = slides[i.coerceIn(slides.indices)]
                CompositionLocalProvider(LocalContentColor provides slide.ink()) {
                    Box(Modifier.fillMaxSize().background(slide.back()).systemBarsPadding().padding(28.dp, 84.dp, 28.dp, 72.dp), Alignment.Center) {
                        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), content = slide.body)
                        Text("Komanoki · ${r.from.year}", Modifier.align(Alignment.BottomCenter), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        val ink = slides[at.coerceIn(slides.indices)].ink()
        CompositionLocalProvider(LocalContentColor provides ink) {
            Column(Modifier.systemBarsPadding().padding(12.dp, 8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    slides.indices.forEach { i ->
                        Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(ink.copy(alpha = 0.25f))) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(if (i < at) 1f else if (i == at) progress.value else 0f).background(ink))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    Tool(R.drawable.ic_close, "Close", onClick = go.back)
                    Tool(R.drawable.ic_share, "Share this page") { scope.launch { share(context, layer.toImageBitmap().asAndroidBitmap()) } }
                }
            }
        }
    }
}

private suspend fun share(context: Context, shot: Bitmap) {
    runCatching {
        val file = withContext(Dispatchers.IO) {
            context.cacheDir.resolve("shared").apply { mkdirs() }.resolve("year.png").also { f -> f.outputStream().use { shot.copy(Bitmap.Config.ARGB_8888, false).compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    }
}

@Composable private fun Small(text: String) = Text(text, style = MaterialTheme.typography.titleLarge)
@Composable private fun Big(text: String) = Text(text, style = MaterialTheme.typography.displayMediumEmphasized, maxLines = 5, overflow = TextOverflow.Ellipsis)

@Composable
private fun slides(r: Reading): List<Slide> {
    val locale = LocalConfiguration.current.locales[0]
    val primary = Slide({ MaterialTheme.colorScheme.primaryContainer }, { MaterialTheme.colorScheme.onPrimaryContainer }) {}
    val second = Slide({ MaterialTheme.colorScheme.tertiaryContainer }, { MaterialTheme.colorScheme.onTertiaryContainer }) {}
    val third = Slide({ MaterialTheme.colorScheme.secondaryContainer }, { MaterialTheme.colorScheme.onSecondaryContainer }) {}
    val looks = listOf(primary, second, third)
    return remember(r, locale) {
        val bodies = buildList<@Composable ColumnScope.() -> Unit> {
            add {
                Box(Modifier.size(180.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(MaterialTheme.colorScheme.primary), Alignment.Center) { Text("${r.from.year}", style = MaterialTheme.typography.displayMediumEmphasized, color = MaterialTheme.colorScheme.onPrimary) }
                Big("Your year in panels")
                Small("Every panel is a leaf. Here is the tree you grew.")
            }
            add { Small("You spent"); Big(Reading.duration(r.seconds)); Small("with ${if (r.pages == 1) "1 page" else "%,d pages".format(locale, r.pages)}, over ${r.days.count { it.value.pages > 0 }} days") }
            r.titles.firstOrNull()?.let { (m, s) ->
                add { Small("One story held you most"); CoverImage(m, Modifier.width(200.dp).aspectRatio(0.7f).clip(MaterialTheme.shapes.extraLarge)); Text(m.title, style = MaterialTheme.typography.headlineLargeEmphasized, maxLines = 3, overflow = TextOverflow.Ellipsis); Small(Reading.duration(s)) }
            }
            if (r.titles.size >= 3) add {
                Small("You came back to")
                r.titles.take(5).forEachIndexed { i, (m, s) ->
                    Row(Modifier, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        Text("${i + 1}", Modifier.width(28.dp), style = MaterialTheme.typography.headlineSmallEmphasized)
                        CoverImage(m, Modifier.width(52.dp).aspectRatio(0.7f).clip(MaterialTheme.shapes.medium))
                        Column { Text(m.title, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(Reading.duration(s), style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
            if (r.genres.isNotEmpty()) add { Small("Your taste"); Big(r.genres[0].first); if (r.genres.size > 1) Small("then ${r.genres.drop(1).take(3).joinToString { it.first }}") }
            r.habit?.let { (name, line) -> add { Small("Your kind of reader"); Big(name); Small(line) } }
            add {
                val months = Month.entries.map { m -> r.days.filterKeys { it.month == m }.values.sumOf { it.seconds } }
                val best = months.indices.maxBy { months[it] }
                Small("Your month was"); Big(Month.of(best + 1).getDisplayName(TextStyle.FULL_STANDALONE, locale))
                Bars("Minutes per month", months.mapIndexed { i, s -> Bar(Month.of(i + 1).getDisplayName(TextStyle.NARROW_STANDALONE, locale), Month.of(i + 1).getDisplayName(TextStyle.FULL_STANDALONE, locale), s / 60) }) { Reading.duration(it * 60) }
            }
            if (r.streak > 1 || r.longest != null) add {
                if (r.streak > 1) { Small("You read"); Big("${r.streak} days in a row") }
                r.longest?.let { s -> Small("Your longest sitting: ${Reading.duration(s.seconds)}" + (r.longestTitle?.let { " with $it" } ?: "")) }
                r.best?.let { d -> Small("Your biggest day: ${LocalDate.ofEpochDay(d.day).format(DateTimeFormatter.ofPattern("d MMMM", locale))}, ${Reading.duration(d.seconds)}") }
            }
            add {
                Text("${r.from.year} at a glance", style = MaterialTheme.typography.headlineMediumEmphasized)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { r.titles.take(3).forEach { (m, _) -> CoverImage(m, Modifier.weight(1f).aspectRatio(0.7f).clip(MaterialTheme.shapes.large)) } }
                @Composable fun fact(a: String, b: String) = Row { Text(a, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Text(b, Modifier.weight(1f), style = MaterialTheme.typography.titleMediumEmphasized, textAlign = TextAlign.End) }
                fact("Time", Reading.duration(r.seconds)); fact("Pages", "%,d".format(locale, r.pages))
                if (r.titles.isNotEmpty()) fact("Titles", "${r.titles.size}")
                r.genres.firstOrNull()?.let { fact("Genre", it.first) }
                fact("Longest run", if (r.streak == 1) "1 day" else "${r.streak} days")
                r.habit?.let { fact("Kind of reader", it.first) }
            }
        }
        bodies.mapIndexed { i, b -> looks[i % looks.size].let { Slide(it.back, it.ink, b) } }
    }
}
