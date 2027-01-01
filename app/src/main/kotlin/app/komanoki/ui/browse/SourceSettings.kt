package app.komanoki.ui.browse

import android.annotation.SuppressLint
import android.view.ContextThemeWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceManager
import androidx.preference.TwoStatePreference
import app.komanoki.LocalContainer
import app.komanoki.R
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.komanoki.source.Catalog
import app.komanoki.source.ParserCatalog
import app.komanoki.source.SourceConfig
import app.komanoki.ui.Go
import app.komanoki.ui.WebKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.parsers.config.ConfigKey
import app.komanoki.ui.components.Ask
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.Message
import app.komanoki.ui.components.SectionTitle
import app.komanoki.ui.components.SubPage
import app.komanoki.ui.components.SwitchLine
import app.komanoki.ui.components.Symbol
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.preferenceKey
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

/** Shows the settings a source describes with Android's old preference classes as rows of our own. */
// Extensions fill in a PreferenceScreen, and this is the only way to make one without a preference fragment.
@SuppressLint("RestrictedApi")
@Composable
fun SourceSettingsScreen(id: Long, go: Go) {
    val c = LocalContainer.current
    val back = go.back
    val catalog by produceState<Catalog?>(null, id) { value = withContext(Dispatchers.IO) { runCatching { c.library.source(id) }.getOrNull() } }
    (catalog as? ParserCatalog)?.let { return SiteSettings(it, go) }
    val context = LocalContext.current
    val source by produceState<ConfigurableSource?>(null, id) { value = runCatching { c.library.source(id).configurable }.getOrNull() }
    val info = remember(id) { c.catalogs.info(id) }
    val screen = remember(source) {
        val s = source ?: return@remember null
        runCatching {
            val themed = ContextThemeWrapper(context, androidx.appcompat.R.style.Theme_AppCompat_DayNight)
            PreferenceManager(themed).run {
                sharedPreferencesName = s.preferenceKey()
                createPreferenceScreen(themed).also { s.setupPreferenceScreen(it) }
            }
        }.getOrNull()
    }
    // Preferences are plain objects; this redraws the rows after one changes.
    var version by remember { mutableIntStateOf(0) }
    var open by remember { mutableStateOf<Preference?>(null) }
    fun set(p: Preference, value: Any, store: () -> Unit) {
        if (p.onPreferenceChangeListener?.onPreferenceChange(p, value) != false) store()
        version++
    }
    SubPage(info?.name ?: "Source settings", back) {
        val rows = version.let { screen?.flat().orEmpty().filter { it.isVisible } }
        itemsIndexed(rows) { i, p ->
            val body = p.summary?.toString()?.let { if (p is ListPreference) it.replace("%s", p.entry?.toString().orEmpty()) else it }
            when (p) {
                is PreferenceCategory -> SectionTitle(p.title?.toString().orEmpty())
                is TwoStatePreference -> SwitchLine(p.title?.toString().orEmpty(), p.isChecked, i, rows.size, body = body, enabled = p.isEnabled) { on -> set(p, on) { p.isChecked = on } }
                else -> Line(p.title?.toString().orEmpty(), i, rows.size, body = body ?: (p as? ListPreference)?.entry?.toString(), enabled = p.isEnabled) {
                    if (p is ListPreference || p is MultiSelectListPreference || p is EditTextPreference) open = p
                    else { p.onPreferenceClickListener?.onPreferenceClick(p); version++ }
                }
            }
        }
        if (source == null || rows.isEmpty()) item { Message(R.drawable.ic_settings, "No settings", "This source has nothing to adjust.") }
    }
    when (val p = open) {
        is EditTextPreference -> Ask(p.title?.toString().orEmpty(), p.dialogTitle?.toString() ?: "Value", p.text.orEmpty(), body = p.dialogMessage?.toString(), close = { open = null }) { v -> set(p, v) { p.text = v } }
        is ListPreference -> Pick(p.title?.toString().orEmpty(), p.entries.orEmpty().map { it.toString() }, setOf(p.findIndexOfValue(p.value)), false, { open = null }) { picked ->
            picked.firstOrNull()?.let { i -> val v = p.entryValues[i].toString(); set(p, v) { p.value = v } }
        }
        is MultiSelectListPreference -> Pick(
            p.title?.toString().orEmpty(), p.entries.orEmpty().map { it.toString() },
            p.entryValues.orEmpty().withIndex().filter { it.value.toString() in p.values }.map { it.index }.toSet(), true, { open = null },
        ) { picked -> val v = picked.mapTo(HashSet()) { p.entryValues[it].toString() }; set(p, v) { p.values = v } }
        else -> {}
    }
}

private fun PreferenceGroup.flat(): List<Preference> = (0 until preferenceCount).flatMap { i ->
    val p = getPreference(i)
    if (p is PreferenceGroup) listOf(p) + p.flat() else listOf(p)
}

/** The settings every site of the parser library has, and the ones its parser asks for. */
@Composable
private fun SiteSettings(site: ParserCatalog, go: Go) {
    val scope = rememberCoroutineScope()
    val config = site.config
    var version by remember { mutableIntStateOf(0) }
    var picking by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    var servers by remember { mutableStateOf<ConfigKey.PreferredImageServer?>(null) }
    val keys = remember(site) { runCatching { site.keys }.getOrDefault(emptyList()) }
    val login = remember(site) { runCatching { site.login }.getOrNull() }
    val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value
    // Asked again after coming back from the site's login page.
    val user by produceState<String?>(null, site, resumed) {
        value = withContext(Dispatchers.IO) { runCatching { login?.takeIf { it.isAuthorized() }?.let { l -> runCatching { l.getUsername() }.getOrDefault("Signed in") } }.getOrNull() }
    }
    SubPage(site.info.name, go.back) {
        item(key = "t1") { SectionTitle("Address") }
        item(key = "address") {
            val now = version.let { site.address }
            Line(now, 0, 2, R.drawable.ic_public, if (config.domain == null) "The usual one. Others are tried when it fails" else "Changed from ${site.addresses.first()}") { picking = true }
        }
        item(key = "open") { Line("Open website", 1, 2, R.drawable.ic_open_in_new, "Pass a check here if the site asks for one") { go.to(WebKey("https://${site.address}", site.info.id)) } }
        if (login != null) {
            item(key = "t2") { SectionTitle("Account") }
            item(key = "login") { Line(user ?: "Sign in", 0, 1, R.drawable.ic_account_circle, if (user == null) "On the site's own page; some chapters need it" else "Tap to manage your account") { scope.launch { go.to(WebKey(login.authUrl, site.info.id)) } } }
        }
        val switches = keys.filter { it is ConfigKey.ShowSuspiciousContent || it is ConfigKey.SplitByTranslations }
        val image = keys.filterIsInstance<ConfigKey.PreferredImageServer>().firstOrNull()
        item(key = "t3") { SectionTitle("Loading") }
        val n = 1 + switches.size + if (image != null) 1 else 0
        item(key = "slow") { SwitchLine("Slow down", version.let { config.slow }, 0, n, R.drawable.ic_schedule, "Waits between requests, for sites that block fast readers") { config.slow = it; version++ } }
        itemsIndexed(switches, key = { _, k -> k.key }) { i, k ->
            @Suppress("UNCHECKED_CAST")
            val on = version.let { config[k as ConfigKey<Boolean>] }
            SwitchLine(if (k is ConfigKey.SplitByTranslations) "Separate translations" else "Show flagged titles", on, i + 1, n, if (k is ConfigKey.SplitByTranslations) R.drawable.ic_translate else R.drawable.ic_warning) { config.set(k.key, it); version++ }
        }
        if (image != null) item(key = "server") {
            val now = version.let { config[image] }
            Line("Image server", n - 1, n, R.drawable.ic_image, image.presetValues[now] ?: now ?: "Automatic") { servers = image }
        }
    }
    if (picking) {
        val list = site.addresses
        Pick("Address", list + "Another address", setOf(list.indexOf(site.address)), false, { picking = false }) { picked ->
            val i = picked.first()
            if (i == list.size) typing = true else { config.domain = list[i].takeIf { i > 0 }; version++ }
        }
    }
    if (typing) Ask("Another address", "For example ${site.addresses.first()}", body = "Use only an address you know belongs to this site.", close = { typing = false }) { text -> SourceConfig.host(text)?.let { config.domain = it; version++ } }
    servers?.let { key ->
        val options = key.presetValues.entries.toList()
        Pick("Image server", options.map { it.value ?: "Automatic" }, setOf(options.indexOfFirst { it.key == config[key] }), false, { servers = null }) { picked -> config.set(key.key, options[picked.first()].key); version++ }
    }
}

/** Choose from a list: one, which closes at once, or [many]. */
@Composable
fun Pick(title: String, options: List<String>, chosen: Set<Int>, many: Boolean, close: () -> Unit, onPick: (Set<Int>) -> Unit) {
    var now by remember { mutableStateOf(chosen) }
    AlertDialog(
        onDismissRequest = close, title = { Text(title) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                itemsIndexed(options) { i, option ->
                    SegmentedListItem(
                        selected = i in now,
                        onClick = { if (many) now = if (i in now) now - i else now + i else { close(); onPick(setOf(i)) } },
                        shapes = ListItemDefaults.segmentedShapes(i, options.size),
                        trailingContent = { if (i in now) Symbol(R.drawable.ic_check) },
                    ) { Text(option) }
                }
            }
        },
        confirmButton = { if (many) Button({ close(); onPick(now) }, shapes = ButtonDefaults.shapes()) { Text("Save") } },
        dismissButton = { TextButton(close, shapes = ButtonDefaults.shapes()) { Text("Cancel") } },
    )
}
