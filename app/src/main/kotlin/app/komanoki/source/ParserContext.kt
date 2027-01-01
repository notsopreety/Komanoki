package app.komanoki.source

import android.content.Context
import android.content.SharedPreferences
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.Base64
import app.komanoki.source.live.ActiveParsers
import app.komanoki.source.live.LiveMangaParser
import app.komanoki.source.live.ParserUpdates
import eu.kanade.tachiyomi.network.NetworkHelper
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import org.koitharu.kotatsu.parsers.MangaLoaderContext
import org.koitharu.kotatsu.parsers.MangaParser
import org.koitharu.kotatsu.parsers.ParsersBundle
import org.koitharu.kotatsu.parsers.bitmap.Bitmap
import org.koitharu.kotatsu.parsers.bitmap.Rect
import org.koitharu.kotatsu.parsers.config.MangaSourceConfig
import org.koitharu.kotatsu.parsers.model.MangaSource
import org.koitharu.kotatsu.parsers.model.ParserMangaSource
import org.koitharu.kotatsu.parsers.webview.InterceptedRequest
import org.koitharu.kotatsu.parsers.webview.InterceptionConfig
import java.io.IOException
import java.net.IDN
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** What the parser library needs from its host: networking, a browser engine and bitmaps. */
class ParserContext(
    app: Context,
    private val network: NetworkHelper,
    private val prefs: SharedPreferences,
    private val updates: ParserUpdates,
) : MangaLoaderContext() {
    private val browser = HiddenBrowser(app)
    private val live = ConcurrentHashMap<String, LiveMangaParser>()
    private val last = ConcurrentHashMap<String, AtomicLong>()

    override val parsers: ParsersBundle get() = ActiveParsers.bundle

    /** Always the same object for a site; what works inside changes when newer parsers arrive. */
    fun parser(name: String): LiveMangaParser = live.getOrPut(name) { LiveMangaParser(name, this, updates) }

    fun config(name: String) = SourceConfig(prefs, name)

    override val httpClient: OkHttpClient by lazy {
        network.client.newBuilder().apply { interceptors().add(0, ParserHeaders()) }.build()
    }

    /** Pages may take minutes on a slow line, so only a stalled read counts as a failure. */
    val imageClient: OkHttpClient by lazy {
        httpClient.newBuilder().cache(null).callTimeout(0, TimeUnit.MILLISECONDS).build()
    }

    override val cookieJar get() = network.cookieJar
    override fun getDefaultUserAgent(): String = network.defaultUserAgentProvider()
    override fun encodeBase64(data: ByteArray): String = Base64.encodeToString(data, Base64.NO_WRAP)
    override fun decodeBase64(data: String): ByteArray = Base64.decode(data, Base64.DEFAULT)

    override fun getConfig(source: MangaSource): MangaSourceConfig = config(source.name)

    @Deprecated("Provide a base url")
    override suspend fun evaluateJs(script: String): String? = browser.evaluate("", script, 10_000)

    override suspend fun evaluateJs(baseUrl: String, script: String, timeout: Long): String? =
        browser.evaluate(baseUrl, script, timeout)

    override suspend fun interceptWebViewRequests(url: String, interceptorScript: String, timeout: Long) =
        browser.capture(url, InterceptionConfig(timeoutMs = timeout, filterScript = interceptorScript))

    override suspend fun interceptWebViewRequests(url: String, config: InterceptionConfig): List<InterceptedRequest> =
        browser.capture(url, config)

    override suspend fun captureWebViewUrls(pageUrl: String, urlPattern: Regex, timeout: Long): List<String> =
        browser.capture(pageUrl, InterceptionConfig(timeoutMs = timeout, maxRequests = 1, urlPattern = urlPattern)).map { it.url }

    override fun requestBrowserAction(parser: MangaParser, url: String): Nothing =
        throw IOException("This site asked for a browser check that could not be completed")

    override fun createBitmap(width: Int, height: Int): Bitmap =
        Pixels(android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888))

    override fun redrawImageResponse(response: Response, redraw: (image: Bitmap) -> Bitmap): Response {
        val body = response.body
        val bitmap = body.byteStream().use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inMutable = true })
        } ?: throw IOException("Could not decode this page")
        val result = redraw(Pixels(bitmap)) as Pixels
        val out = Buffer()
        result.bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, out.outputStream())
        if (result.bitmap !== bitmap) result.bitmap.recycle()
        bitmap.recycle()
        return response.newBuilder().removeHeader("Content-Length").body(out.asResponseBody("image/jpeg".toMediaType(), out.size)).build()
    }

    private class Pixels(val bitmap: android.graphics.Bitmap) : Bitmap {
        private val canvas by lazy { Canvas(bitmap) }
        override val width get() = bitmap.width
        override val height get() = bitmap.height
        override fun drawBitmap(sourceBitmap: Bitmap, src: Rect, dst: Rect) =
            canvas.drawBitmap((sourceBitmap as Pixels).bitmap, src.toAndroid(), dst.toAndroid(), null)

        private fun Rect.toAndroid() = android.graphics.Rect(left, top, right, bottom)
    }

    /** Requests are tagged with their source. This adds the headers the site expects and lets the parser step in. */
    private inner class ParserHeaders : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val request = chain.request()
            val source = request.tag(MangaSource::class.java) as? ParserMangaSource ?: return chain.proceed(request)
            val parser = parser(source.name)
            pace(source.name)
            val headers = request.headers.newBuilder().addMissing(parser.getRequestHeaders())
            if (headers["Referer"] == null) headers["Referer"] = "https://${IDN.toASCII(parser.domain)}/"
            val prepared = request.newBuilder().headers(headers.build()).build()
            return try {
                parser.intercept(Prepared(chain, prepared))
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                // OkHttp only survives IOExceptions thrown from interceptors.
                throw IOException(e.message ?: "The source could not prepare this request", e)
            }
        }

        /** Leaves a second and a half between requests to sites marked as slow. */
        private fun pace(name: String) {
            if (!config(name).slow) return
            val next = last.getOrPut(name) { AtomicLong() }
            val now = System.currentTimeMillis()
            val mine = next.getAndUpdate { maxOf(it, now) + 1_500 }
            if (mine > now) Thread.sleep((mine - now).coerceAtMost(15_000))
        }

        private fun Headers.Builder.addMissing(other: Headers) = apply {
            other.forEach { (name, value) -> if (get(name) == null) add(name, value) }
        }
    }

    private class Prepared(private val chain: Interceptor.Chain, private val request: Request) : Interceptor.Chain by chain {
        override fun request() = request
    }
}
