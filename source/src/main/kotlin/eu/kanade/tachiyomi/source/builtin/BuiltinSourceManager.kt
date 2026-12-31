package eu.kanade.tachiyomi.source.builtin

import android.content.Context
import eu.kanade.tachiyomi.source.R
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.builtin.atsumaru.AtsumaruSource
import eu.kanade.tachiyomi.source.builtin.bbato.BbatoSource
import eu.kanade.tachiyomi.source.builtin.comick.ComickSource
import eu.kanade.tachiyomi.source.builtin.engine.MadaraEngineSource
import eu.kanade.tachiyomi.source.builtin.engine.MangaThemesiaEngineSource
import eu.kanade.tachiyomi.source.builtin.mangadex.MangaDexSource
import eu.kanade.tachiyomi.source.builtin.mangakakalot.MangakakalotSource
import eu.kanade.tachiyomi.source.builtin.manhuaplus.ManhuaPlusSource
import eu.kanade.tachiyomi.source.builtin.webtoon.WebtoonsSource
import eu.kanade.tachiyomi.source.builtin.novel.FreeWebNovelSource
import eu.kanade.tachiyomi.source.builtin.novel.NovelFireSource
import eu.kanade.tachiyomi.source.builtin.novel.NovelBuddySource
import eu.kanade.tachiyomi.source.builtin.novel.WuxiaBoxSource
import eu.kanade.tachiyomi.source.builtin.novel.WuxiaClickSource
import eu.kanade.tachiyomi.source.builtin.novel.NovelCoolSource
import eu.kanade.tachiyomi.source.builtin.novel.BakaTsukiSource
import eu.kanade.tachiyomi.source.builtin.novel.MvlEmpyrSource
import eu.kanade.tachiyomi.source.builtin.novel.NovelBinSource
import eu.kanade.tachiyomi.source.builtin.novel.WuxiaWorldSource
import eu.kanade.tachiyomi.source.builtin.novel.LightNovelWorldSource
import eu.kanade.tachiyomi.source.builtin.weebcentral.WeebCentralSource
import eu.kanade.tachiyomi.source.builtin.model.BuiltinEngineType
import eu.kanade.tachiyomi.source.builtin.model.BuiltinSourceRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.File
import kotlin.math.abs

/**
 * Manages the built-in sources. Third-party code under Apache-2.0, modified for this app.
 * Powers the core manga sources out of the box with zero APK installation required.
 */
class BuiltinSourceManager(
    private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    private val prefs by lazy {
        context.getSharedPreferences("builtin_sources_prefs", Context.MODE_PRIVATE)
    }

    private val customSourcesFile by lazy {
        File(context.filesDir, "custom_builtin_sources.json")
    }

    private val _builtinSources = MutableStateFlow<List<CatalogueSource>>(emptyList())
    val builtinSources: StateFlow<List<CatalogueSource>> = _builtinSources.asStateFlow()

    private val defaultPresets = listOf(
        BuiltinSourceRecord(
            id = 80010001L,
            name = "MangaDex",
            baseUrl = "https://mangadex.org",
            lang = "en",
            engineType = BuiltinEngineType.MANGADEX,
            isDefaultEnabled = true,
        ),
        BuiltinSourceRecord(
            id = 80010002L,
            name = "Mangakakalot",
            baseUrl = "https://www.mangakakalove.com",
            lang = "en",
            engineType = BuiltinEngineType.MANGAKAKALOT,
            isDefaultEnabled = true,
        ),
        BuiltinSourceRecord(
            id = 80010003L,
            name = "ManhuaFast",
            baseUrl = "https://www.mangaread.org",
            lang = "en",
            engineType = BuiltinEngineType.MADARA,
            isDefaultEnabled = false,
        ),
        BuiltinSourceRecord(
            id = 80010004L,
            name = "Novelmic",
            baseUrl = "https://www.zinmanga.net",
            lang = "en",
            engineType = BuiltinEngineType.MADARA,
            isDefaultEnabled = false,
        ),
        BuiltinSourceRecord(
            id = 80010005L,
            name = "WeebCentral",
            baseUrl = "https://weebcentral.com",
            lang = "en",
            engineType = BuiltinEngineType.WEEBCENTRAL,
            isDefaultEnabled = true,
        ),
        BuiltinSourceRecord(
            id = 80010006L,
            name = "Yaksha Scans",
            baseUrl = "https://yakshacomics.com",
            lang = "en",
            engineType = BuiltinEngineType.MADARA,
            isDefaultEnabled = true,
        ),
        BuiltinSourceRecord(
            id = 80010007L,
            name = "Arena Scans",
            baseUrl = "https://arenascan.com",
            lang = "en",
            engineType = BuiltinEngineType.MANGATHEMESIA,
            isDefaultEnabled = false,
        ),
        BuiltinSourceRecord(
            id = 80010008L,
            name = "Aster Scans",
            baseUrl = "https://asterscans.com",
            lang = "en",
            engineType = BuiltinEngineType.MANGATHEMESIA,
            isDefaultEnabled = true,
        ),
        BuiltinSourceRecord(
            id = 80010009L,
            name = "Atsumaru",
            baseUrl = "https://atsu.moe",
            lang = "en",
            engineType = BuiltinEngineType.ATSUMARU,
            isDefaultEnabled = true,
        ),
        BuiltinSourceRecord(
            id = 80010010L,
            name = "Bbato",
            baseUrl = "https://bato1.com",
            lang = "en",
            engineType = BuiltinEngineType.BBATO,
            isDefaultEnabled = false,
        ),
        BuiltinSourceRecord(
            id = 80010011L,
            name = "Comic Asura",
            baseUrl = "https://comicasura.net",
            lang = "en",
            engineType = BuiltinEngineType.MANGATHEMESIA,
            isDefaultEnabled = true,

        ),
        BuiltinSourceRecord(
            id = 80010013L,
            name = "ManhuaPlus",
            baseUrl = "https://manhuaplus.org",
            lang = "en",
            engineType = BuiltinEngineType.MANHUAPLUS,
            isDefaultEnabled = false,
        ),
        BuiltinSourceRecord(
            id = 80010014L,
            name = "ComicK",
            baseUrl = "https://comick.art",
            lang = "en",
            engineType = BuiltinEngineType.COMICK,
            isDefaultEnabled = true,
        ),
        BuiltinSourceRecord(
            id = 80010015L,
            name = "Webtoons",
            baseUrl = "https://www.webtoons.com",
            lang = "en",
            engineType = BuiltinEngineType.WEBTOONS,
            isDefaultEnabled = true,
        ),
        novel(80030001L, "FreeWebNovel", "https://freewebnovel.com"),
        novel(80030002L, "NovelFire", "https://novelfire.net"),
        novel(80030003L, "NovelBuddy", "https://novelbuddy.com"),
        novel(80030004L, "Wuxia Box", "https://www.wuxiabox.com", works = true),
        novel(80030005L, "WuxiaClick", "https://wuxia.click", works = true),
        novel(80030006L, "NovelCool", "https://novelcool.com"),
        novel(80030007L, "Baka-Tsuki", "https://www.baka-tsuki.org", works = true),
        novel(80030008L, "MVLEMPYR", "https://www.mvlempyr.io"),
        novel(80030009L, "Novel Bin", "https://novelbin.com"),
        novel(80030010L, "Wuxiaworld", "https://wuxiaworld.site"),
        novel(80030012L, "NovelFull", "https://novelfull.net", works = true),
    )

    private fun novel(id: Long, name: String, baseUrl: String, works: Boolean = false) =
        BuiltinSourceRecord(id, name, baseUrl, engineType = BuiltinEngineType.NOVEL, isDefaultEnabled = works)

    private fun createNovel(record: BuiltinSourceRecord): CatalogueSource? = when (record.id) {
        80030001L -> FreeWebNovelSource(record.id, record.baseUrl)
        80030002L -> NovelFireSource(record.id, record.baseUrl)
        80030003L -> NovelBuddySource(record.id, record.baseUrl)
        80030004L -> WuxiaBoxSource(record.id, record.baseUrl)
        80030005L -> WuxiaClickSource(record.id, record.baseUrl)
        80030006L -> NovelCoolSource(record.id, record.baseUrl)
        80030007L -> BakaTsukiSource(record.id, record.baseUrl)
        80030008L -> MvlEmpyrSource(record.id, record.baseUrl)
        80030009L -> NovelBinSource(record.id, record.baseUrl)
        80030010L -> WuxiaWorldSource(record.id, record.baseUrl)
        80030012L -> LightNovelWorldSource(record.id, record.baseUrl)
        else -> null
    }

    fun loadSources() {
        val disabledIds = disabledIds()
        val customRecords = loadCustomRecords()

        val allRecords = defaultPresets + customRecords
        val activeSources = allRecords
            .filterNot { it.id.toString() in disabledIds }
            .mapNotNull(::instantiateSource)

        _builtinSources.value = activeSources
        logcat(LogPriority.INFO) { "Loaded ${activeSources.size} built-in autonomous sources" }
    }

    private fun disabledIds(): Set<String> =
        prefs.getStringSet("disabled_builtin_ids", null)
            ?: defaultPresets.filterNot { it.isDefaultEnabled }.mapTo(mutableSetOf()) { it.id.toString() }

    private fun instantiateSource(record: BuiltinSourceRecord): CatalogueSource? {
        return try {
            when (record.engineType) {
                BuiltinEngineType.MANGADEX -> MangaDexSource(id = record.id, lang = record.lang)
                BuiltinEngineType.MANGAKAKALOT -> MangakakalotSource(id = record.id, baseUrl = record.baseUrl, lang = record.lang)
                BuiltinEngineType.WEEBCENTRAL -> WeebCentralSource(id = record.id, lang = record.lang)
                BuiltinEngineType.ATSUMARU -> AtsumaruSource(id = record.id, lang = record.lang)
                BuiltinEngineType.BBATO -> BbatoSource(id = record.id, lang = record.lang)
                BuiltinEngineType.MADARA -> MadaraEngineSource(
                    id = record.id,
                    name = record.name,
                    baseUrl = record.baseUrl,
                    lang = record.lang,
                )
                BuiltinEngineType.MANGATHEMESIA -> MangaThemesiaEngineSource(
                    id = record.id,
                    name = record.name,
                    baseUrl = record.baseUrl,
                    lang = record.lang,
                )
                BuiltinEngineType.MANHUAPLUS -> ManhuaPlusSource(id = record.id, baseUrl = record.baseUrl, lang = record.lang)
                BuiltinEngineType.COMICK -> ComickSource(id = record.id, baseUrl = record.baseUrl, lang = record.lang)
                BuiltinEngineType.NOVEL -> createNovel(record)
                BuiltinEngineType.WEBTOONS -> WebtoonsSource(id = record.id, baseUrl = record.baseUrl, lang = record.lang)
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to instantiate built-in source: ${record.name}" }
            null
        }
    }

    /** Every known source, enabled or not. */
    fun records(): List<BuiltinSourceRecord> = defaultPresets + loadCustomRecords()

    /** Instantiates a source even when it is disabled, so titles already saved from it keep working. */
    fun create(id: Long): CatalogueSource? = records().firstOrNull { it.id == id }?.let(::instantiateSource)

    fun toggleSource(id: Long, enabled: Boolean) {
        val disabledIds = disabledIds().toMutableSet()
        if (enabled) {
            disabledIds.remove(id.toString())
        } else {
            disabledIds.add(id.toString())
        }
        prefs.edit().putStringSet("disabled_builtin_ids", disabledIds).apply()
        loadSources()
    }

    fun addCustomSource(
        name: String,
        baseUrl: String,
        engine: BuiltinEngineType,
        lang: String = "en",
    ): Result<CatalogueSource> {
        return try {
            val cleanUrl = baseUrl.trim().removeSuffix("/")
            val generatedId = 80020000L + abs(cleanUrl.hashCode().toLong() % 100000L)
            val record = BuiltinSourceRecord(
                id = generatedId,
                name = name.trim(),
                baseUrl = cleanUrl,
                lang = lang.trim(),
                engineType = engine,
                isDefaultEnabled = true,
            )

            val existing = loadCustomRecords().toMutableList()
            existing.removeAll { it.id == record.id || it.baseUrl == record.baseUrl }
            existing.add(record)
            saveCustomRecords(existing)

            loadSources()
            val created = instantiateSource(record)
                ?: return Result.failure(Exception("Failed to instantiate engine"))
            Result.success(created)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun removeCustomSource(id: Long) {
        val existing = loadCustomRecords().toMutableList()
        existing.removeAll { it.id == id }
        saveCustomRecords(existing)
        loadSources()
    }

    private fun loadCustomRecords(): List<BuiltinSourceRecord> {
        if (!customSourcesFile.exists()) return emptyList()
        return try {
            json.decodeFromString<List<BuiltinSourceRecord>>(customSourcesFile.readText())
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to read custom builtin sources" }
            emptyList()
        }
    }

    private fun saveCustomRecords(records: List<BuiltinSourceRecord>) {
        try {
            customSourcesFile.writeText(json.encodeToString(records))
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to save custom builtin sources" }
        }
    }

    companion object {
        fun isBuiltin(sourceId: Long): Boolean {
            return (sourceId in 80010001L..80019999L) || (sourceId in 80020000L..80029999L)
        }

        fun getIconRes(sourceId: Long, sourceName: String? = null): Int? {
            return when (sourceId) {
                80010001L -> R.drawable.source_mangadex
                80010002L -> R.drawable.source_mangakakalot
                80010003L -> R.drawable.source_manhuafast
                80010004L -> R.drawable.source_novelmic
                80010005L -> R.drawable.source_weebcentral
                80010006L -> R.drawable.source_yakshascans
                80010007L -> R.drawable.source_arenascans
                80010008L -> R.drawable.source_asterscans
                80010009L -> R.drawable.source_atsumaru
                80010010L -> R.drawable.source_bbato
                80010011L -> R.drawable.source_comicasura
                80010013L -> R.drawable.source_manhuaplus
                80010014L -> R.drawable.source_comick
                80010015L -> R.drawable.source_webtoons
                80030001L -> R.drawable.source_freewebnovel
                80030002L -> R.drawable.source_novelfire
                80030003L -> R.drawable.source_novelbuddy
                80030004L -> R.drawable.source_wuxiabox
                80030005L -> R.drawable.source_wuxiaclick
                80030006L -> R.drawable.source_novelcool
                80030007L -> R.drawable.source_bakatsuki
                80030008L -> R.drawable.source_mvlempyr
                80030009L -> R.drawable.source_novelbin
                80030010L -> R.drawable.source_wuxiaworld
                80030012L -> R.drawable.source_lightnovelworld
                else -> when (sourceName?.lowercase()?.trim()) {
                    "mangadex" -> R.drawable.source_mangadex
                    "mangakakalot" -> R.drawable.source_mangakakalot
                    "manhuafast" -> R.drawable.source_manhuafast
                    "novelmic" -> R.drawable.source_novelmic
                    "weebcentral" -> R.drawable.source_weebcentral
                    "yaksha scans", "yaksha comics", "yakshascans" -> R.drawable.source_yakshascans
                    "arena scans", "arenascans" -> R.drawable.source_arenascans
                    "aster scans", "asterscans" -> R.drawable.source_asterscans
                    "atsumaru" -> R.drawable.source_atsumaru
                    "bbato", "bato" -> R.drawable.source_bbato
                    "comic asura", "asura comic", "asura scans", "comicasura" -> R.drawable.source_comicasura
                    "manhuaplus", "manhua plus" -> R.drawable.source_manhuaplus
                    "comick", "comic k" -> R.drawable.source_comick
                    "webtoons", "webtoon", "line webtoon" -> R.drawable.source_webtoons
                    else -> null
                }
            }
        }
    }
}
