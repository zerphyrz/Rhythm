/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chromahub.rhythm.app.R
import chromahub.rhythm.app.features.local.presentation.viewmodel.MusicViewModel
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.QueueBottomSheet
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.util.M3ImageUtils
import chromahub.rhythm.app.util.windowScreenWidthDp
import kotlinx.coroutines.launch

/** The project this app is built on accepts donations here. */
private const val DONATE_URL = "https://ko-fi.com/anjishnunandi"

/** Screens the drawer opens through navigation. */
class ZeroMixDrawerDestinations(
    val library: () -> Unit,
    val songs: () -> Unit,
    val folders: () -> Unit,
    val equalizer: () -> Unit,
    val settings: () -> Unit,
    val about: () -> Unit
)

@Composable
fun ZeroMixDrawer(
    state: DrawerState,
    enabled: Boolean,
    viewModel: MusicViewModel,
    destinations: ZeroMixDrawerDestinations,
    content: @Composable () -> Unit
) {
    val scope = rememberCoroutineScope()
    val song by viewModel.currentSong.collectAsState()
    var showQueue by remember { mutableStateOf(false) }
    var showSpeedChanger by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    val go = { action: () -> Unit ->
        scope.launch { state.close() }
        action()
    }

    ModalNavigationDrawer(
        drawerState = state,
        gesturesEnabled = enabled || state.isOpen,
        scrimColor = Color.Black.copy(alpha = 0.6f),
        drawerContent = {
            val drawerWidth = minOf(316, windowScreenWidthDp() * 85 / 100).dp
            Column(
                Modifier
                    .fillMaxHeight()
                    .width(drawerWidth)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .verticalScroll(rememberScrollState())
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
            ) {
                DrawerHeader(song)
                DrawerItem(R.string.zm_library, "library_music", selected = true) { go(destinations.library) }
                DrawerItem(R.string.zm_folders, "folder") { go(destinations.folders) }
                DrawerItem(R.string.zm_playing_queue, "playlist_play") { go { showQueue = true } }
                DrawerItem(R.string.zm_speed_changer, "speed") { go { showSpeedChanger = true } }
                DrawerItem(R.string.zm_equalizer, "equalizer") { go(destinations.equalizer) }
                DrawerItem(R.string.zm_scan_media, "scanner") { go { viewModel.refreshLibrary() } }
                DrawerItem(R.string.zm_settings, "settings") { go(destinations.settings) }
                DrawerItem(R.string.zm_about, "info") { go(destinations.about) }
                DrawerItem(R.string.zm_donate, "redeem") { go { runCatching { uriHandler.openUri(DONATE_URL) } } }
                Box(Modifier.height(12.dp))
            }
        },
        content = content
    )
    BackHandler(enabled = state.isOpen) { scope.launch { state.close() } }

    if (showQueue) {
        val queue by viewModel.currentQueue.collectAsState()
        val shuffle by viewModel.isShuffleEnabled.collectAsState()
        val repeat by viewModel.repeatMode.collectAsState()
        QueueBottomSheet(
            currentSong = song,
            queue = queue.songs,
            currentQueueIndex = queue.currentIndex,
            isShuffleEnabled = shuffle,
            repeatMode = repeat,
            onSongClick = {
                viewModel.playSong(it)
                showQueue = false
            },
            onSongClickAtIndex = {
                viewModel.playSongAtIndex(it)
                showQueue = false
            },
            onDismiss = { showQueue = false },
            onRemoveSongAtIndex = viewModel::removeFromQueueAtIndex,
            onMoveQueueItem = viewModel::moveQueueItem,
            onAddSongsClick = {
                showQueue = false
                destinations.songs()
            },
            onClearQueue = viewModel::clearQueue,
            onToggleShuffle = viewModel::toggleShuffle,
            onToggleRepeat = viewModel::toggleRepeatMode
        )
    }
    if (showSpeedChanger) {
        SpeedChangerDialog(
            viewModel = viewModel,
            onDismiss = { showSpeedChanger = false },
            onOpenEqualizer = {
                showSpeedChanger = false
                destinations.equalizer()
            }
        )
    }
}

@Composable
private fun DrawerHeader(song: Song?) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().height(176.dp)) {
        if (song != null) {
            M3ImageUtils.TrackImage(
                imageUrl = song.artworkUri,
                trackName = null,
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(0.dp),
                applyExpressiveShape = false
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to colors.surfaceContainer.copy(alpha = 0.35f),
                        1f to colors.surfaceContainer
                    )
                )
            )
        }
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                .padding(start = 32.dp, end = 16.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (song == null) {
                Box(Modifier.size(64.dp)) { IconTile("music_note", colors.primary, CircleShape) }
            } else {
                M3ImageUtils.TrackImage(
                    imageUrl = song.artworkUri,
                    trackName = song.title,
                    modifier = Modifier.size(64.dp),
                    shape = CircleShape,
                    applyExpressiveShape = false
                )
            }
            Column(Modifier.padding(start = 14.dp)) {
                Text(
                    text = song?.title ?: stringResource(R.string.app_name),
                    color = colors.onSurface,
                    fontSize = 16.sp,
                    lineHeight = 21.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = song?.artist ?: stringResource(R.string.zm_nothing_playing),
                    color = colors.onSurface.copy(alpha = 0.7f),
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DrawerItem(titleRes: Int, icon: String, selected: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val color = if (selected) colors.primary else colors.onSurface
    val symbol = MaterialSymbolIcon(icon)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(end = 8.dp)
            .height(48.dp)
            .clip(RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp))
            .background(if (selected) colors.primary.copy(alpha = 0.24f) else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
            .padding(start = 42.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(symbol, contentDescription = null, tint = color)
        Text(
            text = stringResource(titleRes),
            modifier = Modifier.padding(start = 16.dp),
            color = color,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
