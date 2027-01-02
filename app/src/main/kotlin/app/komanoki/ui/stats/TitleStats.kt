package app.komanoki.ui.stats

import app.komanoki.data.Reading
import app.komanoki.ui.detail.Number
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import app.komanoki.LocalContainer
import app.komanoki.data.Chapter
import app.komanoki.data.Manga
import app.komanoki.data.Session
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** How long and how often one title was read. */
@Composable
fun TitleStatsSheet(manga: Manga, chapters: List<Chapter>, close: () -> Unit) {
    val c = LocalContainer.current
    val sittings by produceState<List<Session>?>(null, manga.id) { value = c.db.taste().of(manga.id) }
    val locale = LocalConfiguration.current.locales[0]
    ModalBottomSheet(close) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(8.dp)) {
            Text("Your time with it", Modifier.padding(8.dp), style = MaterialTheme.typography.headlineSmallEmphasized)
            val all = sittings ?: return@Column
            if (all.isEmpty()) { Text("Nothing counted yet. Read a chapter and it shows up here.", Modifier.padding(8.dp)); return@Column }
            val seconds = all.sumOf { it.seconds }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Number(Reading.duration(seconds), "Time reading", Modifier.weight(1f))
                Number("${all.size}", if (all.size == 1) "Sitting" else "Sittings", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Number("${chapters.count { it.read }}", "Chapters read", Modifier.weight(1f))
                Number(Reading.duration(seconds / all.size), "Usual sitting", Modifier.weight(1f))
            }
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now()
            val days = all.groupBy { Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() }
            Bars("Minutes in the last two weeks", (13 downTo 0).map { back ->
                val d = today.minusDays(back.toLong())
                Bar(if (back % 7 == 0) "${d.dayOfMonth}" else "", d.format(DateTimeFormatter.ofPattern("EEEE d MMMM", locale)), days[d].orEmpty().sumOf { it.seconds } / 60)
            }) { Reading.duration(it * 60) }
            Text(
                "Started ${DateUtils.getRelativeTimeSpanString(all.minOf { it.startedAt })}, last read ${DateUtils.getRelativeTimeSpanString(all.maxOf { it.startedAt })}",
                Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
