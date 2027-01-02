package app.komanoki.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavKey
import app.komanoki.App
import app.komanoki.LocalContainer
import app.komanoki.MainActivity
import app.komanoki.ui.novel.NovelScreen
import app.komanoki.ui.reader.ReaderScreen
import app.komanoki.ui.theme.KomanokiTheme
import app.komanoki.ui.theme.LocalDark

/** A reader in a window of its own, so several titles can be open side by side. */
class ReaderWindow : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as App).container
        val chapter = intent.getLongExtra(CHAPTER, 0)
        val seed = if (intent.hasExtra(SEED)) intent.getIntExtra(SEED, 0) else null
        val go = Go(
            to = { key -> if (key is WebKey) runCatching { startActivity(Intent(Intent.ACTION_VIEW, key.url.toUri())) } },
            open = { m, _ -> startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.TITLE, m.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
            read = { _, _ -> }, back = { finishAndRemoveTask() },
        )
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
                    Surface { Locked { if (intent.getBooleanExtra(NOVEL, false)) NovelScreen(chapter, seed, go.back, intent.getIntExtra(PAGE, -1)) else ReaderScreen(chapter, seed, intent.getIntExtra(PAGE, -1), go) } }
                }
            }
        }
    }

    companion object {
        private const val CHAPTER = "chapter"
        private const val SEED = "seed"
        private const val PAGE = "page"
        private const val NOVEL = "novel"

        /** True when a window was opened for [key]. */
        fun open(from: Activity, key: NavKey): Boolean {
            val intent = Intent(from, ReaderWindow::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            when (key) {
                is ReaderKey -> { intent.setData(Uri.parse("komanoki://read/${key.chapterId}")).putExtra(CHAPTER, key.chapterId).putExtra(PAGE, key.page); key.seed?.let { intent.putExtra(SEED, it) } }
                is NovelKey -> { intent.setData(Uri.parse("komanoki://read/${key.chapterId}")).putExtra(CHAPTER, key.chapterId).putExtra(NOVEL, true).putExtra(PAGE, key.block); key.seed?.let { intent.putExtra(SEED, it) } }
                else -> return false
            }
            from.startActivity(intent)
            return true
        }
    }
}
