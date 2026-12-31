package app.komanoki.ui.activity

import android.app.Activity
import android.text.format.DateUtils
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.komanoki.Container
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Chapter
import app.komanoki.data.Db
import app.komanoki.data.Download
import app.komanoki.data.Manga
import app.komanoki.ui.Go
import app.komanoki.ui.components.BigBar
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.Column720
import app.komanoki.ui.components.Confirm
import app.komanoki.ui.components.CoverImage
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Page
import app.komanoki.ui.components.SearchField
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.Tool
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.add
import uy.kohesive.injekt.api.get

private enum class ActivityTab(val label: String) { Updates("New"), History("History"), Calendar("Upcoming") }

class ActivityViewModel(private val c: Container) : ViewModel() {
    val updates = c.db.chapters().updates(400).map { it.groupBy { u -> day(u.chapter.foundAt) }.toList() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val history = c.db.manga().reading(500).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val upcoming = c.db.manga().upcoming().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val progress = MutableStateFlow<Float?>(null)

    fun refresh() {
        if (progress.value != null) return
        progress.value = 0f
        viewModelScope.launch {
            try { c.library.refreshLibrary { progress.value = it } } finally { progress.value = null }
        }
    }

    fun act(block: suspend Db.() -> Unit) = viewModelScope.launch { c.db.block() }
    fun download(chapter: Chapter) = viewModelScope.launch { c.downloads.add(listOf(chapter)) }
}

private fun day(at: Long) = DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.DAY_IN_MILLIS).toString()

@Composable
fun ActivityScreen(go: Go) {
    val c = LocalContainer.current
    val vm = viewModel { ActivityViewModel(c) }
    val updates by vm.updates.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val upcoming by vm.upcoming.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(ActivityTab.Updates) }
    var find by rememberSaveable { mutableStateOf("") }
    var clear by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Page(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            Column {
                BigBar("Activity", scroll) {
                    if (tab == ActivityTab.Updates) Tool(R.drawable.ic_refresh, "Look for new chapters", progress == null, vm::refresh)
                    if (tab != ActivityTab.Calendar) Tool(R.drawable.ic_delete_sweep, if (tab == ActivityTab.History) "Clear history" else "Clear this list") { clear = true }
                }
                AnimatedVisibility(progress != null) { LinearWavyProgressIndicator({ progress ?: 1f }, Modifier.fillMaxWidth().padding(16.dp, 4.dp)) }
            }
        },
    ) { padding ->
        Column720 {
            LazyColumn(
                Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, padding.calculateTopPadding(), 16.dp, padding.calculateBottomPadding() + 24.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                item(key = "tabs") { Choice(ActivityTab.entries, tab, { tab = it }, { it.label }, Modifier.padding(bottom = 8.dp)) }
                when (tab) {
                    ActivityTab.Updates -> {
                        val days = updates
                        if (days != null && days.isEmpty()) item(key = "none") {
                            Message(R.drawable.ic_update, "No new chapters", "New chapters of titles in your library are listed here once a check finds them.", action = "Check now", onAction = vm::refresh)
                        }
                        days?.forEach { (day, items) ->
                            item(key = "d$day") { SectionTitle(day) }
                            itemsIndexed(items, key = { _, u -> "u${u.chapter.id}" }) { i, u ->
                                Line(
                                    u.manga.title, i, items.size, body = u.chapter.name + if (u.chapter.read) " · read" else "",
                                    lead = { CoverImage(u.manga, Modifier.width(44.dp).aspectRatio(0.7f).clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Open title") { go.open(u.manga, "updates") }) },
                                    trail = {
                                        if (u.chapter.downloaded) Symbol(R.drawable.ic_download_done, "Saved on this device")
                                        else Tool(R.drawable.ic_download, "Download ${u.chapter.name}") { vm.download(u.chapter) }
                                    },
                                    onLong = { vm.act { chapters().setRead(u.chapter.id, !u.chapter.read) } },
                                ) { go.read(u.chapter, u.manga) }
                            }
                        }
                    }
                    ActivityTab.History -> {
                        val all = history
                        if (!all.isNullOrEmpty()) item(key = "find") { SearchField(find, { find = it }, "Find in history", Modifier.padding(bottom = 4.dp)) }
                        if (all != null && all.isEmpty()) item(key = "noh") { Message(R.drawable.ic_history, "No history yet", "Whatever you read lands here, so you can pick it up again.") }
                        all.orEmpty().filter { it.manga.title.contains(find.trim(), ignoreCase = true) }.groupBy { day(it.manga.lastReadAt) }.forEach { (day, items) ->
                            item(key = "h$day") { SectionTitle(day) }
                            itemsIndexed(items, key = { _, r -> "r${r.manga.id}" }) { i, r ->
                                Line(
                                    r.manga.title, i, items.size, body = r.chapterName,
                                    lead = { CoverImage(r.manga, Modifier.width(44.dp).aspectRatio(0.7f).clip(MaterialTheme.shapes.medium).clickable(onClickLabel = "Open title") { go.open(r.manga, "history") }) },
                                    trail = { Tool(R.drawable.ic_delete, "Forget ${r.manga.title}") { vm.act { manga().forget(r.manga.id) } } },
                                ) { scope.launch { (c.library.resumeTarget(r.manga.id) ?: c.db.chapters().get(r.chapterId))?.let { go.read(it, r.manga) } } }
                            }
                        }
                    }
                    ActivityTab.Calendar -> item(key = "calendar") { Upcoming(upcoming) { go.open(it, "upcoming") } }
                }
            }
        }
    }
    if (clear) {
        val history = tab == ActivityTab.History
        Confirm(
            if (history) "Clear all history?" else "Clear this list?", if (history) "Your place in every title is forgotten. Read marks stay." else "The chapters themselves stay where they are.",
            "Clear", R.drawable.ic_delete_sweep, { clear = false },
        ) { vm.act { if (history) manga().forgetAll() else chapters().clearUpdates() } }
    }
}

/** A month with a mark on every day a chapter is likely, and what is due on the chosen day. */
@Composable
private fun Upcoming(items: List<Manga>, open: (Manga) -> Unit) {
    val byDay = remember(items) { items.groupBy { LocalDate.ofEpochDay(it.nextAt / 86_400_000L) } }
    val today = remember { LocalDate.now() }
    var month by remember { mutableStateOf(YearMonth.now()) }
    var picked by remember { mutableStateOf<LocalDate?>(null) }
    val locale = LocalConfiguration.current.locales[0]
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = scheme.surfaceContainer) {
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(month.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale)), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleLargeEmphasized)
                    Tool(R.drawable.ic_keyboard_arrow_up, "Previous month") { month = month.minusMonths(1) }
                    Tool(R.drawable.ic_keyboard_arrow_down, "Next month") { month = month.plusMonths(1) }
                }
                val first = WeekFields.of(locale).firstDayOfWeek
                val lead = (month.atDay(1).dayOfWeek.value - first.value + 7) % 7
                Row { repeat(7) { Text(first.plus(it.toLong()).getDisplayName(java.time.format.TextStyle.NARROW, locale), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant) } }
                val cells = lead + month.lengthOfMonth()
                for (row in 0 until (cells + 6) / 7) Row {
                    for (col in 0 until 7) {
                        val n = row * 7 + col - lead + 1
                        if (n !in 1..month.lengthOfMonth()) { Box(Modifier.weight(1f)); continue }
                        val date = month.atDay(n)
                        val due = byDay[date].orEmpty().size
                        val back = when { date == picked -> scheme.primary; due > 0 -> scheme.primaryContainer; else -> Color.Transparent }
                        Box(
                            Modifier.weight(1f).aspectRatio(1f).padding(3.dp).clip((if (due > 0) MaterialShapes.Cookie9Sided else MaterialShapes.Circle).toShape()).background(back)
                                .clickable(enabled = due > 0) { picked = if (picked == date) null else date }
                                .semantics { contentDescription = "$date" + if (due > 0) ", $due expected" else "" },
                            Alignment.Center,
                        ) {
                            Text("$n", color = when { date == picked -> scheme.onPrimary; due > 0 -> scheme.onPrimaryContainer; date < today -> scheme.outline; else -> scheme.onSurface }, fontWeight = if (date == today) FontWeight.ExtraBold else null)
                        }
                    }
                }
            }
        }
        Text("Dates are guessed from how often each title usually updates.", Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        val shown = byDay.filterKeys { picked == null || it == picked }.toSortedMap()
        shown.forEach { (date, list) ->
            SectionTitle(when (date) { today -> "Today"; today.plusDays(1) -> "Tomorrow"; else -> date.format(DateTimeFormatter.ofPattern("EEEE d MMMM", locale)) })
            list.forEachIndexed { i, m -> Line(m.title, i, list.size, lead = { CoverImage(m, Modifier.width(44.dp).aspectRatio(0.7f).clip(MaterialTheme.shapes.medium)) }) { open(m) } }
        }
        if (items.isEmpty()) Message(R.drawable.ic_calendar_month, "Nothing predicted yet", "Once titles in your library have a rhythm, their next chapters show up here.")
    }
}
