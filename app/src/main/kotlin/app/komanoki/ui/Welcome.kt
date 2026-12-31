package app.komanoki.ui

import app.komanoki.ui.theme.supportsWallpaperColor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.komanoki.LocalContainer
import app.komanoki.R
import app.komanoki.data.Manga
import app.komanoki.data.ThemeMode
import app.komanoki.data.friendly
import app.komanoki.ui.components.Choice
import app.komanoki.ui.components.Line
import app.komanoki.ui.components.SwitchLine
import app.komanoki.ui.detail.rememberNotifyRequest
import app.komanoki.ui.theme.LocalSettings
import app.komanoki.work.UpdateWorker
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Three short steps on the first start: look, what to read, and an existing library. */
@Composable
fun Welcome() {
    val c = LocalContainer.current
    val s = LocalSettings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState { 3 }
    val ask = rememberNotifyRequest()
    var note by remember { mutableStateOf<String?>(null) }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) c.scope.launch { note = "Restoring"; note = try { "Restored ${c.backup.read(context.contentResolver.openInputStream(uri)!!)} titles" } catch (e: Exception) { e.friendly() } }
    }
    fun done() = c.settings.update { copy(welcomed = true) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp)) {
        HorizontalPager(pager, Modifier.weight(1f)) { page ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), Arrangement.Center, Alignment.CenterHorizontally) {
                when (page) {
                    0 -> {
                        Image(painterResource(R.drawable.logo), null, Modifier.size(168.dp))
                        Text("Komanoki", Modifier.padding(top = 28.dp), style = MaterialTheme.typography.displayMediumEmphasized)
                        Text("Every panel is a leaf.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleLargeEmphasized, color = MaterialTheme.colorScheme.primary)
                        Text("Sit down, pick a branch, and continue where you left off.", Modifier.padding(top = 16.dp).widthIn(max = 360.dp), textAlign = TextAlign.Center)
                    }
                    1 -> {
                        Text("Make it yours", style = MaterialTheme.typography.displaySmallEmphasized)
                        Choice(ThemeMode.entries, s.theme, { c.settings.update { copy(theme = it) } }, { it.name }, Modifier.padding(top = 28.dp).widthIn(max = 480.dp))
                        if (supportsWallpaperColor) Box(Modifier.padding(top = 12.dp).widthIn(max = 480.dp)) { SwitchLine("Colours from your wallpaper", s.dynamicColor, icon = R.drawable.ic_wallpaper) { c.settings.update { copy(dynamicColor = it) } } }
                        Text("What do you read most?", Modifier.padding(top = 28.dp, bottom = 12.dp), style = MaterialTheme.typography.titleLargeEmphasized)
                        Choice(listOf(false, true), s.homeNovels, { c.settings.update { copy(homeNovels = it) } }, { if (it) "Novels" else "Manga" }, Modifier.widthIn(max = 480.dp))
                    }
                    else -> {
                        Text("Almost there", style = MaterialTheme.typography.displaySmallEmphasized)
                        Column(Modifier.padding(top = 28.dp).widthIn(max = 480.dp), Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                            Line("Bring your library", 0, 2, R.drawable.ic_upload_file, note ?: "From a Komanoki, Tachiyomi or Mihon backup") { restore.launch(arrayOf("*/*")) }
                            SwitchLine("Tell me about new chapters", s.checkUpdates, 1, 2, R.drawable.ic_notifications) { on -> if (on) ask(); c.settings.update { copy(checkUpdates = on) }; UpdateWorker.schedule(context, c.settings.state.value) }
                        }
                        Text("Nine tested sources are ready. Add more in Browse whenever you like.", Modifier.padding(top = 20.dp).widthIn(max = 420.dp), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                repeat(3) { i ->
                    val w by animateDpAsState(if (i == pager.currentPage) 28.dp else 10.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "dot")
                    Box(Modifier.size(w.coerceAtLeast(1.dp), 10.dp).background(if (i == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape))
                }
            }
            if (pager.currentPage < 2) TextButton(::done, shapes = ButtonDefaults.shapes()) { Text("Skip") }
            Button({ if (pager.currentPage < 2) scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } else done() }, ButtonDefaults.shapes(), Modifier.heightIn(min = 52.dp)) { Text(if (pager.currentPage < 2) "Next" else "Start reading") }
        }
    }
}
