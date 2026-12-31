package app.komanoki.ui.sources

import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.source.SourceInfo
import app.komanoki.ui.components.ChoiceStrip
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SourceIcon
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.rowColors
import app.komanoki.ui.theme.LocalSettings
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Composable
fun SourcesScreen(back: () -> Unit) {
    val c = LocalContainer.current
    val settings = LocalSettings.current
    val all by produceState<List<SourceInfo>?>(null) { value = withContext(Dispatchers.Default) { c.catalogs.enabled; c.catalogs.all } }
    var text by rememberSaveable { mutableStateOf("") }
    var lang by rememberSaveable { mutableStateOf<String?>("en") }
    var broken by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sources") },
                navigationIcon = {
                    IconButton(onClick = back, shapes = IconButtonDefaults.shapes()) { Symbol(R.drawable.ic_arrow_back, "Back") }
                },
            )
        },
    ) { padding ->
        val list = all
        if (list == null) {
            Loading(Modifier.padding(padding))
            return@Scaffold
        }
        val enabled by c.catalogs.enabled.collectAsStateWithLifecycle()
        val on = remember(enabled) { enabled.mapTo(HashSet()) { it.id } }
        val allowed = remember(list, settings.showAdult, broken) {
            list.filter { (settings.showAdult || !it.adult) && (broken || !it.broken) }
        }
        // The most common languages first; the empty code stands for sites in several languages.
        val langs = remember(allowed) {
            listOf<String?>(null) + allowed.groupingBy { it.lang.lowercase() }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        }
        // Switched-on sources stay on top as they were when the screen opened, so rows do not jump under the finger.
        val first = remember { on.toSet() }
        val shown = remember(allowed, text, lang) {
            allowed.filter { (lang == null || it.lang.lowercase() == lang) && it.name.contains(text.trim(), ignoreCase = true) }
                .sortedBy { if (it.id in first) 0 else if (it.tested) 1 else 2 }
        }
        Box(Modifier.fillMaxSize(), Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 720.dp).fillMaxSize().imePadding(),
                contentPadding = PaddingValues(16.dp, padding.calculateTopPadding(), 16.dp, padding.calculateBottomPadding() + 32.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                item(key = "search") {
                    TextField(
                        text, { text = it }, Modifier.fillMaxWidth(), singleLine = true, shape = CircleShape,
                        placeholder = { Text("Find a site") }, leadingIcon = { Symbol(R.drawable.ic_search) },
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                        ),
                    )
                }
                item(key = "langs") {
                    ChoiceStrip(langs, lang, { lang = it }, ::languageName, Modifier.padding(top = 12.dp))
                }
                item(key = "count") {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${shown.size} ${if (shown.size == 1) "site" else "sites"} · ${enabled.size} on", Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FilterChip(broken, { broken = !broken }, { Text("Include broken") })
                    }
                }
                itemsIndexed(shown, key = { _, s -> s.id }, contentType = { _, _ -> "source" }) { i, s ->
                    val checked = s.id in on
                    SegmentedListItem(
                        checked = checked,
                        onCheckedChange = { c.catalogs.setEnabled(s.id, it) },
                        shapes = ListItemDefaults.segmentedShapes(i, shown.size),
                        colors = rowColors(tintSelected = false),
                        leadingContent = { SourceIcon(s.id, s.name, Modifier.size(36.dp)) },
                        supportingContent = {
                            Text(listOfNotNull(languageName(s.lang), s.kind, "tested".takeIf { s.tested }, "broken".takeIf { s.broken }).joinToString(" · "))
                        },
                        trailingContent = { Switch(checked, null) },
                    ) { Text(s.name) }
                }
                if (shown.isEmpty()) item(key = "none") { Message(R.drawable.ic_search, "No such site", "Try another name or language.") }
            }
        }
    }
}

private fun languageName(code: String?): String = when {
    code == null -> "All"
    code.isEmpty() || code == "all" || code == "multi" -> "Multilingual"
    else -> Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).ifEmpty { code }
}
