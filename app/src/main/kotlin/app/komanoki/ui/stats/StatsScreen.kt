package app.komanoki.ui.stats

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Reading
import app.komanoki.data.ReadingDay
import app.komanoki.ui.Go
import app.komanoki.ui.WrapKey
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.CoverImage
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.SubPage
import app.komanoki.ui.detail.Number
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

private enum class Span(val label: String) { Week("Week"), Month("Month"), Year("Year"), All("All") }

/** One bar: what it stands for, in short and in full, and how much. */
class Bar(val short: String, val name: String, val value: Int)

@Composable
fun StatsScreen(go: Go) {
    val c = LocalContainer.current
    val days by remember { c.db.stats().days() }.collectAsStateWithLifecycle(null)
    val chapters by remember { c.db.chapters().readCount() }.collectAsStateWithLifecycle(0)
    var span by rememberSaveable { mutableStateOf(Span.Week) }
    val today = remember { LocalDate.now() }
    val all = days
    val reading by produceState<Reading?>(null, all, span) {
        if (all != null) value = Reading.of(c.db, all, when (span) {
            Span.Week -> today.minusDays(6); Span.Month -> today.minusDays(29); Span.Year -> YearMonth.from(today).minusMonths(11).atDay(1)
            Span.All -> all.minOfOrNull { it.day }?.let(LocalDate::ofEpochDay) ?: today
        }, today)
    }
    val locale = LocalConfiguration.current.locales[0]
    SubPage("Reading stats", go.back) {
        val r = reading
        if (all == null || r == null) { item { Loading(Modifier.height(320.dp)) }; return@SubPage }
        if (all.none { it.pages > 0 || it.seconds > 0 }) { item { Message(R.drawable.ic_local_library, "Nothing counted yet", "Read a few pages and your days show up here. Nothing leaves this device.") }; return@SubPage }
        item { Choice(Span.entries, span, { span = it }, { it.label }, Modifier.padding(vertical = 8.dp)) }
        item {
            val read = all.filter { it.pages > 0 }.mapTo(HashSet()) { it.day }
            val now = today.toEpochDay()
            // Today not read yet does not break the streak; it is still going until midnight.
            val running = generateSequence(if (now in read) now else now - 1) { it - 1 }.takeWhile { it in read }.count()
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val facts = listOf(Reading.duration(r.seconds) to "Time reading", "${r.pages}" to "Pages", "$running" to if (running == 1) "Day in a row" else "Days in a row", "${r.streak}" to "Longest run", "$chapters" to "Chapters ever")
                // One below the other when the text is too large to share a row.
                (if (LocalDensity.current.fontScale > 1.3f) facts.chunked(1) else listOf(facts.take(2), facts.drop(2))).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { (value, label) -> Number(value, label, Modifier.weight(1f)) } }
                }
            }
        }
        item {
            val month = DateTimeFormatter.ofPattern("LLLL yyyy", locale)
            val bars = remember(r) {
                if (span == Span.Week || span == Span.Month) generateSequence(r.from) { it.plusDays(1) }.takeWhile { it <= today }.map { d ->
                    Bar(if (span == Span.Week) d.dayOfWeek.getDisplayName(TextStyle.SHORT, locale) else if (d.dayOfMonth % 7 == 1) "${d.dayOfMonth}" else "", d.format(DateTimeFormatter.ofPattern("EEEE d MMMM", locale)), (r.days[d]?.seconds ?: 0) / 60)
                }.toList()
                else {
                    val first = maxOf(YearMonth.from(r.from), YearMonth.from(today).minusMonths(35))
                    generateSequence(first) { it.plusMonths(1) }.takeWhile { it <= YearMonth.from(today) }.toList().let { list ->
                        list.mapIndexed { i, m -> Bar(if (list.size <= 12 || i % 6 == 0) m.month.getDisplayName(if (list.size <= 12) TextStyle.NARROW else TextStyle.SHORT, locale) else "", m.format(month), r.days.filterKeys { YearMonth.from(it) == m }.values.sumOf(ReadingDay::seconds) / 60) }
                    }
                }
            }
            Bars("Minutes read", bars) { Reading.duration(it * 60) }
        }
        if (r.hours.sum() > 0) item { Bars("Time of day", r.hours.mapIndexed { h, s -> Bar(if (h % 6 == 0) "$h" else "", "$h:00 to ${h + 1}:00", s / 60) }, r.habit?.first) { Reading.duration(it * 60) } }
        if (r.titles.isNotEmpty()) {
            item { SectionTitle("Most read") }
            val top = r.titles.take(8)
            itemsIndexed(top, key = { _, t -> t.first.id }) { i, (m, seconds) ->
                Line(m.title, i, top.size, body = Reading.duration(seconds), lead = { CoverImage(m, Modifier.width(44.dp).aspectRatio(0.7f).clip(MaterialTheme.shapes.medium)) }) { go.open(m, "stats") }
            }
        }
        if (r.genres.isNotEmpty()) {
            item { SectionTitle("Genres") }
            item { Meters(r.genres.take(8)) }
        }
        item { SectionTitle("Your year") }
        item { Line("The story of ${today.year}", icon = R.drawable.ic_auto_awesome, body = "Your reading year as a slideshow, with cards to share") { go.to(WrapKey) } }
    }
}

/** Upright bars in one colour. Tapping one names it and says how much, so no bar needs a number of its own. */
@Composable
fun Bars(title: String, bars: List<Bar>, note: String? = null, show: (Int) -> String) {
    val scheme = MaterialTheme.colorScheme
    val top = bars.maxOf { it.value }.coerceAtLeast(1)
    var picked by remember(bars) { mutableStateOf<Int?>(null) }
    val large = LocalDensity.current.fontScale > 1.3f
    Surface(Modifier.fillMaxWidth().padding(top = 12.dp), shape = MaterialTheme.shapes.extraLarge, color = scheme.surfaceContainer) {
        Column(Modifier.padding(16.dp)) {
            val one = picked?.let { bars.getOrNull(it) }
            Text(one?.let { show(it.value) } ?: title, style = MaterialTheme.typography.titleMediumEmphasized)
            Text(one?.name ?: note ?: "Most: ${show(top)}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().height(132.dp).padding(top = 12.dp), Arrangement.spacedBy(2.dp), Alignment.Bottom) {
                bars.forEachIndexed { i, b ->
                    val part by animateFloatAsState(b.value / top.toFloat(), MaterialTheme.motionScheme.defaultSpatialSpec(), label = "bar")
                    // The whole column takes the tap, not only the bar.
                    Box(
                        Modifier.weight(1f).fillMaxHeight().selectable(i == picked, remember { MutableInteractionSource() }, null) { picked = if (picked == i) null else i }.semantics { contentDescription = "${b.name}: ${show(b.value)}" },
                        Alignment.BottomCenter,
                    ) {
                        Box(
                            Modifier.fillMaxWidth(if (bars.size > 14) 1f else 0.6f).fillMaxHeight(part.coerceIn(0.012f, 1f)).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(if (b.value == 0) scheme.outlineVariant else if (picked == null || picked == i) scheme.primary else scheme.primary.copy(alpha = 0.4f)),
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(2.dp)) {
                bars.forEach { b -> Box(Modifier.weight(1f), Alignment.Center) { Text(if (large) b.short.take(if (b.short.all(Char::isDigit)) 2 else 1) else b.short, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Visible, textAlign = TextAlign.Center) } }
            }
        }
    }
}

/** Lying bars with their names, longest first. */
@Composable
private fun Meters(list: List<Pair<String, Int>>) {
    val top = list.maxOf { it.second }.coerceAtLeast(1)
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp)) {
            list.forEach { (name, seconds) ->
                Column(Modifier.semantics(mergeDescendants = true) {}) {
                    Row { Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium); Text(Reading.duration(seconds), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Box(Modifier.padding(top = 4.dp).fillMaxWidth(seconds / top.toFloat()).height(8.dp).clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(MaterialTheme.colorScheme.primary))
                }
            }
        }
    }
}
