package app.komanoki.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.komanoki.R
import app.komanoki.data.LibraryView
import app.komanoki.data.Manga
import app.komanoki.ui.theme.LocalSettings
import java.util.Locale

/** The grid every list of titles uses, shaped by the user's choice of view and columns. */
@Composable
fun TitleGrid(state: LazyGridState, padding: PaddingValues, modifier: Modifier = Modifier, content: LazyGridScope.() -> Unit) {
    val s = LocalSettings.current
    val dense = s.libraryView == LibraryView.Compact || s.libraryView == LibraryView.Covers
    val cells = when {
        s.libraryView == LibraryView.List -> GridCells.Adaptive(320.dp)
        s.columns > 0 -> GridCells.Fixed(s.columns)
        else -> TileCells
    }
    LazyVerticalGrid(
        cells, modifier.fillMaxSize(), state, padding, horizontalArrangement = Arrangement.spacedBy(if (dense) 8.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (s.libraryView == LibraryView.List) ListItemDefaults.SegmentedGap else 8.dp), content = content,
    )
}

/** One title in the user's chosen view. */
@Composable
fun TitleTile(
    manga: Manga,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sharedKey: String? = null,
    badge: String? = null,
    note: String? = null,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    when (LocalSettings.current.libraryView) {
        LibraryView.Comfortable -> MangaTile(manga, onClick, modifier, sharedKey, badge, onLongClick, note, selected)
        LibraryView.List -> Surface(
            shape = MaterialTheme.shapes.large, color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
            modifier = modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).combinedClickable(onClick = onClick, onLongClick = onLongClick),
        ) {
            Row(Modifier.padding(8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                CoverImage(manga, Modifier.sharedCover(sharedKey).width(48.dp).aspectRatio(0.7f).clip(MaterialTheme.shapes.medium))
                Column(Modifier.weight(1f)) {
                    Text(manga.title, style = MaterialTheme.typography.titleSmallEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    (note ?: manga.author)?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                if (badge != null) Pill(badge, color = MaterialTheme.colorScheme.tertiaryContainer)
            }
        }
        else -> {
            val names = LocalSettings.current.libraryView == LibraryView.Compact
            Box(
                modifier.fillMaxWidth().aspectRatio(0.7f).sharedCover(sharedKey).clip(RoundedCornerShape(if (selected) 32.dp else 16.dp))
                    .combinedClickable(onClick = onClick, onLongClick = onLongClick, onClickLabel = manga.title),
            ) {
                CoverImage(manga, Modifier.fillMaxSize())
                if (names) {
                    Box(Modifier.fillMaxSize().background(CoverScrim))
                    Text(manga.title, Modifier.align(Alignment.BottomStart).padding(10.dp), Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                }
                if (badge != null) Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) { Pill(badge, color = MaterialTheme.colorScheme.tertiaryContainer) }
                if (selected) SelectedMark()
            }
        }
    }
}

@Composable
fun BoxScope.SelectedMark() {
    Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)), Alignment.Center) {
        Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.primary, MaterialShapes.Cookie9Sided.toShape()), Alignment.Center) {
            Icon(painterResource(R.drawable.ic_check), "Selected", tint = MaterialTheme.colorScheme.onPrimary)
        }
    }
}

/** Keeps white text readable on any artwork. */
val CoverScrim = Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.82f))

/** "English" for "en"; sites in several languages have no single code. */
fun languageName(code: String?): String = when {
    code == null -> "All"
    code.isEmpty() || code == "all" || code == "multi" || code == "other" -> "Multilingual"
    else -> Locale.forLanguageTag(code).getDisplayName(Locale.ENGLISH).ifEmpty { code }
}
