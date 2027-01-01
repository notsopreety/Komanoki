package app.komanoki.source

import okhttp3.HttpUrl
import kotlinx.serialization.json.Json
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.core.content.edit
import app.komanoki.data.Manga
import app.komanoki.extension.Extensions
import app.komanoki.extension.Plugins
import eu.kanade.tachiyomi.source.builtin.BuiltinSourceManager
import eu.kanade.tachiyomi.source.builtin.model.BuiltinEngineType
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.parsers.model.ParserMangaSource
import app.komanoki.source.live.ActiveParsers
import org.koitharu.kotatsu.parsers.model.ContentType

/** Every source the app knows, from all origins, and which of them the user reads from. */
class Catalogs(
    private val prefs: SharedPreferences,
    private val builtin: BuiltinSourceManager,
    private val context: ParserContext,
    private val extensions: Extensions,
    private val plugins: Plugins,
    private val extra: List<Catalog>,
    private val scope: CoroutineScope,
) {
    private val live = ConcurrentHashMap<Long, Catalog>()
    /** Rebuilt whenever newer parsers come into use. */
    private class Parsers(val generation: Int, val sources: Map<Long, ParserMangaSource>)
    @Volatile private var parsers: Parsers? = null
    private val parserSources: Map<Long, ParserMangaSource>
        get() {
            val now = ActiveParsers.generation
            return (parsers?.takeIf { it.generation == now } ?: Parsers(now, ActiveParsers.sources.associateBy { idOf(it.name) }).also { parsers = it }).sources
        }

    @Volatile private var known: Pair<Int, List<SourceInfo>>? = null
    private val fixed: List<SourceInfo>
        get() {
            val now = ActiveParsers.generation
            return known?.takeIf { it.first == now }?.second ?: list().also { known = now to it }
        }

    private fun list(): List<SourceInfo> {
        val own = builtin.records().map {
            val novel = it.engineType == BuiltinEngineType.NOVEL
            SourceInfo(
                it.id, it.name, it.lang, if (novel) "Novel" else "Manga", broken = !it.isDefaultEnabled, novel = novel,
                origin = if (it.id in 80020000L..80029999L) Origin.Custom else Origin.Builtin,
            )
        }
        val taken = own.filterNot { it.broken }.mapTo(HashSet()) { it.name.plain() }
        val parsers = parserSources.map { (id, s) ->
            SourceInfo(
                id = id, name = s.title, lang = s.locale, adult = s.contentType == ContentType.HENTAI,
                kind = s.contentType.name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase),
                broken = s.isBroken, novel = s.contentType == ContentType.NOVEL || s.contentType == ContentType.BOOK,
            )
        }.filter { it.name.plain() !in taken }
        // A broken entry disappears when the other family has a working one for the same site.
        val working = parsers.filterNot { it.broken }.mapTo(HashSet()) { it.name.plain() }
        return (extra.map { it.info } + own.filterNot { it.broken && it.name.plain() in working } + parsers)
            .map { if (it.lang == "en" && it.name in Tested) it.copy(tested = true) else it }
    }

    private val _all by lazy { MutableStateFlow(fixed.sortedBy { it.name.lowercase() }) }

    /** Grows and shrinks as extensions and plugins come and go. */
    val all: StateFlow<List<SourceInfo>> by lazy {
        scope.launch(Dispatchers.Default) {
            combine(extensions.state, plugins.installed, revision, ActiveParsers.observe()) { state, scripts, _, _ -> state.installed to scripts }.collect { (apps, scripts) ->
                val fromApps = apps.flatMap { app ->
                    app.sources.map { s ->
                        SourceInfo(
                            s.id, s.name, s.lang, if (app.novel || s.isNovelSource) "Novel" else "Manga", adult = app.adult,
                            novel = app.novel || s.isNovelSource, origin = Origin.Extension, icon = app.icon,
                        ) to s
                    }
                }
                val fromScripts = scripts.map { SourceInfo(it.id, it.name, it.lang, "Novel", novel = true, origin = Origin.Plugin, icon = it.iconUrl.ifEmpty { null }) to it }
                val fresh = (fromApps + fromScripts).associateBy { it.first.id }
                live.entries.removeAll { (id, catalog) -> catalog is SourceCatalog && catalog.info.origin in Dynamic && fresh[id]?.second !== catalog.source }
                fresh.forEach { (id, pair) -> live.getOrPut(id) { SourceCatalog(pair.first, pair.second) } }
                val custom = builtin.records().filter { it.id in 80020000L..80029999L }.map { SourceInfo(it.id, it.name, it.lang, "Manga", origin = Origin.Custom) }
                val list = (fixed.filterNot { it.origin == Origin.Custom } + custom + fresh.values.map { it.first }).distinctBy { it.id }.sortedBy { it.name.lowercase() }
                val before = _all.value.mapTo(HashSet()) { it.id }
                _all.value = list
                // Something installed by hand is meant to be used. Of a source in thirty languages, only the user's.
                val known = prefs.getStringSet(SEEN, emptySet()).orEmpty()
                val new = fresh.values.map { it.first }.filter { it.id !in before && "${it.id}" !in known }
                if (new.isNotEmpty()) {
                    prefs.edit { putStringSet(SEEN, known + new.map { "${it.id}" }) }
                    val mine = setOf("en", "all", "", Locale.getDefault().language)
                    val wanted = new.filter { it.lang.substringBefore('-') in mine }.ifEmpty { new.take(1) }
                    replaceEnabled((ids.value + wanted.map { it.id }).distinct())
                }
            }
        }
        _all.asStateFlow()
    }

    private val revision = MutableStateFlow(0)

    private val ids by lazy {
        val saved = prefs.getString(ENABLED, null)?.split(',')?.mapNotNull { it.toLongOrNull() }
        fun find(names: List<String>) = names.mapNotNull { name -> fixed.firstOrNull { it.name == name && !it.broken }?.id }
        // Novels came in 0.3; people who had chosen their sources before get the tested ones once.
        val late = if (saved != null && !prefs.getBoolean(NOVELS, false)) find(NovelDefaults) else emptyList()
        prefs.edit { putBoolean(NOVELS, true) }
        MutableStateFlow(((saved ?: find(Defaults + NovelDefaults)) + late).distinct())
    }

    private val setsType = MapSerializer(String.serializer(), ListSerializer(Long.serializer()))
    private val _sets by lazy { MutableStateFlow(prefs.getString("sets", null)?.let { runCatching { Json.decodeFromString(setsType, it) }.getOrNull() }.orEmpty()) }

    /** Named groups of sources to switch between. */
    val sets: StateFlow<Map<String, List<Long>>> get() = _sets
    fun saveSet(name: String) = keepSets(_sets.value + (name.trim() to ids.value))
    fun deleteSet(name: String) = keepSets(_sets.value - name)
    fun useSet(name: String) { _sets.value[name]?.takeIf { it.isNotEmpty() }?.let(::replaceEnabled) }
    private fun keepSets(all: Map<String, List<Long>>) {
        _sets.value = all
        prefs.edit { putString("sets", Json.encodeToString(setsType, all)) }
    }

    /** In the order the user added them. */
    val enabled: StateFlow<List<SourceInfo>> by lazy {
        combine(all, ids, ::pick).stateIn(scope, SharingStarted.Eagerly, pick(all.value, ids.value))
    }

    private fun pick(list: List<SourceInfo>, chosen: List<Long>): List<SourceInfo> {
        val byId = list.associateBy { it.id }
        return chosen.mapNotNull { byId[it] }
    }

    fun info(id: Long): SourceInfo? = all.value.firstOrNull { it.id == id }

    fun setEnabled(id: Long, on: Boolean) = save(if (on) (ids.value + id).distinct() else ids.value - id)
    fun replaceEnabled(list: List<Long>) = save(list.distinct())
    fun moveToFront(id: Long) = save(listOf(id) + (ids.value - id))

    private fun save(list: List<Long>) {
        ids.value = list
        prefs.edit { putString(ENABLED, list.joinToString(",")) }
    }

    /** Adds a site by address, for the site engines many scanlators share. */
    suspend fun addSite(name: String, address: String, engine: BuiltinEngineType) {
        val made = withContext(Dispatchers.IO) { builtin.addCustomSource(name, address, engine).getOrThrow() }
        live.remove(made.id)
        revision.value++
        setEnabled(made.id, true)
    }

    fun removeSite(id: Long) {
        builtin.removeCustomSource(id)
        live.remove(id)
        revision.value++
        setEnabled(id, false)
    }

    /** Sources in use, other than those of the parser library, that live at [host]. */
    suspend fun byHost(host: String): List<SourceCatalog> = enabled.value.filter { it.id !in parserSources }.mapNotNull { runCatching { get(it.id) }.getOrNull() as? SourceCatalog }
        .filter { it.host?.removePrefix("www.") == host.removePrefix("www.") }

    /** Asks the parser library whose address this is. */
    suspend fun resolve(url: HttpUrl): Pair<Long, Manga>? {
        val found = ActiveParsers.bundle.resolveLink(context, url) ?: return null
        val id = idOf(found.source.name)
        return (get(id) as? ParserCatalog)?.let { id to it.toRow(found) }
    }

    /** What the parser library calls a source, when it has it. Kotatsu and its relatives use the same names. */
    fun parserName(id: Long): String? = parserSources[id]?.name
    fun knows(parser: String): Boolean = idOf(parser) in parserSources
    fun idOf(parser: String): Long = Companion.idOf(parser)

    /** Works for disabled sources too, so titles saved from them stay readable. */
    suspend fun get(id: Long): Catalog {
        live[id]?.let { return it }
        extra.firstOrNull { it.info.id == id }?.let { return it }
        val parser = parserSources[id]
        if (parser != null) {
            val info = info(id) ?: SourceInfo(id, parser.title, parser.locale, "Manga")
            return live.getOrPut(id) { ParserCatalog(info, context, context.parser(parser.name)) }
        }
        builtin.create(id)?.let { source ->
            val info = info(id) ?: SourceInfo(id, source.name, source.lang, "Manga", novel = source.isNovelSource)
            return live.getOrPut(id) { SourceCatalog(info, source) }
        }
        // It comes from an extension or a plugin; those load in the background after a start.
        // Reading the list starts the collector that fills [live]; a background worker may be the first to ask.
        all.value
        extensions.ready.await()
        plugins.ready.await()
        repeat(60) {
            live[id]?.let { return it }
            delay(50)
        }
        error("The extension this title came from is not installed")
    }

    companion object {
        private const val ENABLED = "enabled"
        private const val SEEN = "seen"
        private const val NOVELS = "novels"
        val NovelDefaults = listOf("NovelFull", "WuxiaClick", "Wuxia Box", "Baka-Tsuki")
        private val Dynamic = setOf(Origin.Extension, Origin.Plugin)

        val Defaults = listOf(
            "MangaDex", "WeebCentral", "Webtoons", "Mangakakalot", "Atsumaru", "ComicK", "Comic Asura",
            "Yaksha Scans", "Aster Scans",
        )

        /** English sources that went from listing to page image in the last run of ProbeTest. See docs/SOURCES.md. */
        private val Tested = setOf(
            "AquaManga", "ArvenScans", "Aster Scans", "AsuraComic", "AthreaScans", "Atsu.moe", "Atsumaru",
            "Chikari", "CloneManga", "Comic Asura", "ComicK", "DeathTollScans", "DemonicScans",
            "EnThunderScans", "GdScans", "GenzToon", "GourmetScans", "Grabber", "GuyaCubari", "KappaBeast",
            "KdtScans", "KsGroupScans", "Lagoon Scans", "Lua Comic", "MangaDex", "Mangadotnet",
            "MangaEclipse", "MangaFire (English)", "MangaHubIO", "Mangakakalot", "MangaKatana", "MangaRead",
            "MangaSushi", "Mangataro", "Mangatellers", "MGRead (LikeManga)", "Mist Scans", "QToon (English)",
            "RackusReads", "ReadOnePiece", "Seinagi", "SetsuScans", "ShojoScans", "StoneScape", "VioletScans",
            "Webtoons", "Webtoons English", "WeebCentral", "Yaksha Scans", "YakshaComics", "NovelFull", "WuxiaClick", "Wuxia Box", "Baka-Tsuki", "ZinManga.net",
        )

        private fun String.plain() = lowercase().filter { it.isLetterOrDigit() }

        /** Stable across versions of the library, and far away from the ids of built-in sources. */
        fun idOf(name: String): Long {
            var hash = -0x340d631b7bdddcdbL
            for (ch in "parser:$name") hash = (hash xor ch.code.toLong()) * 0x100000001b3L
            return hash or Long.MIN_VALUE
        }
    }
}
