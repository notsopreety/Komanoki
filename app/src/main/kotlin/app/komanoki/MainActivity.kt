package app.komanoki

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.komanoki.ui.Link
import app.komanoki.ui.Shell
import kotlinx.coroutines.flow.MutableStateFlow
import app.komanoki.ui.theme.KomanokiTheme
import app.komanoki.ui.theme.LocalDark

class MainActivity : ComponentActivity() {
    private val link = MutableStateFlow<Link?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    private fun follow(intent: Intent) {
        if (intent.hasExtra(DOWNLOADS)) link.value = Link.Downloads
        else if (intent.hasExtra(TITLE)) link.value = Link.Title(intent.getLongExtra(TITLE, 0))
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
                    Surface { Shell(link) }
                }
            }
        }
    }

    companion object {
        const val DOWNLOADS = "downloads"
        const val TITLE = "title"
    }
}
