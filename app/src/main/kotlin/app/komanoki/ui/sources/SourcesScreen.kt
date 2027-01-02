package app.komanoki.ui.sources

import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Manga
import app.komanoki.data.friendly
import app.komanoki.source.Query
import app.komanoki.source.SourceInfo
import app.komanoki.ui.Go
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.ChoiceStrip
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Page
import app.komanoki.ui.components.SourceIcon
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.Tool
import app.komanoki.ui.components.languageName
import app.komanoki.ui.components.rowColors
import app.komanoki.ui.theme.LocalSettings
import eu.kanade.tachiyomi.source.builtin.model.BuiltinEngineType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.add

@Composable
fun SourcesScreen(go: Go) {
    val back = go.back
    val c = LocalContainer.current
    val settings = LocalSettings.current
    val all by produceState<List<SourceInfo>?>(null) { withContext(Dispatchers.Default) { c.catalogs.enabled; c.catalogs.all }.collect { value = it } }
    var novels by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var add by remember { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    var lang by rememberSaveable { mutableStateOf<String?>("en") }
    var broken by rememberSaveable { mutableStateOf(false) }

    Page(
        topBar = {
            TopAppBar(
                title = { Text("Sources") },
                navigationIcon = {
                    IconButton(onClick = back, shapes = IconButtonDefaults.shapes()) { Symbol(R.drawable.ic_arrow_back, "Back") }
                },
                actions = {
                    Tool(R.drawable.ic_add, "Add a site by address") { add = true }
                    Box {
                        Tool(R.drawable.ic_more_vert, "More") { menu = true }
                        DropdownMenu(menu, { menu = false }) {
                            fun some(pick: (SourceInfo) -> Boolean) = all.orEmpty().filter { it.novel == novels && (settings.showAdult || !it.adult) && !it.broken && (lang == null || it.lang.lowercase() == lang) && pick(it) }.map { it.id }
                            fun put(list: List<Long>) { menu = false; c.catalogs.replaceEnabled(c.catalogs.enabled.value.map { it.id } + list) }
                            DropdownMenuItem({ Text("Turn on all tested ones") }, { put(some { it.tested }) }, leadingIcon = { Symbol(R.drawable.ic_verified) })
                            DropdownMenuItem({ Text("Turn on all in this language") }, { put(some { true }) }, leadingIcon = { Symbol(R.drawable.ic_select_all) })
                            DropdownMenuItem({ Text("Turn off adult ones") }, { menu = false; c.catalogs.replaceEnabled(c.catalogs.enabled.value.filterNot { it.adult }.map { it.id }) }, leadingIcon = { Symbol(R.drawable.ic_visibility_off) })
                            DropdownMenuItem({ Text("Turn off all in this list") }, { menu = false; val off = some { true }.toSet(); c.catalogs.replaceEnabled(c.catalogs.enabled.value.map { it.id }.filterNot { it in off }) }, leadingIcon = { Symbol(R.drawable.ic_deselect) })
                        }
                    }
                },
            )
        },
    ) { padding ->
        val list = all
        if (list == null) {
            Loading(Modifier.padding(padding))
            return@Page
        }
        val enabled by c.catalogs.enabled.collectAsStateWithLifecycle()
        val on = remember(enabled) { enabled.mapTo(HashSet()) { it.id } }
        val allowed = remember(list, settings.showAdult, broken, novels) {
            list.filter { it.novel == novels && (settings.showAdult || !it.adult) && (broken || !it.broken) }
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
                item(key = "kind") { Choice(listOf(false, true), novels, { novels = it }, { if (it) "Novels" else "Manga" }, Modifier.padding(top = 12.dp)) }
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
                        leadingContent = { SourceIcon(s, Modifier.size(36.dp)) },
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
    if (add) AddSite({ add = false })
}

/** Many scanlation sites run the same few engines, so an address and the right engine are enough. */
@Composable
private fun AddSite(close: () -> Unit) {
    val c = LocalContainer.current
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var engine by rememberSaveable { mutableStateOf(BuiltinEngineType.MADARA) }
    var state by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = close, title = { Text("Add a site") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Works for sites built with Madara or MangaThemesia, which most scanlation groups use. Not sure which? Try one, then the other.")
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, shape = MaterialTheme.shapes.large)
                OutlinedTextField(url, { url = it }, label = { Text("Address") }, singleLine = true, shape = MaterialTheme.shapes.large)
                Choice(listOf(BuiltinEngineType.MADARA, BuiltinEngineType.MANGATHEMESIA), engine, { engine = it }, { if (it == BuiltinEngineType.MADARA) "Madara" else "Themesia" })
                state?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button({
                scope.launch {
                    state = "Checking the site"
                    val address = url.trim().let { if (it.startsWith("http")) it else "https://$it" }.removeSuffix("/")
                    state = try {
                        c.catalogs.addSite(name.trim(), address, engine)
                        val id = c.catalogs.enabled.first { list -> list.any { it.name == name.trim() } }.first { it.name == name.trim() }.id
                        val found = runCatching { c.library.list(id, Query(), 1, 0).items.size }.getOrDefault(0)
                        if (found > 0) null else { c.catalogs.removeSite(id); "No titles found there. Try the other engine" }
                    } catch (e: Exception) {
                        e.friendly()
                    }
                    if (state == null) close()
                }
            }, ButtonDefaults.shapes(), enabled = name.isNotBlank() && '.' in url) { Text("Add") }
        },
        dismissButton = { TextButton(close, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
    )
}
