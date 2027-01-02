package app.komanoki.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.key
import app.komanoki.data.Library
import app.komanoki.net.OnBytes
import app.komanoki.net.PageFiles
import app.komanoki.net.Transport
import app.komanoki.source.PageRef
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.fetch.SourceFetchResult
import coil3.key.Keyer
import coil3.memory.MemoryCache
import coil3.request.Options
import coil3.request.allowRgb565
import coil3.request.bitmapConfig
import coil3.request.crossfade
import coil3.size.pxOrElse
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.add
import okhttp3.OkHttpClient
import okio.ByteString.Companion.toByteString
import okio.Path.Companion.toOkioPath
import okio.Path.Companion.toPath
import okio.buffer
import uy.kohesive.injekt.api.get

/** A cover, fetched with the headers its source needs. */
data class Cover(val source: Long, val url: String) {
    val key get() = "cover:$url"
}

/**
 * One reader page, or a horizontal band of it when [bottom] > 0. Webtoon pages can be 20 000 px
 * tall, so they are decoded band by band and never sit in memory whole.
 */
data class PageImage(
    val source: Long,
    val mangaId: Long,
    val chapterId: Long,
    val index: Int,
    val url: String,
    val imageUrl: String?,
    val top: Int = 0,
    val bottom: Int = 0,
    val left: Int = 0,
    val right: Int = 0,
) {
    val key get() = "page:$chapterId:$index"
}

/** The first rows of a page that is still arriving. */
class Preview(val bitmap: Bitmap, val width: Int, val height: Int)

/** Finds images on the device first, then brings them in through the owning source. */
class ImageStore(
    private val library: Library,
    private val disk: DiskCache,
    private val files: PageFiles,
    private val transport: Transport,
    private val plain: OkHttpClient,
) {
    // Striped locks: the preloader and the UI never download the same file twice. Many stripes, because a
    // slow transfer holds its lock for long and must not keep an unrelated page waiting.
    private val locks = Array(1024) { Mutex() }

    private fun lock(key: String) = locks[(key.hashCode() and 0x7fffffff) % locks.size]

    suspend fun cover(cover: Cover): DiskCache.Snapshot = withContext(Dispatchers.IO) {
        disk.openSnapshot(cover.key) ?: lock(cover.key).withLock {
            disk.openSnapshot(cover.key) ?: store(cover.key) { target ->
                // A cover the user picked is a file of our own.
                if (cover.url.startsWith("file:")) {
                    java.io.File(java.net.URI(cover.url)).copyTo(target.toFile(), overwrite = true)
                    return@store
                }
                val response = if (cover.source == 0L) plain.newCall(GET(cover.url)).awaitSuccess()
                else library.source(cover.source).openCover(cover.url)
                response.use { r -> disk.fileSystem.sink(target).buffer().use { it.writeAll(r.body.source()) } }
            }
        }
    }

    /** A page on disk. Close it when done, so the cache may evict it again. */
    class Held(val path: String, val snapshot: DiskCache.Snapshot?) : AutoCloseable {
        override fun close() {
            snapshot?.close()
        }
    }

    private fun held(image: PageImage): Held? =
        files.find(image.mangaId, image.chapterId, image.index)?.let { Held(it.path, null) }
            ?: disk.openSnapshot(image.key)?.let { Held(it.data.toString(), it) }

    suspend fun has(image: PageImage): Boolean = withContext(Dispatchers.IO) { held(image)?.use { true } ?: false }

    private fun part(image: PageImage) = files.partial.resolve("${image.chapterId}-${image.index}.part")

    suspend fun page(image: PageImage, onBytes: OnBytes = OnBytes { _, _ -> }): Held = withContext(Dispatchers.IO) {
        held(image) ?: lock(image.key).withLock {
            held(image) ?: store(image.key) { target ->
                val file = target.toFile()
                transport.fetch(library.source(image.source), PageRef(image.url, image.imageUrl), file, part(image), onBytes = onBytes)
            }.let { Held(it.data.toString(), it) }
        }
    }

    private suspend fun store(key: String, write: suspend (okio.Path) -> Unit): DiskCache.Snapshot {
        // The write can take minutes, so it goes to a side file and the cache entry is only held briefly.
        val side = files.partial.resolve("$key.done".toByteArray().toByteString().sha256().hex())
        try {
            write(side.toOkioPath())
            val editor = disk.openEditor(key) ?: error("Image cache is busy")
            try {
                if (!side.renameTo(editor.data.toFile())) side.copyTo(editor.data.toFile(), overwrite = true)
                return editor.commitAndOpenSnapshot() ?: error("Image cache is full")
            } catch (e: Throwable) {
                runCatching { editor.abort() }
                throw e
            }
        } finally {
            side.delete()
        }
    }

    /** Pixel size of a page, bringing it in first if needed. */
    suspend fun measure(image: PageImage, onBytes: OnBytes): Pair<Int, Int> = page(image, onBytes).use { held ->
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(held.path, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) {
            disk.remove(image.key)
            error("The source sent something that is not an image")
        }
        opts.outWidth to opts.outHeight
    }

    /**
     * A fingerprint that survives rescaling and recompression: where brightness falls from left to right, and in the
     * lowest byte the shape of the page. Null for pages with too little on them to tell apart.
     */
    suspend fun fingerprint(image: PageImage): Long? = withContext(Dispatchers.IO) {
        page(image).use { held ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(held.path, bounds)
            if (bounds.outWidth <= 0) return@use null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 72 && bounds.outHeight / (sample * 2) >= 56) sample *= 2
            val small = BitmapFactory.decodeFile(held.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return@use null
            val tiny = Bitmap.createScaledBitmap(small, 9, 7, true)
            var print = 0L
            for (y in 0 until 7) for (x in 0 until 8) {
                fun light(p: Int) = (p shr 16 and 255) * 3 + (p shr 8 and 255) * 6 + (p and 255)
                print = print shl 1 or if (light(tiny.getPixel(x, y)) > light(tiny.getPixel(x + 1, y)) + 20) 1 else 0
            }
            if (tiny !== small) tiny.recycle()
            small.recycle()
            if (print.countOneBits() < 5) null else print shl 8 or (bounds.outHeight * 16L / bounds.outWidth).coerceAtMost(255)
        }
    }

    /** The part of a page that holds something, with its plain margins left out. Null when there is nothing worth cutting. */
    suspend fun content(image: PageImage): Rect? = withContext(Dispatchers.IO) {
        page(image).use { held ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(held.path, bounds)
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 200) sample *= 2
            // Very tall strips have no margins at the ends worth the memory of looking.
            if (bounds.outHeight / sample > 3000) return@use null
            val small = BitmapFactory.decodeFile(held.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return@use null
            val w = small.width
            val h = small.height
            val pixels = IntArray(w * h)
            small.getPixels(pixels, 0, w, 0, 0, w, h)
            small.recycle()
            fun light(i: Int) = pixels[i].let { ((it shr 16 and 255) * 3 + (it shr 8 and 255) * 6 + (it and 255)) / 10 }
            val paper = light(0)
            // Only plain white or black paper counts as a margin.
            if (paper in 40..215) return@use null
            fun plain(count: Int, at: (Int) -> Int): Boolean { var off = 0; for (i in 0 until count) if (kotlin.math.abs(light(at(i)) - paper) > 24) off++; return off <= count / 100 }
            var top = 0; while (top < h / 3 && plain(w) { top * w + it }) top++
            var bottom = h; while (bottom > h * 2 / 3 && plain(w) { (bottom - 1) * w + it }) bottom--
            var left = 0; while (left < w / 3 && plain(h) { it * w + left }) left++
            var right = w; while (right > w * 2 / 3 && plain(h) { it * w + right - 1 }) right--
            if (left + (w - right) < w / 50 && top + (h - bottom) < h / 50) null
            else Rect((left - 1).coerceAtLeast(0) * sample, (top - 1).coerceAtLeast(0) * sample, ((right + 1) * sample).coerceAtMost(bounds.outWidth), ((bottom + 1) * sample).coerceAtMost(bounds.outHeight))
        }
    }

    /** Decodes whatever has arrived so far. The decoder leaves the missing rows empty. */
    suspend fun preview(image: PageImage): Preview? = withContext(Dispatchers.IO) {
        val path = part(image).path
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (part(image).length() == 0L) return@runCatching null
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0) return@runCatching null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 480 || bounds.outHeight / sample > 4096) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
            }
            // Rows that have not arrived are zero. Declaring alpha makes them transparent instead of black.
            BitmapFactory.decodeFile(path, opts)?.apply { setHasAlpha(true) }?.let { Preview(it, bounds.outWidth, bounds.outHeight) }
        }.getOrNull()
    }

    private val decodeGate = Semaphore(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))

    suspend fun band(image: PageImage, targetWidth: Int, config: Bitmap.Config): Bitmap =
        withContext(Dispatchers.IO) {
            page(image).use { held ->
                decodeGate.withPermit {
                    val path = held.path
                    val decoder = if (Build.VERSION.SDK_INT >= 31) {
                        BitmapRegionDecoder.newInstance(path)
                    } else {
                        @Suppress("DEPRECATION")
                        BitmapRegionDecoder.newInstance(path, false)
                    } ?: error("Unsupported image format")
                    try {
                        var sample = 1
                        val width = if (image.right > 0) image.right - image.left else decoder.width
                        while (width / (sample * 2) >= targetWidth) sample *= 2
                        val opts = BitmapFactory.Options().apply {
                            inSampleSize = sample
                            inPreferredConfig = config
                        }
                        val rect = Rect(image.left, image.top, if (image.right > 0) image.right.coerceAtMost(decoder.width) else decoder.width, image.bottom.coerceAtMost(decoder.height))
                        decoder.decodeRegion(rect, opts) ?: error("Could not decode this page")
                    } finally {
                        decoder.recycle()
                    }
                }
            }
        }
}

private fun DiskCache.Snapshot.asResult(disk: DiskCache, key: String): FetchResult = SourceFetchResult(
    source = ImageSource(data, disk.fileSystem, diskCacheKey = key, closeable = this),
    mimeType = null,
    dataSource = DataSource.DISK,
)

fun buildImageLoader(context: Context, disk: DiskCache, store: ImageStore, lowRam: Boolean, saving: () -> Boolean = { false }): ImageLoader =
    ImageLoader.Builder(context)
        .diskCache(disk)
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, if (lowRam) 0.15 else 0.25).build() }
        .allowRgb565(lowRam)
        .crossfade(if (lowRam) 0 else 220)
        .components {
            add(Keyer<Cover> { data, _ -> data.key })
            add(Keyer<PageImage> { data, _ -> "${data.key}:${data.top}-${data.bottom}" })
            add(
                Fetcher.Factory<Cover> { data, _, _ ->
                    Fetcher { store.cover(data).asResult(disk, data.key) }
                },
            )
            add(
                Fetcher.Factory<PageImage> { data, options, _ ->
                    Fetcher {
                        if (data.bottom > 0) {
                            val width = options.size.width.pxOrElse { Int.MAX_VALUE }
                            ImageFetchResult(
                                store.band(data, width, if (saving()) Bitmap.Config.RGB_565 else options.config(lowRam)).asImage(),
                                isSampled = true,
                                dataSource = DataSource.DISK,
                            )
                        } else {
                            val held = store.page(data)
                            held.snapshot?.asResult(disk, data.key) ?: SourceFetchResult(
                                ImageSource(held.path.toPath(), disk.fileSystem), null, DataSource.DISK,
                            )
                        }
                    }
                },
            )
        }
        .build()

private fun Options.config(lowRam: Boolean): Bitmap.Config = when {
    // GPU-only bitmaps keep band pixels off the app heap.
    Build.VERSION.SDK_INT >= 28 && bitmapConfig == Bitmap.Config.HARDWARE -> Bitmap.Config.HARDWARE
    lowRam -> Bitmap.Config.RGB_565
    else -> Bitmap.Config.ARGB_8888
}

fun buildDiskCache(context: Context): DiskCache = DiskCache.Builder()
    .directory(context.cacheDir.resolve("images"))
    .maxSizePercent(0.03)
    .minimumMaxSizeBytes(64L * 1024 * 1024)
    .maximumMaxSizeBytes(1024L * 1024 * 1024)
    .build()
