package app.komanoki.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import app.komanoki.data.Library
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
import eu.kanade.tachiyomi.source.model.Page
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Response
import okio.buffer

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
    val chapterId: Long,
    val index: Int,
    val url: String,
    val imageUrl: String?,
    val top: Int = 0,
    val bottom: Int = 0,
) {
    val key get() = "page:$chapterId:$index"
}

/** Downloads images into Coil's disk cache through the owning source's HTTP client. */
class ImageStore(private val library: Library, private val disk: DiskCache) {
    // Striped locks: the preloader and the UI never download the same file twice.
    private val locks = Array(32) { Mutex() }

    suspend fun cover(cover: Cover): DiskCache.Snapshot = cached(cover.key) {
        val source = library.source(cover.source)
        source.client.newCall(GET(cover.url, source.headers)).awaitSuccess()
    }

    suspend fun page(image: PageImage, progress: Page? = null): DiskCache.Snapshot = cached(image.key) {
        val source = library.source(image.source)
        val page = progress ?: Page(image.index, image.url, image.imageUrl)
        if (page.imageUrl.isNullOrEmpty()) page.imageUrl = source.getImageUrl(page)
        source.getImage(page)
    }

    /** Pixel size of a downloaded page. Throws (and evicts it) when it is not an image. */
    suspend fun measure(image: PageImage, progress: Page): Pair<Int, Int> = withContext(Dispatchers.IO) {
        page(image, progress).use { snapshot ->
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(snapshot.data.toString(), opts)
            opts.outWidth to opts.outHeight
        }.also { (w, h) ->
            if (w <= 0 || h <= 0) {
                disk.remove(image.key)
                error("The source sent something that is not an image")
            }
        }
    }

    private suspend fun cached(key: String, download: suspend () -> Response): DiskCache.Snapshot =
        withContext(Dispatchers.IO) {
            disk.openSnapshot(key) ?: locks[(key.hashCode() and 0x7fffffff) % locks.size].withLock {
                disk.openSnapshot(key) ?: download().use { response ->
                    val editor = disk.openEditor(key) ?: error("Image cache is busy")
                    try {
                        val job = currentCoroutineContext()
                        disk.fileSystem.sink(editor.data).buffer().use { sink ->
                            val body = response.body.source()
                            while (body.read(sink.buffer, 64 * 1024L) != -1L) {
                                job.ensureActive()
                                sink.emitCompleteSegments()
                            }
                        }
                        editor.commitAndOpenSnapshot() ?: error("Image cache is full")
                    } catch (e: Throwable) {
                        runCatching { editor.abort() }
                        throw e
                    }
                }
            }
        }

    private val decodeGate = Semaphore(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))

    suspend fun band(image: PageImage, targetWidth: Int, config: Bitmap.Config): Bitmap =
        withContext(Dispatchers.IO) {
            page(image).use { snapshot ->
                decodeGate.withPermit {
                    val path = snapshot.data.toString()
                    val decoder = if (Build.VERSION.SDK_INT >= 31) {
                        BitmapRegionDecoder.newInstance(path)
                    } else {
                        @Suppress("DEPRECATION")
                        BitmapRegionDecoder.newInstance(path, false)
                    } ?: error("Unsupported image format")
                    try {
                        var sample = 1
                        while (decoder.width / (sample * 2) >= targetWidth) sample *= 2
                        val opts = BitmapFactory.Options().apply {
                            inSampleSize = sample
                            inPreferredConfig = config
                        }
                        val rect = Rect(0, image.top, decoder.width, image.bottom.coerceAtMost(decoder.height))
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

fun buildImageLoader(context: Context, disk: DiskCache, store: ImageStore, lowRam: Boolean): ImageLoader =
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
                                store.band(data, width, options.config(lowRam)).asImage(),
                                isSampled = true,
                                dataSource = DataSource.DISK,
                            )
                        } else {
                            store.page(data).asResult(disk, data.key)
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
