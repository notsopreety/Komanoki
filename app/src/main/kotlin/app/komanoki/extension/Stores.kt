package app.komanoki.extension

import android.content.SharedPreferences
import androidx.compose.foundation.layout.size
import androidx.core.content.edit
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import okio.Buffer
import okio.GzipSource
import okio.buffer

/** A list of extensions published by someone. Its [signingKey] vouches for what it offers. */
@Serializable
data class Store(
    val url: String,
    val name: String,
    val website: String = "",
    val signingKey: String = "",
    /** Where the extension list lives, when it is not in the store file itself. */
    val listUrl: String? = null,
    val legacy: Boolean = false,
)

/** An extension a store offers. */
data class Offer(
    val name: String,
    val pkg: String,
    val apk: String,
    val icon: String,
    val lang: String,
    val versionCode: Long,
    val versionName: String,
    val lib: Double,
    val adult: Boolean,
    val novel: Boolean,
    val sources: List<String>,
    val store: Store,
)

@Serializable
private data class LegacyRepo(@SerialName("index_v2") val indexV2: String? = null, val meta: Meta? = null) {
    @Serializable
    data class Meta(val name: String, val website: String = "", val signingKeyFingerprint: String = "")
}

@Serializable
private data class LegacyExtension(
    val name: String, val pkg: String, val apk: String, val lang: String, val code: Long, val version: String,
    val nsfw: Int = 0, val sources: List<LegacySource>? = null,
)

@Serializable
private data class LegacySource(val name: String)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
private data class StoreFile(
    @ProtoNumber(1) val name: String,
    @ProtoNumber(2) val badgeLabel: String = "",
    @ProtoNumber(3) val signingKey: String = "",
    @ProtoNumber(4) val contact: Contact? = null,
    @ProtoNumber(101) val extensionList: StoreList? = null,
    @ProtoNumber(102) val extensionListUrl: String? = null,
) {
    @Serializable
    data class Contact(@ProtoNumber(1) val website: String = "", @ProtoNumber(2) val discord: String? = null)
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
private data class StoreList(@ProtoNumber(1) val extensions: List<StoreExtension> = emptyList())

@OptIn(ExperimentalSerializationApi::class)
@Serializable
private data class StoreExtension(
    @ProtoNumber(1) val name: String,
    @ProtoNumber(2) val packageName: String,
    @ProtoNumber(3) val resources: Resources,
    @ProtoNumber(4) val extensionLib: String,
    @ProtoNumber(5) val versionCode: Long,
    @ProtoNumber(6) val versionName: String,
    @ProtoNumber(7) val contentWarning: Warning = Warning.UNSPECIFIED,
    @ProtoNumber(8) val sources: List<StoreSource> = emptyList(),
    @ProtoNumber(8000) val isNovel: Boolean = false,
) {
    @Serializable
    data class Resources(@ProtoNumber(1) val apkUrl: String, @ProtoNumber(2) val iconUrl: String = "")

    @Serializable
    data class StoreSource(@ProtoNumber(1) val id: Long = 0, @ProtoNumber(2) val name: String = "", @ProtoNumber(3) val language: String = "")

    @Serializable
    enum class Warning {
        @ProtoNumber(0) @JsonNames("CONTENT_WARNING_UNSPECIFIED") UNSPECIFIED,
        @ProtoNumber(1) @JsonNames("CONTENT_WARNING_SAFE") SAFE,
        @ProtoNumber(2) @JsonNames("CONTENT_WARNING_MIXED") MIXED,
        @ProtoNumber(3) @JsonNames("CONTENT_WARNING_NSFW") NSFW,
    }
}

/** Reads both index formats in use: the older `index.min.json` and the newer store file, as JSON or protobuf. */
@OptIn(ExperimentalSerializationApi::class)
class Stores(private val prefs: SharedPreferences, private val network: () -> NetworkHelper) {
    // Protobuf's JSON form writes 64-bit numbers as strings, hence lenient.
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; isLenient = true }
    private val proto = ProtoBuf

    private val _stores = MutableStateFlow(
        runCatching { json.decodeFromString(ListSerializer(Store.serializer()), prefs.getString(KEY, "[]")!!) }.getOrDefault(emptyList()),
    )
    val stores = _stores.asStateFlow()

    suspend fun add(address: String): Store {
        val url = address.trim().let { if (it.startsWith("http")) it else "https://$it" }.removeSuffix("/")
        val candidates = if (url.endsWith(".json") || url.endsWith(".pb") || url.endsWith(".gz")) listOfNotNull(url, "${url.substringBeforeLast('/')}/index.pb".takeIf { url.endsWith("/index.min.json") }) else listOf("$url/index.pb", "$url/index.min.json", url)
        var last: Exception? = null
        for (candidate in candidates) {
            try {
                val store = read(candidate)
                save(_stores.value.filterNot { it.url == store.url || (it.signingKey.isNotEmpty() && it.signingKey == store.signingKey) } + store)
                return store
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: IllegalArgumentException("That address holds no extension store")
    }

    fun remove(url: String) = save(_stores.value.filterNot { it.url == url })

    private fun save(list: List<Store>) {
        _stores.value = list
        prefs.edit { putString(KEY, json.encodeToString(ListSerializer(Store.serializer()), list)) }
    }

    private suspend fun read(url: String): Store {
        val bytes = fetch(url)
        return when (bytes.firstOrNull()?.toInt()?.toChar()) {
            '[' -> {
                val base = url.substringBeforeLast('/')
                val repo = json.decodeFromString(LegacyRepo.serializer(), fetch("$base/repo.json").decodeToString())
                repo.indexV2?.let { return read(it) }
                val meta = repo.meta ?: error("The store does not describe itself")
                Store("$base/index.min.json", meta.name, meta.website, meta.signingKeyFingerprint, legacy = true)
            }
            '{' -> {
                val text = bytes.decodeToString()
                val repo = runCatching { json.decodeFromString(LegacyRepo.serializer(), text) }.getOrNull()
                if (repo?.indexV2 != null) return read(repo.indexV2)
                if (repo?.meta != null) {
                    return Store(url.substringBeforeLast('/') + "/index.min.json", repo.meta.name, repo.meta.website, repo.meta.signingKeyFingerprint, legacy = true)
                }
                json.decodeFromString(StoreFile.serializer(), text).toStore(url)
            }
            else -> proto.decodeFromByteArray(StoreFile.serializer(), bytes).toStore(url)
        }
    }

    private fun StoreFile.toStore(url: String) = Store(url, name, contact?.website.orEmpty(), signingKey, extensionListUrl)

    /** What all stores offer together, and the stores that did not answer. */
    suspend fun offers(): Pair<List<Offer>, List<Store>> = coroutineScope {
        val failed = java.util.Collections.synchronizedList(ArrayList<Store>())
        val all = _stores.value.map { store ->
            async {
                try {
                    list(store)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    failed += store
                    emptyList()
                }
            }
        }.awaitAll().flatten()
        // The same extension from two stores: keep the newer one.
        all.sortedByDescending { it.versionCode }.distinctBy { it.pkg }.sortedBy { it.name.lowercase() } to failed.toList()
    }

    private suspend fun list(store: Store): List<Offer> {
        if (store.legacy) {
            val base = store.url.substringBeforeLast('/')
            return json.decodeFromString(ListSerializer(LegacyExtension.serializer()), fetch(store.url).decodeToString()).map {
                Offer(
                    it.name.substringAfter("Tachiyomi: "), it.pkg, "$base/apk/${it.apk}", "$base/icon/${it.pkg}.png", it.lang, it.code, it.version,
                    it.version.substringBeforeLast('.').toDoubleOrNull() ?: 0.0, it.nsfw == 1, "novelextension" in it.pkg,
                    it.sources.orEmpty().map { s -> s.name }, store,
                )
            }
        }
        val bytes = fetch(store.listUrl ?: store.url)
        val text = bytes.firstOrNull()?.toInt()?.toChar() == '{'
        val list = if (store.listUrl != null) {
            if (text) json.decodeFromString(StoreList.serializer(), bytes.decodeToString()) else proto.decodeFromByteArray(StoreList.serializer(), bytes)
        } else {
            (if (text) json.decodeFromString(StoreFile.serializer(), bytes.decodeToString()) else proto.decodeFromByteArray(StoreFile.serializer(), bytes)).extensionList
        }
        return list?.extensions.orEmpty().map {
            Offer(
                it.name, it.packageName, it.resources.apkUrl, it.resources.iconUrl,
                it.sources.map { s -> s.language }.distinct().singleOrNull() ?: "all", it.versionCode, it.versionName,
                it.extensionLib.toDoubleOrNull() ?: 0.0, it.contentWarning == StoreExtension.Warning.NSFW,
                it.isNovel || "novelextension" in it.packageName, it.sources.map { s -> s.name }, store,
            )
        }
    }

    private suspend fun fetch(url: String): ByteArray = withContext(Dispatchers.IO) {
        val raw = network().client.newCall(GET(url)).awaitSuccess().use { it.body.bytes() }
        val zipped = raw.size > 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()
        if (zipped) GzipSource(Buffer().write(raw)).buffer().use { it.readByteArray() } else raw
    }

    private companion object {
        const val KEY = "stores"
    }
}
