package app.komanoki.ui.browse

import app.komanoki.widget.pinSource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextOverflow
import app.komanoki.data.SourceSort
import app.komanoki.ui.ServersKey
import app.komanoki.ui.components.BroughtIcon
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Update
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Manga
import app.komanoki.data.Settings
import app.komanoki.data.friendly
import app.komanoki.extension.ExtensionState
import app.komanoki.extension.Extensions
import app.komanoki.extension.Installed
import app.komanoki.extension.Offer
import app.komanoki.extension.Stores
import app.komanoki.extension.Untrusted
import app.komanoki.source.LocalCatalog
import app.komanoki.source.Origin
import app.komanoki.source.SourceInfo
import app.komanoki.ui.DuplicatesKey
import app.komanoki.ui.ExtensionKey
import app.komanoki.ui.Go
import app.komanoki.ui.MigrateKey
import app.komanoki.ui.SearchKey
import app.komanoki.ui.GenresKey
import app.komanoki.ui.SourceKey
import app.komanoki.ui.SourceSettingsKey
import app.komanoki.ui.SourcesKey
import app.komanoki.ui.StoresKey
import app.komanoki.ui.components.Ask
import app.komanoki.ui.components.BigBar
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.ChoiceStrip
import app.komanoki.ui.components.Column720
import app.komanoki.ui.components.Confirm
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.Page
import app.komanoki.ui.components.Pill
import app.komanoki.ui.components.SearchField
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.SourceIcon
import app.komanoki.ui.components.SubPage
import app.komanoki.ui.components.Symbol
import app.komanoki.ui.components.Tool
import app.komanoki.ui.components.languageName
import app.komanoki.ui.components.rowColors
import app.komanoki.ui.theme.LocalSettings
import coil3.compose.AsyncImage
import eu.kanade.tachiyomi.jsplugin.model.JsPlugin
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class BrowseTab(val label: String) { Sources("Sources"), Extensions("Extensions"), Migrate("Move") }

@Composable
fun BrowseScreen(go: Go) {
    val c = LocalContainer.current
    var tab by rememberSaveable { mutableStateOf(BrowseTab.Sources) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val snackbar = remember { SnackbarHostState() }
    val state by c.extensions.state.collectAsStateWithLifecycle()
    val offers by c.extensions.offers.collectAsStateWithLifecycle()
    val pluginOffers by c.plugins.offers.collectAsStateWithLifecycle()
    val waiting = remember(state, offers, pluginOffers) { c.extensions.updates(state, offers).size + c.plugins.updates(pluginOffers).size }
    Page(
        Modifier.nestedScroll(scroll.nestedScrollConnection), snackbar = snackbar,
        topBar = {
            BigBar("Browse", scroll) {
                Tool(R.drawable.ic_search, "Search your sources") { go.to(SearchKey()) }
                if (tab == BrowseTab.Extensions) Tool(R.drawable.ic_link, "Extension stores") { go.to(StoresKey) }
                else Tool(R.drawable.ic_translate, "Choose sources") { go.to(SourcesKey) }
            }
        },
    ) { padding ->
        Column720 {
            LazyColumn(
                Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, padding.calculateTopPadding(), 16.dp, padding.calculateBottomPadding() + 24.dp),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                item(key = "tabs") {
                    Choice(BrowseTab.entries, tab, { tab = it }, { if (it == BrowseTab.Extensions && waiting > 0) "$waiting updates" else it.label }, Modifier.padding(bottom = 12.dp))
                }
                when (tab) {
                    BrowseTab.Sources -> item(key = "sources") { SourceList(go) { snackbar.showSnackbar(it) } }
                    BrowseTab.Extensions -> item(key = "extensions") { ExtensionList(go, snackbar) }
                    BrowseTab.Migrate -> item(key = "migrate") { MigrateList(go) }
                }
            }
        }
    }
}

@Composable
private fun Lines(content: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) { content() }

@Composable
private fun SourceList(go: Go, say: suspend (String) -> Unit) {
    val c = LocalContainer.current
    val enabled by produceState<List<SourceInfo>?>(null) { withContext(Dispatchers.Default) { c.catalogs.enabled }.collect { value = it } }
    val list = enabled ?: return Box(Modifier.fillMaxWidth().height(200.dp), Alignment.Center) { LoadingIndicator(Modifier.size(56.dp)) }
    val last = LocalSettings.current.sourceId
    val order = LocalSettings.current.sourceSort
    val grid = LocalSettings.current.sourceGrid
    val wide = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f) 2 else 4
    val context = LocalContext.current
    val health by remember { c.db.health().all() }.collectAsStateWithLifecycle(emptyList())
    val known = remember(health) { health.associateBy { it.source } }
    var arranging by remember { mutableStateOf(false) }
    if (arranging) SourceOrder { arranging = false }
    Lines {
        Line("Browse by genre", 0, 2, R.drawable.ic_label, "Action, romance, isekai and more, from all your sources") { go.to(GenresKey) }
        Line("Order and source sets", 1, 2, R.drawable.ic_swap_vert, order.label) { arranging = true }
        listOf(false to "Manga", true to "Novels").forEach { (novel, title) ->
            val part = list.filter { it.novel == novel }.ordered(order, last, known)
            if (part.isEmpty()) return@forEach
            SectionTitle(title)
            if (grid) {
                part.chunked(wide).forEach { row ->
                    Row(Modifier.padding(vertical = 2.dp), Arrangement.spacedBy(6.dp)) {
                        row.forEach { s ->
                            Column(
                                Modifier.weight(1f).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainer)
                                    .combinedClickable(onLongClickLabel = "Put on home screen", onLongClick = { if (!pinSource(context, s.id, s.name)) c.scope.launch { say("Your launcher does not take icons") } }) { c.settings.update { copy(sourceId = s.id) }; go.to(SourceKey(s.id)) }
                                    .padding(6.dp, 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) { SourceIcon(s, Modifier.size(44.dp)); Text(s.name, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                        repeat(wide - row.size) { Box(Modifier.weight(1f)) }
                    }
                }
            } else part.forEachIndexed { i, s ->
                Line(
                    s.name, i, part.size, body = listOfNotNull(languageName(s.lang), "last used".takeIf { s.id == last }).joinToString(" · "),
                    lead = { SourceIcon(s, Modifier.size(40.dp)) },
                    trail = {
                        Row {
                            if (order == SourceSort.Mine) Tool(R.drawable.ic_push_pin, "Move ${s.name} to the top") { c.catalogs.moveToFront(s.id) }
                            if (s.origin == Origin.Extension || s.origin == Origin.Plugin || s.origin == Origin.Library) Tool(R.drawable.ic_tune, "Settings of ${s.name}") { go.to(SourceSettingsKey(s.id)) }
                        }
                    },
                    onLong = { if (!pinSource(context, s.id, s.name)) c.scope.launch { say("Your launcher does not take icons") } },
                ) { c.settings.update { copy(sourceId = s.id) }; go.to(SourceKey(s.id)) }
            }
        }
        SectionTitle("Yours")
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) c.scope.launch { say(try { c.addBooks(uris) } catch (e: Exception) { e.friendly() }) } }
        Line("Comics on this device", 0, 5, R.drawable.ic_folder, "What you added yourself") { go.to(SourceKey(LocalCatalog.COMICS)) }
        Line("Novels on this device", 1, 5, R.drawable.ic_text_fields) { go.to(SourceKey(LocalCatalog.NOVELS)) }
        Line("Add files", 2, 5, R.drawable.ic_upload_file, "EPUB, CBZ, ZIP, PDF or plain text") { pick.launch(arrayOf("application/pdf", "text/plain", "application/epub+zip", "application/zip", "application/vnd.comicbook+zip", "application/x-cbz", "application/octet-stream")) }
        Line("Book catalogues", 3, 5, R.drawable.ic_local_library, "Calibre, Kavita, Komga and free libraries") { go.to(ServersKey) }
        Line("All sources", 4, 5, R.drawable.ic_add, "Hundreds more, in many languages") { go.to(SourcesKey) }
    }
}

@Composable
private fun ExtensionList(go: Go, snackbar: SnackbarHostState) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    val s = LocalSettings.current
    val state by c.extensions.state.collectAsStateWithLifecycle()
    val offers by c.extensions.offers.collectAsStateWithLifecycle()
    val busy by c.extensions.busy.collectAsStateWithLifecycle()
    val stores by c.stores.stores.collectAsStateWithLifecycle()
    val scripts by c.plugins.installed.collectAsStateWithLifecycle()
    val pluginOffers by c.plugins.offers.collectAsStateWithLifecycle()
    val pluginBusy by c.plugins.busy.collectAsStateWithLifecycle()
    val lists by c.plugins.lists.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var novels by rememberSaveable { mutableStateOf(false) }
    var lang by rememberSaveable { mutableStateOf<String?>("en") }
    var loading by remember { mutableStateOf(false) }
    var trust by remember { mutableStateOf<Untrusted?>(null) }

    fun attempt(block: suspend () -> Unit) = c.scope.launch {
        try {
            block()
        } catch (e: Exception) {
            snackbar.showSnackbar(e.friendly())
        }
    }
    LaunchedEffect(stores, lists) {
        if (stores.isEmpty() && lists.isEmpty()) return@LaunchedEffect
        loading = true
        val failed = c.extensions.refreshOffers().map { it.name } + c.plugins.refresh()
        loading = false
        if (failed.isNotEmpty()) snackbar.showSnackbar("Did not answer: ${failed.joinToString()}")
    }

    Lines {
        if (stores.isEmpty() && lists.isEmpty() && state == ExtensionState() && scripts.isEmpty()) {
            Message(
                R.drawable.ic_extension, "More sources from others",
                "Extensions add sites to Komanoki. They work with stores made for Tachiyomi and Mihon, and with LNReader novel plugins. Add the address of a store you trust.",
                action = "Add a store", onAction = { go.to(StoresKey) },
            )
            return@Lines
        }
        SearchField(text, { text = it }, "Find an extension")
        Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Choice(listOf(false, true), novels, { novels = it }, { if (it) "Novels" else "Manga" }, Modifier.weight(1f))
            if (loading) LoadingIndicator(Modifier.size(40.dp))
        }
        fun match(name: String) = name.contains(text.trim(), ignoreCase = true)

        val updates = c.extensions.updates(state, offers).filter { match(it.name) }
        val scriptUpdates = c.plugins.updates(pluginOffers).filter { match(it.name) }
        if (updates.isNotEmpty() || scriptUpdates.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Updates", Modifier.weight(1f))
                FilledTonalButton({
                    attempt { updates.forEach { c.extensions.install(it, s.systemInstall) }; scriptUpdates.forEach { c.plugins.install(it) } }
                }, ButtonDefaults.shapes()) { Text("Update all") }
            }
            updates.forEachIndexed { i, o -> OfferLine(o, i, updates.size, busy[o.pkg], "Update") { attempt { c.extensions.install(o, s.systemInstall) } } }
            scriptUpdates.forEachIndexed { i, p -> PluginLine(p, i, scriptUpdates.size, p.id in pluginBusy, "Update") { attempt { c.plugins.install(p) } } }
        }
        val untrusted = state.untrusted.filter { match(it.name) }
        if (untrusted.isNotEmpty()) {
            SectionTitle("Waiting for your trust")
            untrusted.forEachIndexed { i, e ->
                Line(e.name, i, untrusted.size, R.drawable.ic_warning, "Not from one of your stores. It has not run yet") { trust = e }
            }
        }
        val installed = state.installed.filter { it.novel == novels && match(it.name) }
        val mine = if (novels) scripts.filter { match(it.name) } else emptyList()
        if (installed.isNotEmpty() || mine.isNotEmpty()) {
            SectionTitle("Installed")
            installed.forEachIndexed { i, e ->
                Line(
                    e.name, i, installed.size, body = "${languageName(e.lang)} · ${e.versionName}" + if (e.sources.size > 1) " · ${e.sources.size} sources" else "",
                    lead = { BroughtIcon(e.icon, Modifier.size(40.dp)) },
                    trail = { Tool(R.drawable.ic_settings, "About ${e.name}") { go.to(ExtensionKey(e.pkg)) } },
                ) { e.sources.firstOrNull { x -> c.catalogs.enabled.value.any { it.id == x.id } }.let { first -> if (first != null) go.to(SourceKey(first.id)) else go.to(ExtensionKey(e.pkg)) } }
            }
            mine.forEachIndexed { i, p ->
                Line(
                    p.name, i, mine.size, body = "${languageName(p.lang)} · ${p.version}",
                    lead = { BroughtIcon(p.iconUrl, Modifier.size(40.dp)) },
                    trail = { Tool(R.drawable.ic_delete, "Remove ${p.name}") { c.plugins.pluginOf(p.id)?.let { c.plugins.uninstall(it.id) } } },
                ) { go.to(SourceKey(p.id)) }
            }
        }
        val bad = state.unusable.filter { match(it.name) }
        if (bad.isNotEmpty()) {
            SectionTitle("Not usable")
            bad.forEachIndexed { i, e ->
                Line(e.name, i, bad.size, R.drawable.ic_warning, e.reason, trail = { Tool(R.drawable.ic_delete, "Remove ${e.name}") { attempt { c.extensions.uninstall(e.pkg) } } }) {}
            }
        }

        val have = remember(state) { state.run { installed.map { it.pkg } + untrusted.map { it.pkg } + unusable.map { it.pkg } }.toSet() }
        val haveScripts = remember(scripts) { scripts.mapNotNull { c.plugins.pluginOf(it.id)?.id }.toSet() }
        val open = offers.orEmpty().filter { it.novel == novels && it.pkg !in have && (s.showAdult || !it.adult) && c.extensions.supported(it) }
        val openScripts = if (novels) pluginOffers.orEmpty().filter { it.id !in haveScripts } else emptyList()
        val langs = remember(open, openScripts) {
            listOf<String?>(null) + (open.map { it.lang } + openScripts.map { it.langCode() }).groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        }
        if (langs.size > 1) {
            SectionTitle("Available")
            ChoiceStrip(langs, lang.takeIf { it in langs }, { lang = it }, ::languageName, Modifier.padding(bottom = 8.dp))
            // Someone who types a name wants that one, whatever its language.
            val chosen = lang.takeIf { it in langs && text.isBlank() }
            // Long lists stay light: the search field finds the rest.
            val shown = open.filter { (chosen == null || it.lang == chosen) && (match(it.name) || it.sources.any(::match)) }.take(LIMIT)
            val shownScripts = openScripts.filter { (chosen == null || it.langCode() == chosen) && match(it.name) }.take(LIMIT)
            shown.forEachIndexed { i, o -> OfferLine(o, i, shown.size, busy[o.pkg], "Install") { attempt { c.extensions.install(o, s.systemInstall) } } }
            shownScripts.forEachIndexed { i, p -> PluginLine(p, i, shownScripts.size, p.id in pluginBusy, "Install") { attempt { c.plugins.install(p) } } }
            if (shown.size == LIMIT || shownScripts.size == LIMIT) {
                Text("Showing the first $LIMIT. Search to find others.", Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (!loading && offers?.isEmpty() == true && novels.not()) {
            Text("Your stores offer nothing for this.", Modifier.padding(8.dp))
        }
    }
    trust?.let { e ->
        Confirm(
            "Trust ${e.name}?",
            "An extension runs with the same rights as Komanoki. Only trust one if you know where it came from.\n\nSigned by ${e.signature.take(16)}…",
            "Trust", R.drawable.ic_warning, { trust = null },
        ) { c.extensions.trust(e) }
    }
}

private const val LIMIT = 40

@Composable
private fun OfferLine(o: Offer, i: Int, n: Int, progress: Float?, action: String, onClick: () -> Unit) = Line(
    o.name, i, n, body = listOf(languageName(o.lang), o.versionName, o.store.name).joinToString(" · "),
    lead = { BroughtIcon(o.icon, Modifier.size(40.dp)) },
    trail = {
        if (progress != null) CircularWavyProgressIndicator({ progress }, Modifier.size(32.dp))
        else Tool(R.drawable.ic_download, "$action ${o.name}", onClick = onClick)
    },
    onClick = onClick,
)

@Composable
private fun PluginLine(p: JsPlugin, i: Int, n: Int, busy: Boolean, action: String, onClick: () -> Unit) = Line(
    p.name, i, n, body = listOf(languageName(p.langCode()), p.version, p.site.substringAfter("://")).joinToString(" · "),
    lead = { BroughtIcon(p.iconUrl, Modifier.size(40.dp)) },
    trail = { if (busy) LoadingIndicator(Modifier.size(32.dp)) else Tool(R.drawable.ic_download, "$action ${p.name}", onClick = onClick) },
    onClick = onClick,
)

@Composable
private fun MigrateList(go: Go) {
    val c = LocalContainer.current
    val counts by remember { c.db.manga().sourceCounts() }.collectAsStateWithLifecycle(emptyList())
    val all by produceState(emptyList<SourceInfo>()) { withContext(Dispatchers.Default) { c.catalogs.all }.collect { value = it } }
    val scope = rememberCoroutineScope()
    Lines {
        Text(
            "Move titles to another source when one closes or falls behind. Your progress, shelves and trackers move along.",
            Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val health by remember { c.db.health().all() }.collectAsStateWithLifecycle(emptyList())
        // Gone, or failing nearly every time on this device.
        val dead = counts.filter { n -> all.isNotEmpty() && n.source > 0 && (all.none { it.id == n.source && !it.broken } || (health.firstOrNull { it.source == n.source }?.score ?: 1f) < 0.2f) }
        Line(
            "Fix titles that stopped working", 0, 2, R.drawable.ic_build,
            if (dead.isEmpty()) "Every source in your library is answering" else "${dead.sumOf { it.titles }} titles from ${dead.size} ${if (dead.size == 1) "source" else "sources"} can be found elsewhere", enabled = dead.isNotEmpty(),
        ) { scope.launch { go.to(MigrateKey(dead.flatMap { n -> c.db.manga().ofSource(n.source).first().map { it.id } })) } }
        Line("Find duplicates", 1, 2, R.drawable.ic_content_copy, "The same title saved from more than one source") { go.to(DuplicatesKey) }
        Box(Modifier.height(12.dp))
        val rows = counts.map { n -> n to all.firstOrNull { it.id == n.source } }.sortedByDescending { it.first.titles }
        rows.forEachIndexed { i, (n, info) ->
            Line(
                info?.name ?: "Missing source", i, rows.size, body = if (n.titles == 1) "1 title" else "${n.titles} titles",
                lead = { if (info != null) SourceIcon(info, Modifier.size(40.dp)) else Symbol(R.drawable.ic_warning) },
                trail = { Symbol(R.drawable.ic_swap_horiz) },
            ) { scope.launch { go.to(MigrateKey(c.db.manga().ofSource(n.source).first().map { it.id })) } }
        }
        if (rows.isEmpty()) Message(R.drawable.ic_swap_horiz, "Nothing to move", "Titles in your library show up here, grouped by source.")
    }
}

@Composable
fun StoresScreen(back: () -> Unit) {
    val c = LocalContainer.current
    val stores by c.stores.stores.collectAsStateWithLifecycle()
    val lists by c.plugins.lists.collectAsStateWithLifecycle()
    val pending by c.pendingStore.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf<Boolean?>(null) }
    var remove by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { snackbar.showSnackbar(runCatching { c.extensions.installFile(uri); "Added. Trust it under Extensions to use it" }.getOrElse { it.friendly() }) }
    }
    fun add(url: String, novel: Boolean) = scope.launch {
        busy = true
        val message = try {
            if (novel || "plugins" in url.substringAfterLast('/')) { c.plugins.addList(url); "Plugin list added" } else "${c.stores.add(url).name} added"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "That did not work: ${e.friendly()}"
        }
        busy = false
        snackbar.showSnackbar(message)
    }
    SubPage("Extension stores", back, { if (busy) LoadingIndicator(Modifier.size(40.dp)) }, snackbar) {
        item {
            Text(
                "A store decides which code runs in Komanoki. Extensions signed by its key are trusted without asking, so only add stores you trust.",
                Modifier.padding(8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item { SectionTitle("Stores") }
        val rows = stores.size + 1
        itemsIndexed(stores, key = { _, s -> s.url }) { i, s ->
            Line(s.name, i, rows, R.drawable.ic_hub, s.website.ifEmpty { s.url }, trail = { Tool(R.drawable.ic_delete, "Remove ${s.name}") { remove = s.name to { c.stores.remove(s.url) } } }) {}
        }
        item(key = "add") { Line("Add a store", stores.size, rows, R.drawable.ic_add, "Tachiyomi and Mihon format") { ask = false } }
        item { SectionTitle("Novel plugin lists") }
        itemsIndexed(lists, key = { _, l -> l }) { i, l ->
            Line(listName(l), i, lists.size + 1, R.drawable.ic_code, l, trail = { Tool(R.drawable.ic_delete, "Remove") { remove = "this list" to { c.plugins.removeList(l) } } }) {}
        }
        item(key = "addlist") { Line("Add a plugin list", lists.size, lists.size + 1, R.drawable.ic_add, "LNReader format") { ask = true } }
        item { SectionTitle("From a file") }
        item { Line("Install an extension file", 0, 1, R.drawable.ic_upload_file, "An APK you already have") { pick.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream")) } }
    }
    ask?.let { novel ->
        Ask(if (novel) "Add a plugin list" else "Add a store", "Address", action = "Add", body = if (novel) "The address of a plugins.min.json" else "The address of an index.min.json or store file", close = { ask = null }) { add(it, novel) }
    }
    pending?.let { url ->
        Confirm(if ("plugins" in url.substringAfterLast('/')) "Add this plugin list?" else "Add this store?", "$url\n\nIts extensions will run in Komanoki without further questions.", "Add", R.drawable.ic_warning, { c.pendingStore.value = null }) { add(url, false) }
    }
    remove?.let { (name, action) ->
        Confirm("Remove $name?", "Extensions you installed from it stay, but need your trust again.", "Remove", R.drawable.ic_delete, { remove = null }) { action(); c.scope.launch { c.extensions.scan() } }
    }
}

@Composable
fun ExtensionScreen(pkg: String, go: Go) {
    val c = LocalContainer.current
    val state by c.extensions.state.collectAsStateWithLifecycle()
    val enabled by c.catalogs.enabled.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var remove by remember { mutableStateOf(false) }
    val e = state.installed.firstOrNull { it.pkg == pkg }
    LaunchedEffect(e == null) { if (e == null) go.back() }
    if (e == null) return
    SubPage(e.name, go.back, { Tool(R.drawable.ic_delete, "Uninstall") { remove = true } }) {
        item {
            Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                BroughtIcon(e.icon, Modifier.size(96.dp))
                Text(e.name, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.headlineSmallEmphasized)
                Row(Modifier.padding(top = 10.dp), Arrangement.spacedBy(6.dp)) {
                    Pill(e.versionName)
                    Pill(languageName(e.lang))
                    Pill(if (e.shared) "Shared with other apps" else "Only in Komanoki")
                }
            }
        }
        item { SectionTitle(if (e.sources.size == 1) "Source" else "Sources") }
        val sorted = e.sources.sortedBy { languageName(it.lang) }
        itemsIndexed(sorted, key = { _, s -> s.id }) { i, s ->
            val on = enabled.any { it.id == s.id }
            SegmentedListItem(
                checked = on, onCheckedChange = { c.catalogs.setEnabled(s.id, it) }, shapes = ListItemDefaults.segmentedShapes(i, sorted.size), colors = rowColors(false),
                supportingContent = { Text(languageName(s.lang)) },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (s is ConfigurableSource) Tool(R.drawable.ic_settings, "Settings of ${s.name}") { go.to(SourceSettingsKey(s.id)) }
                        Switch(on, null)
                    }
                },
            ) { Text(s.name) }
        }
        item { Text(e.pkg, Modifier.padding(8.dp, 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    if (remove) Confirm("Uninstall ${e.name}?", "Titles from it stay in your library, but cannot load until you install it again.", "Uninstall", R.drawable.ic_delete, { remove = false }) { c.scope.launch { c.extensions.uninstall(pkg) } }
}

/** Most lists live on GitHub, where the owner says more than the address. */
private fun listName(url: String): String {
    val parts = url.substringAfter("://").split('/')
    return if (parts[0] == "raw.githubusercontent.com") parts.getOrElse(1) { parts[0] } else parts[0]
}
