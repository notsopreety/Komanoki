package app.komanoki.ui.components

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.komanoki.R
import app.komanoki.data.Manga
import app.komanoki.data.Suggestion
import app.komanoki.image.Cover
import app.komanoki.source.SourceInfo
import coil3.compose.AsyncImage
import eu.kanade.tachiyomi.source.builtin.BuiltinSourceManager
import eu.kanade.tachiyomi.source.model.rating

@Composable
fun Symbol(@DrawableRes id: Int, label: String? = null, modifier: Modifier = Modifier) =
    Icon(painterResource(id), label, modifier)

/** Present only when a single pane is showing, so a cover can fly between screens. */
val LocalSharedScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalEntryScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

@Composable
fun Modifier.sharedCover(key: String?): Modifier {
    val shared = LocalSharedScope.current ?: return this
    val entry = LocalEntryScope.current ?: return this
    if (key == null) return this
    val motion = MaterialTheme.motionScheme
    return with(shared) {
        this@sharedCover.sharedElement(
            rememberSharedContentState(key),
            entry,
            boundsTransform = { _, _ -> motion.defaultSpatialSpec() },
        )
    }
}

@Composable
fun CoverImage(manga: Manga, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) =
    Artwork(manga.source, manga.cover, modifier, contentScale)

/** [source] 0 is a plain web image, from no reading source in particular. */
@Composable
fun Artwork(source: Long, url: String?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Crop) {
    val model = remember(source, url) { url?.let { Cover(source, it) } }
    var failed by remember(model) { mutableStateOf(model == null) }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest), Alignment.Center) {
        AsyncImage(model, null, Modifier.fillMaxSize(), contentScale = contentScale, onError = { failed = true }, onSuccess = { failed = false })
        if (failed) Symbol(R.drawable.ic_menu_book, null, Modifier.size(28.dp).alpha(0.4f))
    }
}

/** Grid tile. The corners relax and the cover dips slightly while pressed. */
@Composable
fun MangaTile(
    manga: Manga,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sharedKey: String? = null,
    badge: String? = null,
    onLongClick: (() -> Unit)? = null,
    note: String? = null,
    selected: Boolean = false,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val spec = MaterialTheme.motionScheme
    val corner by animateDpAsState(if (pressed || selected) 36.dp else 20.dp, spec.fastSpatialSpec(), label = "corner")
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, spec.fastSpatialSpec(), label = "scale")
    Column(
        modifier
            .combinedClickable(interactions, indication = null, onClick = onClick, onLongClick = onLongClick)
            .semantics(mergeDescendants = true) { role = Role.Button },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.7f)
                .sharedCover(sharedKey)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    shape = RoundedCornerShape(corner.coerceAtLeast(0.dp))
                    clip = true
                },
        ) {
            CoverImage(manga, Modifier.fillMaxSize())
            if (selected) SelectedMark()
            manga.rating?.takeIf { it > 0 && badge == null }?.let {
                Box(Modifier.align(Alignment.BottomStart).padding(8.dp)) { Pill(String.format(LocalConfiguration.current.locales[0], "%.1f", it), R.drawable.ic_star, MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)) }
            }
            if (badge != null) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.padding(8.dp).align(Alignment.TopEnd),
                ) {
                    Text(
                        badge,
                        style = MaterialTheme.typography.labelMediumEmphasized,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }
        Text(
            manga.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = if (note == null) 4.dp else 0.dp),
        )
        if (note != null) {
            Text(
                note, Modifier.padding(4.dp, 0.dp, 4.dp, 4.dp), style = MaterialTheme.typography.labelSmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun SourceIcon(info: SourceInfo, modifier: Modifier = Modifier) {
    if (info.icon != null) BroughtIcon(info.icon, modifier) else SourceIcon(info.id, info.name, modifier)
}

/** An icon that came with an extension: a drawable from its package, or an address. */
@Composable
fun BroughtIcon(icon: Any?, modifier: Modifier = Modifier) {
    val shaped = modifier.clip(MaterialTheme.shapes.medium)
    if (icon is String) Artwork(0, icon, shaped) else AsyncImage(icon, null, shaped, contentScale = ContentScale.Crop)
}

@Composable
fun SourceIcon(id: Long, name: String, modifier: Modifier = Modifier) {
    val res = remember(id) { BuiltinSourceManager.getIconRes(id, name) }
    if (res != null) {
        AsyncImage(res, null, modifier.clip(MaterialShapes.Cookie9Sided.toShape()), contentScale = ContentScale.Crop)
    } else {
        // Three colour pairs keep neighbours apart without inventing brand colours.
        val scheme = MaterialTheme.colorScheme
        val (back, ink) = when ((id and 0xff).toInt() % 3) {
            0 -> scheme.primaryContainer to scheme.onPrimaryContainer
            1 -> scheme.secondaryContainer to scheme.onSecondaryContainer
            else -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        }
        Box(modifier.background(back, MaterialShapes.Cookie9Sided.toShape()), contentAlignment = Alignment.Center) {
            Text(
                name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?", color = ink,
                style = MaterialTheme.typography.labelLargeEmphasized,
            )
        }
    }
}

/** Single-choice connected button group. */
@Composable
fun <T> Choice(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
) {
    // Equal shares of the width would cut large text short, so let it scroll instead.
    if (LocalDensity.current.fontScale > 1.3f) return ChoiceStrip(options, selected, onSelect, label, modifier)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, option ->
            ToggleButton(
                checked = option == selected,
                onCheckedChange = { onSelect(option) },
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                // Longer words get more room; four of them need it.
                modifier = Modifier.weight(if (options.size > 3) label(option).length + 4f else 1f).semantics { role = Role.RadioButton },
                contentPadding = if (options.size > 3) PaddingValues(horizontal = 10.dp) else ButtonDefaults.contentPaddingFor(ButtonDefaults.MinHeight),
            ) { Text(label(option), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** Like [Choice], for more options than fit side by side. */
@Composable
fun <T> ChoiceStrip(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    icon: (@Composable (T) -> Unit)? = null,
) {
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { i, option ->
            val shapes = when (i) {
                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
            val role = Modifier.heightIn(min = if (icon != null) 52.dp else 48.dp).semantics { role = Role.RadioButton }
            if (icon != null) {
                ToggleButton(option == selected, { onSelect(option) }, role, shapes = shapes, icon = { icon(option) }) {
                    Text(label(option), maxLines = 1)
                }
            } else {
                ToggleButton(option == selected, { onSelect(option) }, role, shapes = shapes) { Text(label(option), maxLines = 1) }
            }
        }
    }
}

/** Something to look for: known by name, not yet found in any source. */
@Composable
fun SuggestionTile(item: Suggestion, onClick: () -> Unit, modifier: Modifier = Modifier, dismiss: (() -> Unit)? = null) {
    var menu by remember { mutableStateOf(false) }
    Column(modifier.clip(RoundedCornerShape(20.dp)).combinedClickable(onClickLabel = "Search for it", onLongClickLabel = "More", onLongClick = dismiss?.let { { menu = true } }, onClick = onClick)) {
        Box {
            Artwork(0, item.cover, Modifier.fillMaxWidth().aspectRatio(0.7f).clip(RoundedCornerShape(20.dp)))
            item.score?.let { Box(Modifier.align(Alignment.BottomStart).padding(8.dp)) { Pill("$it%", R.drawable.ic_star, MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)) } }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Find it") }, { menu = false; onClick() }, leadingIcon = { Symbol(R.drawable.ic_search) })
                DropdownMenuItem({ Text("Not interested") }, { menu = false; dismiss?.invoke() }, leadingIcon = { Symbol(R.drawable.ic_visibility_off) })
            }
        }
        Text(
            item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(4.dp, 8.dp, 4.dp, 4.dp),
        )
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        ContainedLoadingIndicator(Modifier.size(72.dp))
    }
}

/** Empty and error states share one layout: a shape, a reason, a way out. */
@Composable
fun Message(
    @DrawableRes icon: Int,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Column(
        modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(112.dp)
                .background(MaterialTheme.colorScheme.secondaryContainer, MaterialShapes.Cookie7Sided.toShape()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(icon), null, Modifier.size(44.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Spacer(Modifier.height(24.dp))
        Text(title, style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        if (action != null) {
            Spacer(Modifier.height(24.dp))
            Button(onClick = onAction, shapes = ButtonDefaults.shapes()) { Text(action) }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) = Text(
    text,
    style = MaterialTheme.typography.titleLargeEmphasized,
    modifier = modifier.padding(top = 20.dp, bottom = 12.dp),
)

/** Segmented rows sit one tonal step above the page. Only real selection gets an accent fill. */
@Composable
fun rowColors(tintSelected: Boolean = true): ListItemColors {
    val base = MaterialTheme.colorScheme.surfaceContainer
    return if (tintSelected) ListItemDefaults.segmentedColors(containerColor = base)
    else ListItemDefaults.segmentedColors(
        containerColor = base,
        selectedContainerColor = base,
        selectedContentColor = MaterialTheme.colorScheme.onSurface,
        selectedLeadingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        selectedSupportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Three columns on the smallest phones, roomier tiles once there is space for them. */
object TileCells : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val min = if (availableSize > 560.dp.roundToPx()) 136.dp else 96.dp
        return with(GridCells.Adaptive(min)) { calculateCrossAxisCellSizes(availableSize, spacing) }
    }
}
