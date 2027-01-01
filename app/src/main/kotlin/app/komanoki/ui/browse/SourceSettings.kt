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
fun SourceSettingsScreen(id: Long, back: () -> Unit) {
    val c = LocalContainer.current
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
