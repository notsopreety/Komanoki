package app.komanoki.source

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koitharu.kotatsu.parsers.webview.InterceptedRequest
import org.koitharu.kotatsu.parsers.webview.InterceptionConfig
import java.io.IOException

/** An off-screen WebView for the few sites that compute their page lists in JavaScript. One job at a time. */
class HiddenBrowser(private val context: Context) {
    private val turn = Mutex()

    /** Runs [script] on [baseUrl] until it returns something, and gives back the JSON-encoded result. */
    suspend fun evaluate(baseUrl: String, script: String, timeout: Long): String? = session { web ->
        val done = CompletableDeferred<String>()
        fun run() = web.evaluateJavascript(script) { if (!it.isNullOrBlank() && it != "null") done.complete(it) }
        if (baseUrl.isEmpty()) {
            run()
            return@session withTimeoutOrNull(timeout) { done.await() }
        }
        web.webViewClient = object : Client({ done.completeExceptionally(it) }) {
            override fun onPageFinished(view: WebView, url: String) {
                if (url != "about:blank") run()
            }
        }
        web.loadUrl(baseUrl)
        withTimeoutOrNull(timeout) {
            val poll = launch {
                while (true) {
                    delay(1_000)
                    run()
                }
            }
            done.await().also { poll.cancel() }
        }
    }

    /** Loads [url] and collects the requests the page makes that match [config]. */
    suspend fun capture(url: String, config: InterceptionConfig): List<InterceptedRequest> = session { web ->
        val seen = java.util.Collections.synchronizedList(ArrayList<InterceptedRequest>())
        val full = CompletableDeferred<Unit>()
        fun offer(request: WebResourceRequest): Boolean {
            val address = request.url.toString()
            if (full.isCompleted || config.urlPattern?.containsMatchIn(address) == false) return false
            if (!allows(config.filterScript, address)) return false
            seen += InterceptedRequest(address, request.method, request.requestHeaders.orEmpty(), System.currentTimeMillis())
            if (seen.size >= config.maxRequests) full.complete(Unit)
            return true
        }
        val inject = { config.pageScript?.takeIf { it.isNotBlank() }?.let { web.evaluateJavascript(it, null) } }
        web.webViewClient = object : Client({ full.completeExceptionally(it) }) {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                offer(request)
                return null
            }

            // Scripts may report a result by navigating to a made-up address.
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = offer(request)

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                inject()
            }

            override fun onPageFinished(view: WebView, url: String) {
                inject()
            }
        }
        web.loadUrl(url)
        withTimeoutOrNull(config.timeoutMs) {
            val poll = launch {
                while (true) {
                    delay(1_000)
                    inject()
                }
            }
            full.await()
            poll.cancel()
        }
        synchronized(seen) { seen.toList() }
    }

    /** When memory runs out the system may end the page's process. Unhandled, that would end the app too. */
    private open class Client(private val onLost: (IOException) -> Unit) : WebViewClient() {
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            onLost(IOException("The hidden browser ran out of memory"))
            return true
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun <T> session(block: suspend (WebView) -> T): T = turn.withLock {
        withContext(Dispatchers.Main) {
            val web = WebView(context)
            try {
                web.settings.javaScriptEnabled = true
                web.settings.domStorageEnabled = true
                web.settings.blockNetworkImage = true
                // Some pages do nothing until they believe they are visible.
                web.measure(
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
                )
                web.layout(0, 0, 1080, 1920)
                block(web)
            } finally {
                web.stopLoading()
                web.destroy()
            }
        }
    }

    private companion object {
        val Includes = Regex("""url\.includes\(\s*(['"])(.*?)\1\s*\)""")

        /** Parsers pass their filter as `return url.includes('a') && url.includes('b') || …`. */
        fun allows(script: String?, url: String): Boolean {
            val expression = script?.substringAfterLast("return", "")?.trim()?.trimEnd(';').orEmpty()
            if (expression.isEmpty() || expression == "true") return true
            return expression.split("||").any { clause ->
                clause.split("&&").all { term -> Includes.find(term)?.let { it.groupValues[2] in url } ?: false }
            }
        }
    }
}
