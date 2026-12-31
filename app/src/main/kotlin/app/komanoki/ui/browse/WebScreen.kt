package app.komanoki.ui.browse

import android.annotation.SuppressLint
import android.content.Intent
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.ui.components.Loading
import app.komanoki.ui.components.Page
import app.komanoki.ui.components.Tool
import app.komanoki.ui.theme.LocalDark

/** A small browser that shares its cookies with the sources, so logging in or passing a check here helps them too. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebScreen(url: String, source: Long, back: () -> Unit) {
    val c = LocalContainer.current
    var title by remember { mutableStateOf("") }
    var address by remember { mutableStateOf(url) }
    var progress by remember { mutableFloatStateOf(0f) }
    var web by remember { mutableStateOf<WebView?>(null) }
    var canBack by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val dark = LocalDark.current
    BackHandler(canBack) { web?.goBack() }
    DisposableEffect(Unit) { onDispose { CookieManager.getInstance().flush(); web?.destroy() } }
    Page(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(title.ifEmpty { "Loading" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMediumEmphasized)
                            Text(address.substringAfter("://").substringBefore('/'), maxLines = 1, style = MaterialTheme.typography.bodySmall)
                        }
                    },
                    navigationIcon = { Tool(R.drawable.ic_close, "Close", onClick = back) },
                    actions = {
                        Tool(R.drawable.ic_refresh, "Reload") { web?.reload() }
                        Tool(R.drawable.ic_share, "Share") {
                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, address), null))
                        }
                        Tool(R.drawable.ic_open_in_new, "Open in your browser") { runCatching { uri.openUri(address) } }
                    },
                )
                AnimatedVisibility(progress < 1f) { LinearWavyProgressIndicator({ progress }, Modifier.fillMaxWidth()) }
            }
        },
    ) { padding ->
        AndroidView(
            { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    // The same identity the sources use, or a passed check would not count for them.
                    settings.userAgentString = c.network.defaultUserAgentProvider()
                    setBackgroundColor(if (dark) 0xFF101014.toInt() else -1)
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView, now: Int) { progress = now / 100f }
                        override fun onReceivedTitle(view: WebView, text: String?) { title = text.orEmpty() }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun doUpdateVisitedHistory(view: WebView, now: String, reload: Boolean) { address = now; canBack = view.canGoBack() }
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.scheme !in setOf("http", "https")
                        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { back(); return true }
                    }
                    loadUrl(url)
                    web = this
                }
            },
            Modifier.padding(padding).fillMaxSize(),
        )
    }
}
