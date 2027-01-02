package app.komanoki

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.key.type
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.komanoki.data.friendly
import app.komanoki.ui.Link
import app.komanoki.ui.Locked
import app.komanoki.ui.Shell
import app.komanoki.ui.Welcome
import app.komanoki.ui.theme.KomanokiTheme
import app.komanoki.ui.theme.LocalDark
import app.komanoki.work.Downloads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val link = MutableStateFlow<Link?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    private fun follow(intent: Intent) {
        val c = (application as App).container
        val uri = intent.data
        when {
            intent.hasExtra(DOWNLOADS) || intent.action == "app.komanoki.DOWNLOADS" -> link.value = Link.Downloads
            intent.hasExtra(TITLE) -> link.value = Link.Title(intent.getLongExtra(TITLE, 0))
            intent.hasExtra(SOURCE) -> link.value = Link.Source(intent.getLongExtra(SOURCE, 0))
            intent.hasExtra(FIND) -> link.value = Link.Search(intent.getStringExtra(FIND).orEmpty())
            intent.action == "app.komanoki.RESUME" -> link.value = Link.Resume
            intent.action == "app.komanoki.SEARCH" -> link.value = Link.Search("")
            intent.action == "app.komanoki.UPDATES" -> link.value = Link.Updates
            uri?.scheme == "komanoki" && uri.host == "track" -> c.scope.launch {
                val text = try { c.trackers.finish(uri) } catch (e: Exception) { e.friendly() }
                withContext(Dispatchers.Main) { Toast.makeText(this@MainActivity, text, Toast.LENGTH_LONG).show() }
            }
            uri?.host == "add-repo" || uri?.host == "extension-store" -> uri.getQueryParameter("url")?.takeIf { it.startsWith("https://") }?.let { link.value = Link.AddStore(it) }
            uri?.scheme == "https" || uri?.scheme == "http" -> link.value = Link.Web(uri.toString())
            intent.type == "text/plain" && intent.hasExtra(Intent.EXTRA_TEXT) -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let { text ->
                link.value = Regex("""https?://\S+""").find(text)?.let { Link.Web(it.value) } ?: Link.Search(text.lines().first().take(120))
            }
            intent.action in setOf(Intent.ACTION_VIEW, Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE) -> {
                val files = listOfNotNull(uri) + listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)) +
                    if (intent.action == Intent.ACTION_SEND_MULTIPLE) IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty() else emptyList()
                if (files.isNotEmpty()) c.scope.launch {
                    val text = try { c.addBooks(files.distinct()) } catch (e: Exception) { e.friendly() }
                    withContext(Dispatchers.Main) { Toast.makeText(this@MainActivity, text, Toast.LENGTH_LONG).show() }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) follow(intent)
        val container = (application as App).container
        setContent {
            val settings by container.settings.state.collectAsStateWithLifecycle()
            KomanokiTheme(settings) {
                val dark = LocalDark.current
                DisposableEffect(dark) {
                    val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                    enableEdgeToEdge(style, style)
                    onDispose {}
                }
                CompositionLocalProvider(LocalContainer provides container) {
                    Surface { Locked { if (settings.welcomed) Shell(link) else Welcome() } }
                }
            }
        }
    }

    companion object {
        const val DOWNLOADS = "downloads"
        const val TITLE = "title"
        const val FIND = "find"
        const val SOURCE = "source"
    }
}
