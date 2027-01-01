package app.komanoki.extension

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.content.edit
import androidx.core.content.pm.PackageInfoCompat
import app.komanoki.work.Downloads
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory
import eu.kanade.tachiyomi.util.system.ChildFirstPathClassLoader
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** An extension on this device whose code may run. */
class Installed(
    val name: String,
    val pkg: String,
    val versionName: String,
    val versionCode: Long,
    val lang: String,
    val adult: Boolean,
    val novel: Boolean,
    val sources: List<Source>,
    val icon: Drawable?,
    /** True when Android knows it as an app, so other readers can use it too. */
    val shared: Boolean,
)

/** Present, but nobody has vouched for its signature. None of its code has run. */
data class Untrusted(val name: String, val pkg: String, val versionName: String, val versionCode: Long, val signature: String, val shared: Boolean)

/** Could not be used, and why. */
data class Unusable(val name: String, val pkg: String, val versionCode: Long, val reason: String, val shared: Boolean)

data class ExtensionState(
    val installed: List<Installed> = emptyList(),
    val untrusted: List<Untrusted> = emptyList(),
    val unusable: List<Unusable> = emptyList(),
)

/**
 * Finds, checks, loads and installs source extensions: APKs in the format the Tachiyomi family of
 * readers shares. An extension's code only runs once its signature matches a store the user added,
 * or the user trusted that exact version by hand.
 */
class Extensions(
    private val app: Context,
    private val scope: CoroutineScope,
    private val prefs: SharedPreferences,
    val stores: Stores,
    private val network: () -> NetworkHelper,
) {
    private val _state = MutableStateFlow(ExtensionState())
    val state = _state.asStateFlow()

    private val _offers = MutableStateFlow<List<Offer>?>(null)
    val offers = _offers.asStateFlow()

    /** Fraction downloaded per package; 1 while Android is installing. */
    private val _busy = MutableStateFlow<Map<String, Float>>(emptyMap())
    val busy = _busy.asStateFlow()

    private val dir = File(app.filesDir, "extensions").apply { mkdirs() }
    private val lock = Mutex()
    private val loaded = HashMap<String, Installed>()

    /** Completes after the first scan. Titles from extensions wait for it. */
    val ready = CompletableDeferred<Unit>()

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                scope.launch { scan() }
            }
        }
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        scope.launch { scan() }
    }

    suspend fun scan() = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                val found = packages()
                val results = coroutineScope { found.map { (info, shared) -> async { runCatching { load(info, shared) }.getOrElse { Log.w("Extensions", "${info.packageName} did not load", it); unusable(info, shared, it) } } }.awaitAll() }
                loaded.keys.retainAll(results.filterIsInstance<Installed>().mapTo(HashSet()) { it.pkg })
                _state.value = ExtensionState(
                    results.filterIsInstance<Installed>().sortedBy { it.name.lowercase() },
                    results.filterIsInstance<Untrusted>().sortedBy { it.name.lowercase() },
                    results.filterIsInstance<Unusable>().sortedBy { it.name.lowercase() },
                )
            } finally {
                ready.complete(Unit)
            }
        }
    }

    private fun packages(): List<Pair<PackageInfo, Boolean>> {
        val pm = app.packageManager
        val shared = (if (Build.VERSION.SDK_INT >= 33) pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(FLAGS.toLong())) else pm.getInstalledPackages(FLAGS))
            .filter(::isExtension).map { it to true }
        val own = dir.listFiles { f -> f.extension == "apk" }.orEmpty().mapNotNull { file ->
            // Android 14 refuses to load code from files that can still be changed.
            if (file.canWrite()) file.setReadOnly()
            pm.getPackageArchiveInfo(file.path, FLAGS)?.takeIf(::isExtension)?.also { it.applicationInfo?.locate(file.path) }?.let { it to false }
        }
        // The same extension both ways: the newer one wins.
        return (shared + own).groupBy { it.first.packageName }.values.map { same -> same.maxBy { PackageInfoCompat.getLongVersionCode(it.first) } }
    }

    private fun load(info: PackageInfo, shared: Boolean): Any {
        val pkg = info.packageName
        val version = PackageInfoCompat.getLongVersionCode(info)
        val meta = info.applicationInfo?.metaData ?: error("It describes no sources")
        val name = name(info)
        val versionName = info.versionName ?: error("It has no version")
        val lib = meta.getFloat("tachiyomix.extensionLib").takeIf { it != 0f }?.toString()?.toDouble()
            ?: versionName.substringBeforeLast('.').toDoubleOrNull()
        if (lib !in LIBS) error("Made for extension library $lib, which this version cannot run")
        val signatures = signatures(info)
        val signature = signatures.lastOrNull() ?: error("It is not signed")
        val vouched = stores.stores.value.any { it.signingKey.isNotEmpty() && it.signingKey in signatures }
        if (!vouched && "$pkg:$version:$signature" !in trusted()) return Untrusted(name, pkg, versionName, version, signature, shared)

        // Unchanged since the last scan: keep the running one, or its open requests would die.
        loaded[pkg]?.takeIf { it.versionCode == version && it.shared == shared }?.let { return it }

        val space = if (info.reqFeatures.orEmpty().any { it.name == NOVEL_FEATURE }) NOVEL_FEATURE else FEATURE
        val classes = meta.getString("$space.class") ?: error("It names no source")
        val loader = ChildFirstPathClassLoader(info.applicationInfo!!.sourceDir, null, app.classLoader)
        val sources = classes.split(';').flatMap { entry ->
            val type = entry.trim().let { if (it.startsWith('.')) pkg + it else it }
            when (val made = Class.forName(type, false, loader).getDeclaredConstructor().newInstance()) {
                is Source -> listOf(made)
                is SourceFactory -> made.createSources()
                else -> error("$type is not a source")
            }
        }
        val warning = if (meta.containsKey("tachiyomix.contentWarning")) meta.getInt("tachiyomix.contentWarning") else meta.getInt("$space.nsfw") * 3
        return Installed(
            name, pkg, versionName, version, sources.map { it.lang }.distinct().singleOrNull() ?: "all", warning >= 3,
            meta.getInt("$space.novel") == 1 || space == NOVEL_FEATURE, sources,
            runCatching { info.applicationInfo!!.loadIcon(app.packageManager) }.getOrNull(), shared,
        ).also { loaded[pkg] = it }
    }

    private fun unusable(info: PackageInfo, shared: Boolean, e: Throwable) = Unusable(
        name(info), info.packageName, PackageInfoCompat.getLongVersionCode(info),
        when (e) {
            is LinkageError, is ReflectiveOperationException -> "It needs parts this version of Komanoki does not have"
            else -> e.message ?: "It could not be loaded"
        },
        shared,
    )

    private fun name(info: PackageInfo): String = info.applicationInfo?.metaData?.getString("tachiyomix.name")
        ?: info.applicationInfo?.let { app.packageManager.getApplicationLabel(it).toString().substringAfter("Tachiyomi: ") } ?: info.packageName

    private fun trusted(): Set<String> = prefs.getStringSet("trusted", emptySet()).orEmpty()

    fun trust(extension: Untrusted) {
        val rest = trusted().filterNot { it.startsWith("${extension.pkg}:") }
        prefs.edit { putStringSet("trusted", (rest + "${extension.pkg}:${extension.versionCode}:${extension.signature}").toSet()) }
        scope.launch { scan() }
    }

    fun forgetTrust() {
        prefs.edit { remove("trusted") }
        scope.launch { scan() }
    }

    /** Returns the stores that did not answer. */
    suspend fun refreshOffers(): List<Store> {
        val (list, failed) = stores.offers()
        // Keep what we knew when everything failed, so being offline does not empty the page.
        if (list.isNotEmpty() || failed.isEmpty()) _offers.value = list
        return failed
    }

    /** Installed extensions with a newer version on offer. */
    fun updates(state: ExtensionState, offers: List<Offer>?): List<Offer> {
        val current = state.installed.associate { it.pkg to it.versionCode } + state.untrusted.associate { it.pkg to it.versionCode } +
            state.unusable.associate { it.pkg to it.versionCode }
        return offers.orEmpty().filter { o -> o.lib in LIBS && current[o.pkg]?.let { it < o.versionCode } == true }
    }

    fun supported(offer: Offer) = offer.lib in LIBS

    /**
     * Downloads and installs. Kept inside the app by default: no dialogs, and other apps cannot see it.
     * With [system] Android installs it as an app of its own.
     */
    suspend fun install(offer: Offer, system: Boolean) {
        if (offer.pkg in _busy.value) return
        _busy.update { it + (offer.pkg to 0f) }
        val file = File(app.cacheDir, "extension-${offer.pkg}.apk")
        try {
            withContext(Dispatchers.IO) {
                network().client.newCall(GET(offer.apk)).awaitSuccess().use { response ->
                    val total = response.body.contentLength()
                    file.outputStream().use { out ->
                        val input = response.body.byteStream()
                        val buffer = ByteArray(32 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                            done += n
                            if (total > 0) _busy.update { it + (offer.pkg to done / total.toFloat()) }
                        }
                    }
                }
                val existing = isShared(offer.pkg)
                if (system || existing) installSystem(app, file, offer.pkg) else keep(file, offer.pkg)
            }
            scan()
        } finally {
            file.delete()
            _busy.update { it - offer.pkg }
        }
    }

    /** Adds an extension from a file the user picked. */
    suspend fun installFile(uri: Uri) = withContext(Dispatchers.IO) {
        val file = File(app.cacheDir, "extension-picked.apk")
        try {
            (app.contentResolver.openInputStream(uri) ?: error("Could not open that file")).use { input -> file.outputStream().use(input::copyTo) }
            keep(file, null)
            scan()
        } finally {
            file.delete()
        }
    }

    private fun keep(file: File, expected: String?) {
        val info = app.packageManager.getPackageArchiveInfo(file.path, FLAGS)?.takeIf(::isExtension) ?: error("That file is not an extension")
        if (expected != null && info.packageName != expected) error("The store sent a different extension than it announced")
        val target = File(dir, "${info.packageName}.apk")
        app.packageManager.getPackageArchiveInfo(target.path, FLAGS)?.let { old ->
            if (PackageInfoCompat.getLongVersionCode(old) > PackageInfoCompat.getLongVersionCode(info)) error("A newer version is already installed")
            if (signatures(old).none { it in signatures(info) }) error("The update is signed by someone else. Remove the old version first if you trust it")
        }
        target.delete()
        file.copyTo(target)
        target.setReadOnly()
    }

    private fun isShared(pkg: String) = runCatching { app.packageManager.getPackageInfo(pkg, 0) }.isSuccess

    suspend fun uninstall(pkg: String) {
        File(dir, "$pkg.apk").delete()
        if (isShared(pkg)) {
            app.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        scan()
    }

    private fun isExtension(info: PackageInfo) = info.reqFeatures.orEmpty().any { it.name == FEATURE || it.name == NOVEL_FEATURE }

    private fun signatures(info: PackageInfo): List<String> {
        @Suppress("DEPRECATION")
        val all = if (Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        } else {
            info.signatures
        }
        return all.orEmpty().map { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }
    }

    private fun ApplicationInfo.locate(path: String) {
        if (sourceDir == null) sourceDir = path
        if (publicSourceDir == null) publicSourceDir = path
    }

    private companion object {
        const val FEATURE = "tachiyomi.extension"
        const val NOVEL_FEATURE = "tachiyomi.novelextension"
        val LIBS = listOf(1.4, 1.5, 1.6)

        @Suppress("DEPRECATION")
        val FLAGS = PackageManager.GET_CONFIGURATIONS or PackageManager.GET_META_DATA or PackageManager.GET_SIGNATURES or
            (if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else 0)
    }
}

/** Hands an APK to Android and waits for the outcome. The user confirms in a system dialog where Android asks. */
suspend fun installSystem(context: Context, file: File, pkg: String) {
    val installer = context.packageManager.packageInstaller
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
        setAppPackageName(pkg)
        setSize(file.length())
        if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
    }
    val id = installer.createSession(params)
    val action = "${context.packageName}.INSTALL.$id"
    val outcome = CompletableDeferred<String?>()
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    if (confirm == null) outcome.complete("Android did not ask for confirmation")
                    else c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                PackageInstaller.STATUS_SUCCESS -> outcome.complete(null)
                PackageInstaller.STATUS_FAILURE_ABORTED -> outcome.complete("Installation was cancelled")
                else -> outcome.complete(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Android refused the installation")
            }
        }
    }
    ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
    try {
        installer.openSession(id).use { session ->
            session.openWrite("package", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val sender = PendingIntent.getBroadcast(
                context, id, Intent(action).setPackage(context.packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
            )
            session.commit(sender.intentSender)
        }
        outcome.await()?.let { error(it) }
    } finally {
        context.unregisterReceiver(receiver)
        runCatching { installer.abandonSession(id) }
    }
}
