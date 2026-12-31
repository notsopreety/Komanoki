package app.komanoki.extension

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.size
import androidx.core.content.edit
import eu.kanade.tachiyomi.jsplugin.model.InstalledJsPlugin
import eu.kanade.tachiyomi.jsplugin.model.JsPlugin
import eu.kanade.tachiyomi.jsplugin.source.JsSource
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Novel plugins in the LNReader format: small scripts that run in their own QuickJS engine, away from
 * the app's classes. They come from lists the user adds.
 */
class Plugins(
    context: Context,
    private val scope: CoroutineScope,
    private val prefs: SharedPreferences,
    private val network: () -> NetworkHelper,
) {
    private val dir = File(context.filesDir, "plugins").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val _lists = MutableStateFlow(prefs.getStringSet("lists", emptySet()).orEmpty().toList())
    val lists = _lists.asStateFlow()

    private val _offers = MutableStateFlow<List<JsPlugin>?>(null)
    val offers = _offers.asStateFlow()

    private val _installed = MutableStateFlow<List<JsSource>>(emptyList())
    val installed = _installed.asStateFlow()
    private val versions = HashMap<String, InstalledJsPlugin>()

    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy = _busy.asStateFlow()

    val ready = CompletableDeferred<Unit>()

    init {
        scope.launch(Dispatchers.IO) {
            try {
                rebuild()
            } finally {
                ready.complete(Unit)
            }
        }
    }

    private fun rebuild() {
        val old = _installed.value.associateBy { it.id }
        val now = dir.listFiles { f -> f.extension == "json" }.orEmpty().mapNotNull { meta ->
            runCatching {
                val plugin = json.decodeFromString(JsPlugin.serializer(), meta.readText())
                val code = File(dir, "${meta.nameWithoutExtension}.js").readText()
                InstalledJsPlugin(plugin, code, plugin.version, plugin.repositoryUrl.orEmpty())
            }.getOrNull()
        }
        synchronized(versions) {
            versions.clear()
            now.forEach { versions[it.plugin.id] = it }
        }
        _installed.value = now.map { p -> old[p.plugin.sourceId()]?.takeIf { it.isSamePlugin(p) } ?: JsSource(p) }.sortedBy { it.name.lowercase() }
    }

    fun version(id: String): String? = synchronized(versions) { versions[id]?.installedVersion }
    fun pluginOf(sourceId: Long): JsPlugin? = synchronized(versions) { versions.values.firstOrNull { it.plugin.sourceId() == sourceId }?.plugin }

    suspend fun addList(address: String) {
        val url = address.trim()
        val found = fetchList(url)
        if (found.isEmpty()) error("That list is empty")
        _lists.update { (it + url).distinct() }
        prefs.edit { putStringSet("lists", _lists.value.toSet()) }
        _offers.update { (it.orEmpty() + found).distinctBy { p -> p.id } }
    }

    fun removeList(url: String) {
        _lists.update { it - url }
        prefs.edit { putStringSet("lists", _lists.value.toSet()) }
        _offers.update { list -> list?.filterNot { it.repositoryUrl == url } }
    }

    /** Returns the lists that did not answer. */
    suspend fun refresh(): List<String> {
        val failed = ArrayList<String>()
        val all = _lists.value.flatMap { url ->
            try {
                fetchList(url)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed += url
                emptyList()
            }
        }
        if (all.isNotEmpty() || failed.isEmpty()) _offers.value = all.distinctBy { it.id }.sortedBy { it.name.lowercase() }
        return failed
    }

    private suspend fun fetchList(url: String): List<JsPlugin> = withContext(Dispatchers.IO) {
        val text = network().client.newCall(GET(url)).awaitSuccess().use { it.body.string() }
        json.decodeFromString(ListSerializer(JsPlugin.serializer()), text).onEach { it.repositoryUrl = url }
    }

    suspend fun install(plugin: JsPlugin) {
        _busy.update { it + plugin.id }
        try {
            withContext(Dispatchers.IO) {
                val code = network().client.newCall(GET(plugin.url)).awaitSuccess().use { it.body.string() }
                if ("exports" !in code) error("The list sent something that is not a plugin")
                val name = fileName(plugin.id)
                File(dir, "$name.js").writeText(code)
                File(dir, "$name.json").writeText(json.encodeToString(JsPlugin.serializer(), plugin))
                rebuild()
            }
        } finally {
            _busy.update { it - plugin.id }
        }
    }

    fun uninstall(id: String) {
        val name = fileName(id)
        File(dir, "$name.js").delete()
        File(dir, "$name.json").delete()
        scope.launch(Dispatchers.IO) { rebuild() }
    }

    fun updates(offers: List<JsPlugin>?): List<JsPlugin> = offers.orEmpty().filter { o -> version(o.id)?.let { newer(o.version, it) } == true }

    // Ids come from the list, so they must not be able to name a path.
    private fun fileName(id: String) = id.replace(Regex("[^A-Za-z0-9._-]"), "_").trimStart('.')
}

/** True when [a] is a later version than [b]; both are dotted numbers. */
fun newer(a: String, b: String): Boolean {
    fun parts(v: String) = v.trim().removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
    val x = parts(a)
    val y = parts(b)
    for (i in 0 until maxOf(x.size, y.size)) {
        val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
        if (d != 0) return d > 0
    }
    return false
}
