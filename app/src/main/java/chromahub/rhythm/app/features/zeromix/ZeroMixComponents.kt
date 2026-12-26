/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chromahub.rhythm.app.R
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.util.M3ImageUtils
import chromahub.rhythm.app.util.OutputSwitcherHelper
import chromahub.rhythm.app.util.windowScreenWidthDp
import kotlin.math.abs

internal val ArtShape = RoundedCornerShape(ZeroMixDimens.ArtCorner)

/** Outer margin of full-width content: wide on tablets, normal on phones. */
@Composable
internal fun contentMargin(): Dp = when {
    windowScreenWidthDp() >= 840 -> 40.dp
    windowScreenWidthDp() >= 360 -> 22.dp
    else -> 16.dp
}

/** [outlined] and [solid] are drawings that replace the symbol where it differs from the design. */
enum class ZeroMixTab(val titleRes: Int, val icon: MaterialSymbolIcon, val outlined: Int? = null, val solid: Int? = null) {
    HOME(R.string.zm_home, MaterialSymbolIcon("home"), R.drawable.ic_tab_home, R.drawable.ic_tab_home_filled),
    ALBUMS(R.string.zm_albums, MaterialSymbolIcon("album")),
    SONGS(R.string.zm_songs, MaterialSymbolIcon("music_note"), R.drawable.ic_tab_songs),
    PLAYLISTS(R.string.zm_playlists, MaterialSymbolIcon("queue_music")),
    ARTISTS(R.string.zm_artists, MaterialSymbolIcon("artist"))
}

@Composable
fun ZeroMixBottomBar(selected: ZeroMixTab, onSelect: (ZeroMixTab) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().background(colors.surfaceContainer)) {
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars),
            contentAlignment = Alignment.Center
        ) {
            Row(
                Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxWidth()
                    .height(ZeroMixDimens.BottomBarHeight)
                    .selectableGroup()
            ) {
                ZeroMixTab.entries.forEach { tab ->
                    val isSelected = tab == selected
                    val title = stringResource(tab.titleRes)
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .selectable(selected = isSelected, role = Role.Tab) {
                                if (isSelected) tabTappedAgain.tryEmit(tab) else onSelect(tab)
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            Modifier
                                .size(width = 64.dp, height = 32.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) colors.secondaryContainer else Color.Transparent),
                            contentAlignment = Alignment.Center
                        ) {
                            val drawing = if (isSelected) tab.solid else tab.outlined
                            val label = if (isSelected) null else title
                            val tint = if (isSelected) colors.onSecondaryContainer else colors.onSurfaceVariant
                            if (drawing != null) {
                                Icon(painterResource(drawing), label, Modifier.size(24.dp), tint)
                            } else {
                                SymbolIcon(if (isSelected) tab.icon.filled() else tab.icon, label, Modifier.size(24.dp), tint)
                            }
                        }
                        if (isSelected) {
                            Text(
                                text = title,
                                modifier = Modifier.padding(top = 4.dp),
                                color = if (colors.secondary == colors.primary) colors.primary else colors.onSurface,
                                fontSize = 12.sp,
                                lineHeight = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ZeroMixMiniPlayer(
    song: Song,
    isPlaying: Boolean,
    progress: () -> Float,
    onPlayPause: () -> Unit,
    onOpen: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val accent = colors.primary
    val next by rememberUpdatedState(onSkipNext)
    val previous by rememberUpdatedState(onSkipPrevious)
    Row(
        modifier
            .fillMaxWidth()
            .height(ZeroMixDimens.MiniPlayerHeight)
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(colors.surfaceContainer)
            .pointerInput(Unit) {
                var travelled = 0f
                detectHorizontalDragGestures(
                    onDragStart = { travelled = 0f },
                    onDragEnd = {
                        if (abs(travelled) > 64.dp.toPx()) if (travelled < 0) next() else previous()
                    }
                ) { _, amount -> travelled += amount }
            }
            .clickable(onClick = onOpen)
            .drawBehind {
                val thickness = 2.dp.toPx()
                drawRect(
                    color = accent,
                    topLeft = Offset(0f, size.height - thickness),
                    size = Size(size.width * progress().coerceIn(0f, 1f), thickness)
                )
            }
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(start = 8.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        M3ImageUtils.TrackImage(
            imageUrl = song.artworkUri,
            trackName = song.title,
            modifier = Modifier.size(48.dp),
            shape = ArtShape,
            applyExpressiveShape = false
        )
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            ScrollingText(song.title, color = colors.onSurface, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
            Text(
                text = song.artist,
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onPlayPause) {
            SymbolIcon(
                imageVector = MaterialSymbolIcon(if (isPlaying) "pause" else "play_arrow"),
                contentDescription = stringResource(R.string.zm_play_pause),
                modifier = Modifier.size(28.dp),
                tint = colors.onSurface.copy(alpha = 0.8f)
            )
        }
    }
}

@Composable
internal fun SearchBar(onMenuClick: () -> Unit, onSearchClick: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .height(48.dp)
            .clip(CircleShape)
            .background(colors.surfaceContainer)
            .clickable(role = Role.Button, onClick = onSearchClick)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onMenuClick) {
            SymbolIcon(
                imageVector = MaterialSymbolIcon("menu"),
                contentDescription = stringResource(R.string.zm_open_menu),
                tint = colors.onSurfaceVariant
            )
        }
        Text(
            text = stringResource(R.string.zm_search_hint),
            modifier = Modifier.weight(1f).padding(start = 4.dp),
            color = colors.onSurfaceVariant,
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        IconButton(onClick = { OutputSwitcherHelper.showOutputSwitcher(context) }) {
            SymbolIcon(
                imageVector = MaterialSymbolIcon("cast"),
                contentDescription = stringResource(R.string.zm_play_on_device),
                tint = colors.onSurfaceVariant
            )
        }
    }
}

/** One choice in a [SortButton] menu. */
internal data class SortChoice<T>(val value: T, val label: String)

@Composable
internal fun <T> SortButton(
    choices: List<SortChoice<T>>,
    selected: T,
    ascending: Boolean,
    onChange: (T, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box(modifier) {
        TextButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 8.dp)) {
            Text(
                text = choices.firstOrNull { it.value == selected }?.label ?: choices.first().label,
                color = colors.onSurfaceVariant,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium
            )
            SymbolIcon(
                imageVector = MaterialSymbolIcon(if (ascending) "arrow_upward" else "arrow_downward"),
                contentDescription = stringResource(R.string.zm_sort_reverse),
                modifier = Modifier.padding(start = 6.dp).size(18.dp),
                tint = colors.onSurfaceVariant
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = colors.surfaceContainerHigh) {
            choices.forEach { choice ->
                val isSelected = choice.value == selected
                DropdownMenuItem(
                    text = {
                        Text(
                            text = choice.label,
                            color = if (isSelected) colors.primary else colors.onSurface,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    trailingIcon = if (isSelected) {
                        {
                            SymbolIcon(
                                imageVector = MaterialSymbolIcon(if (ascending) "arrow_upward" else "arrow_downward"),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = colors.primary
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        open = false
                        // Picking the current choice again reverses it.
                        onChange(choice.value, if (isSelected) !ascending else true)
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SongRow(
    song: Song,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val highlight = rememberSongHighlight()
    Row(
        modifier
            .fillMaxWidth()
            .height(72.dp)
            .background(if (isCurrent) highlight.color.copy(alpha = highlight.alpha) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onMenuClick)
            .padding(start = contentMargin(), end = contentMargin() - 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(44.dp)) {
            M3ImageUtils.TrackImage(
                imageUrl = song.artworkUri,
                trackName = song.title,
                modifier = Modifier.fillMaxSize(),
                shape = ArtShape,
                applyExpressiveShape = false
            )
            if (isCurrent) {
                Box(
                    Modifier.fillMaxSize().clip(ArtShape).background(Color.Black.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    EqualizerBars(color = highlight.color, animate = isPlaying, modifier = Modifier.size(18.dp))
                }
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                text = song.title,
                color = colors.onSurface,
                fontSize = 16.sp,
                lineHeight = 21.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${song.artist}  •  ${formatTrackTime(song.duration)}",
                color = colors.onSurfaceVariant,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onMenuClick) {
            SymbolIcon(
                imageVector = MaterialSymbolIcon("more_vert"),
                contentDescription = stringResource(R.string.zm_more_options),
                tint = colors.onSurface.copy(alpha = 0.75f)
            )
        }
    }
}

@Composable
internal fun EqualizerBars(color: Color, animate: Boolean, modifier: Modifier = Modifier) {
    val phases = if (animate) {
        val transition = rememberInfiniteTransition(label = "equalizer")
        listOf(420, 560, 480).map { duration ->
            transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(duration, easing = LinearEasing), RepeatMode.Reverse),
                label = "bar"
            )
        }
    } else {
        remember { listOf(0.35f, 0.65f, 1f).map { mutableFloatStateOf(it) } }
    }
    Canvas(modifier) {
        val slot = size.width / phases.size
        phases.forEachIndexed { index, height ->
            val barHeight = size.height * height.value
            drawRoundRect(
                color = color,
                topLeft = Offset(index * slot + slot * 0.12f, size.height - barHeight),
                size = Size(slot * 0.76f, barHeight),
                cornerRadius = CornerRadius(1.dp.toPx())
            )
        }
    }
}

/** Square album artwork with its menu button, title and artist. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AlbumTile(
    title: String,
    artist: String,
    artwork: Any?,
    onClick: () -> Unit,
    menu: List<Pair<Int, () -> Unit>>,
    modifier: Modifier = Modifier,
    onPlay: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    Column(modifier.combinedClickable(onClick = onClick, onLongClick = { menuOpen = true })) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            M3ImageUtils.AlbumArt(
                imageUrl = artwork,
                albumName = title,
                modifier = Modifier.fillMaxSize(),
                shape = ArtShape,
                applyExpressiveShape = false
            )
            Box(Modifier.align(Alignment.TopEnd)) {
                IconButton(onClick = { menuOpen = true }) {
                    // The shadow keeps the white dots visible on white artwork.
                    SymbolIcon(
                        imageVector = MaterialSymbolIcon("more_vert"),
                        contentDescription = null,
                        modifier = Modifier.blur(3.dp, BlurredEdgeTreatment.Unbounded),
                        tint = Color.Black.copy(alpha = 0.8f)
                    )
                    SymbolIcon(
                        imageVector = MaterialSymbolIcon("more_vert"),
                        contentDescription = stringResource(R.string.zm_more_options),
                        tint = Color.White
                    )
                }
                ActionMenu(menuOpen, menu) { menuOpen = false }
            }
            if (onPlay != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(8.dp)
                        .size(32.dp)
                        .clip(ArtShape)
                        .background(Color(0xE61C1C1C))
                        .clickable(role = Role.Button, onClick = onPlay),
                    contentAlignment = Alignment.Center
                ) {
                    SymbolIcon(
                        imageVector = MaterialSymbolIcon("play_arrow").filled(),
                        contentDescription = stringResource(R.string.zm_play, title),
                        modifier = Modifier.size(22.dp),
                        tint = Color.White.copy(alpha = 0.85f)
                    )
                }
            }
        }
        Text(
            text = title,
            modifier = Modifier.padding(top = 6.dp),
            color = colors.onSurface,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = artist,
            color = colors.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Round artist picture with the name centred below. */
@Composable
internal fun ArtistTile(name: String, artwork: Any?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        M3ImageUtils.ArtistImage(
            imageUrl = artwork,
            artistName = name,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            shape = CircleShape,
            applyExpressiveShape = false
        )
        Text(
            text = name,
            modifier = Modifier.padding(top = 6.dp),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Square artwork with the song title and artist centred below. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SongTile(song: Song, onClick: () -> Unit, onMenuClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.combinedClickable(onClick = onClick, onLongClick = onMenuClick), horizontalAlignment = Alignment.CenterHorizontally) {
        M3ImageUtils.TrackImage(
            imageUrl = song.artworkUri,
            trackName = song.title,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            shape = ArtShape,
            applyExpressiveShape = false
        )
        Text(
            text = song.title,
            modifier = Modifier.padding(top = 6.dp),
            color = colors.onSurface,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = song.artist,
            color = colors.onSurfaceVariant,
            fontSize = 13.sp,
            lineHeight = 17.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** One line that moves sideways when it does not fit, fading at both ends. */
@Composable
internal fun ScrollingText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    fontWeight: FontWeight,
    modifier: Modifier = Modifier
) {
    var overflows by remember(text) { mutableStateOf(false) }
    var container by remember { mutableIntStateOf(Int.MAX_VALUE) }
    val fade = 16.dp
    Text(
        text = text,
        modifier = modifier
            .graphicsLayer { if (overflows) compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (overflows) {
                    val edge = (fade.toPx() / size.width).coerceAtMost(0.5f)
                    drawRect(
                        Brush.horizontalGradient(0f to Color.Transparent, edge to Color.Black, 1f - edge to Color.Black, 1f to Color.Transparent),
                        blendMode = BlendMode.DstIn
                    )
                }
            }
            .onSizeChanged { container = it.width }
            .basicMarquee(iterations = Int.MAX_VALUE, spacing = MarqueeSpacing(48.dp)),
        color = color,
        fontSize = fontSize,
        lineHeight = lineHeight,
        fontWeight = fontWeight,
        maxLines = 1,
        softWrap = false,
        onTextLayout = { overflows = it.size.width > container }
    )
}

/** Row with artwork, two lines of text and an optional menu; used for albums, artists, folders and playlists. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ItemRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    menu: List<Pair<Int, () -> Unit>> = emptyList(),
    leading: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .height(72.dp)
            .combinedClickable(onClick = onClick, onLongClick = { if (menu.isNotEmpty()) menuOpen = true })
            .padding(start = contentMargin(), end = contentMargin() - 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { leading() }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, color = colors.onSurface, fontSize = 16.sp, lineHeight = 21.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) {
                Text(
                    subtitle,
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (menu.isNotEmpty()) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    SymbolIcon(
                        imageVector = MaterialSymbolIcon("more_vert"),
                        contentDescription = stringResource(R.string.zm_more_options),
                        tint = colors.onSurface.copy(alpha = 0.75f)
                    )
                }
                ActionMenu(menuOpen, menu) { menuOpen = false }
            }
        }
    }
}

@Composable
internal fun ActionMenu(expanded: Boolean, actions: List<Pair<Int, () -> Unit>>, onDismiss: () -> Unit) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        actions.forEach { (label, action) ->
            DropdownMenuItem(
                text = { Text(stringResource(label)) },
                onClick = {
                    onDismiss()
                    action()
                }
            )
        }
    }
}

@Composable
internal fun IconTile(icon: String, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, shape: Shape = ArtShape) {
    Box(
        Modifier.fillMaxSize().clip(shape).background(MaterialTheme.colorScheme.surfaceContainer),
        contentAlignment = Alignment.Center
    ) {
        SymbolIcon(imageVector = MaterialSymbolIcon(icon), contentDescription = null, tint = tint)
    }
}

@Composable
internal fun EmptyState(title: String, text: String, modifier: Modifier = Modifier, icon: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val content: @Composable (Alignment.Horizontal, TextAlign, Modifier) -> Unit = { alignment, textAlign, textModifier ->
        Column(textModifier, horizontalAlignment = alignment) {
            Text(title, color = colors.onSurface, fontSize = 20.sp, fontWeight = FontWeight.Medium, textAlign = textAlign)
            Text(
                text = text,
                modifier = Modifier.padding(top = 12.dp),
                color = colors.onSurfaceVariant,
                fontSize = 14.sp,
                lineHeight = 20.sp,
                textAlign = textAlign
            )
        }
    }
    Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        if (windowScreenWidthDp() >= 600) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                icon()
                content(Alignment.CenterHorizontally, TextAlign.Center, Modifier.padding(start = 40.dp))
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                icon()
                content(Alignment.CenterHorizontally, TextAlign.Center, Modifier.padding(top = 24.dp))
            }
        }
    }
}

/** Grey playlist lines with a plus in the accent color. */
@Composable
internal fun PlaylistPlusIcon(modifier: Modifier = Modifier) {
    val grey = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    Canvas(modifier.size(width = 96.dp, height = 68.dp).clearAndSetSemantics { }) {
        val bar = size.height * 0.15f
        listOf(0.6f, 0.6f, 0.4f).forEachIndexed { index, width ->
            drawRect(grey, Offset(0f, index * bar * 1.95f), Size(size.width * width, bar))
        }
        val plus = size.width * 0.5f
        val left = size.width - plus
        val top = size.height - plus
        drawRect(accent, Offset(left, top + (plus - bar) / 2), Size(plus, bar))
        drawRect(accent, Offset(left + (plus - bar) / 2, top), Size(bar, plus))
    }
}

@Composable
internal fun ScreenTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    background: Color = Color.Transparent,
    actions: @Composable () -> Unit = {}
) {
    Row(
        modifier
            .fillMaxWidth()
            .background(background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .height(60.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            SymbolIcon(
                imageVector = MaterialSymbolIcon("arrow_back"),
                contentDescription = stringResource(R.string.zm_back),
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
            )
        }
        Text(
            text = title,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        actions()
        Spacer(Modifier.size(4.dp))
    }
}

/** An icon that is 24dp unless [modifier] sets a size. The shared icon fills whatever space it is given. */
@Composable
internal fun SymbolIcon(
    imageVector: MaterialSymbolIcon,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current
) {
    chromahub.rhythm.app.shared.presentation.components.icons.Icon(imageVector, contentDescription, modifier.size(24.dp), tint)
}
