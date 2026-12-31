package app.komanoki.source

import android.content.SharedPreferences
import androidx.core.content.edit
import eu.kanade.tachiyomi.source.builtin.BuiltinSourceManager
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.koitharu.kotatsu.parsers.core.ParsersBundleImpl
import org.koitharu.kotatsu.parsers.model.ContentType
import java.util.concurrent.ConcurrentHashMap

/** Every source the app knows, and which of them the user reads from. */
class Catalogs(
    private val prefs: SharedPreferences,
    private val builtin: BuiltinSourceManager,
    private val context: ParserContext,
) {
    private val live = ConcurrentHashMap<Long, Catalog>()
    private val parserSources by lazy { ParsersBundleImpl.sources.associateBy { idOf(it.name) } }

    val all: List<SourceInfo> by lazy {
        val own = builtin.records().map {
            SourceInfo(it.id, it.name, it.lang, "Manga", broken = !it.isDefaultEnabled)
        }
        val taken = own.filterNot { it.broken }.mapTo(HashSet()) { it.name.plain() }
        val parsers = parserSources.map { (id, s) ->
            SourceInfo(
                id = id, name = s.title, lang = s.locale, adult = s.contentType == ContentType.HENTAI,
                kind = s.contentType.name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase),
                broken = s.isBroken,
            ) to s.contentType
        }.filter { (info, type) ->
            // This is an image reader, and one entry per site is enough.
            type != ContentType.NOVEL && type != ContentType.BOOK && info.name.plain() !in taken
        }.map { it.first }
        // A broken entry disappears when the other family has a working one for the same site.
        val working = parsers.filterNot { it.broken }.mapTo(HashSet()) { it.name.plain() }
        (own.filterNot { it.broken && it.name.plain() in working } + parsers)
            .map { if (it.lang == "en" && it.name in Tested) it.copy(tested = true) else it }
            .sortedBy { it.name.lowercase() }
    }

    private val byId by lazy { all.associateBy { it.id } }

    private val _enabled by lazy {
        val saved = prefs.getString(ENABLED, null)?.split(',')?.mapNotNull { it.toLongOrNull() }
        MutableStateFlow((saved ?: Defaults.mapNotNull { name -> all.firstOrNull { it.name == name && !it.broken }?.id })
            .mapNotNull { byId[it] })
    }

    /** In the order the user added them. */
    val enabled: StateFlow<List<SourceInfo>> by lazy { _enabled.asStateFlow() }

    fun info(id: Long): SourceInfo? = byId[id]

    fun setEnabled(id: Long, on: Boolean) {
        val now = _enabled.value
        val info = byId[id] ?: return
        save(if (on) now.filterNot { it.id == id } + info else now.filterNot { it.id == id })
    }

    fun replaceEnabled(ids: List<Long>) = save(ids.mapNotNull { byId[it] })

    fun moveToFront(id: Long) {
        val info = byId[id] ?: return
        save(listOf(info) + _enabled.value.filterNot { it.id == id })
    }

    private fun save(list: List<SourceInfo>) {
        _enabled.value = list
        prefs.edit { putString(ENABLED, list.joinToString(",") { it.id.toString() }) }
    }

    /** Works for disabled sources too, so titles saved from them stay readable. */
    fun get(id: Long): Catalog = live.getOrPut(id) {
        val parser = parserSources[id]
        if (parser != null) {
            val info = byId[id] ?: SourceInfo(id, parser.title, parser.locale, "Manga")
            ParserCatalog(info, context, context.parser(parser))
        } else {
            val source = builtin.create(id) as? HttpSource ?: error("This source is no longer available")
            BuiltinCatalog(byId[id] ?: SourceInfo(id, source.name, source.lang, "Manga"), source)
        }
    }

    companion object {
        private const val ENABLED = "enabled"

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
            "Webtoons", "Webtoons English", "WeebCentral", "Yaksha Scans", "YakshaComics", "ZinManga.net",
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
