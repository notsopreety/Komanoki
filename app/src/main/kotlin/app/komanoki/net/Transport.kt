package app.komanoki.net

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import app.komanoki.data.ImageService
import android.graphics.BitmapFactory
import app.komanoki.data.Quality
import app.komanoki.data.Settings
import app.komanoki.source.Catalog
import app.komanoki.source.PageRef
import coil3.request.Options
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.network.awaitSuccess
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response

/** Called while a page arrives. [total] is 0 when the server does not say. */
fun interface OnBytes {
    fun update(received: Long, total: Long)
}

/**
 * Brings one image into a file. A dropped connection resumes where it stopped, so on a bad line
 * every byte that arrives counts.
 */
class Transport(private val net: Net, private val settings: Settings, client: OkHttpClient) {
    private val proxyClient = client.newBuilder().cache(null).callTimeout(90, TimeUnit.SECONDS).build()

    suspend fun fetch(catalog: Catalog, page: PageRef, target: File, part: File, original: Boolean = false, onBytes: OnBytes) {
        part.parentFile?.mkdirs()
        val url = retrying { catalog.resolve(page) }
        if (!original && wantsSmaller() && !catalog.rewritesImages && '#' !in url && url.startsWith("http")) {
            try {
                part.delete()
                proxyClient.newCall(GET(smaller(url))).awaitSuccess().use { copy(it, part, 0, onBytes) }
                finish(part, target)
                return
            } catch (e: IOException) {
                // The service cannot reach every site. Fall back to the source itself.
                part.delete()
            }
        }
        retrying {
            val from = if (catalog.rewritesImages) 0 else part.length()
            try {
                catalog.open(page, url, from).use { copy(it, part, from, onBytes) }
            } catch (e: HttpException) {
                // 416: what we have does not fit the file on the server any more, or is already all of it.
                if (e.code != 416) throw e
                if (!isImage(part)) part.delete().also { throw IOException("Restarting this page") }
            }
        }
        finish(part, target)
    }

    private fun wantsSmaller() = when (settings.state.value.quality) {
        Quality.Original -> false
        Quality.Adaptive -> net.slow
        Quality.Metered -> net.metered
        Quality.Saver -> true
    }

    private fun smaller(url: String): HttpUrl {
        val s = settings.state.value
        val own = s.imageServer.takeIf { s.imageService == ImageService.Own }?.toHttpUrlOrNull()
        return if (s.imageService == ImageService.ZeroMs) "https://v.recipes/i/$url".toHttpUrl() else shrunk(own ?: "https://wsrv.nl/".toHttpUrl(), url)
    }

    private fun shrunk(service: HttpUrl, url: String) = service.newBuilder()
        .addQueryParameter("url", url).addQueryParameter("w", "900").addQueryParameter("we", null)
        .addQueryParameter("q", "70").addQueryParameter("output", "jpg").addQueryParameter("il", null)
        .build()

    private suspend fun copy(response: Response, part: File, from: Long, onBytes: OnBytes) {
        val resumed = response.code == 206 && from > 0
        val length = response.body.contentLength()
        var received = if (resumed) from else 0L
        val total = if (length > 0) received + length else 0L
        val job = currentCoroutineContext()
        net.begin()
        try {
            FileOutputStream(part, resumed).use { out ->
                val input = response.body.byteStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    job.ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    received += n
                    net.received(n.toLong())
                    onBytes.update(received, total)
                }
            }
        } finally {
            net.end()
        }
    }

    private fun finish(part: File, target: File) {
        if (!isImage(part)) {
            part.delete()
            throw IOException("The source sent something that is not an image")
        }
        target.parentFile?.mkdirs()
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
    }

    private fun isImage(file: File): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        return bounds.outWidth > 0 && bounds.outHeight > 0
    }

    /** Retries what a weak connection breaks, but not what the server refuses. */
    private suspend fun <T> retrying(block: suspend () -> T): T {
        var wait = 700L
        repeat(ATTEMPTS - 1) {
            try {
                return block()
            } catch (e: HttpException) {
                if (e.code != 429 && e.code < 500) throw e
            } catch (e: IOException) {
                if (e.message?.contains("CLEARTEXT") == true || e.message?.contains("not an image") == true) throw e
            }
            withTimeoutOrNull(60_000) { net.awaitOnline() }
            delay(wait)
            wait *= 2
        }
        return block()
    }

    private companion object {
        const val ATTEMPTS = 5
    }
}
