/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.shared.presentation.components.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import chromahub.rhythm.app.features.zeromix.ZeroMixDimens
import chromahub.rhythm.app.features.zeromix.ZeroMixMiniPlayer
import androidx.compose.ui.platform.LocalContext
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.data.model.Song

/** Mini player themes: this one, "MATERIAL" and "EXPRESSIVE". */
const val ZEROMIX_MINI_PLAYER = "ZEROMIX"
val MINI_PLAYER_THEMES = listOf(ZEROMIX_MINI_PLAYER, "MATERIAL", "EXPRESSIVE")

fun miniPlayerHeightFor(themeId: String): Dp = when (themeId) {
    ZEROMIX_MINI_PLAYER -> ZeroMixDimens.MiniPlayerHeight
    "EXPRESSIVE" -> 84.dp
    else -> 110.dp
}

/** Space below the mini player; ZeroMix's sits directly on what is under it. */
fun miniPlayerGapFor(themeId: String): Dp = if (themeId == ZEROMIX_MINI_PLAYER) 0.dp else 8.dp

@Composable
fun MiniPlayer(
    song: Song?,
    isPlaying: Boolean,
    progress: () -> Float,
    onPlayPause: () -> Unit,
    onPlayerClick: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier,
    onSkipPrevious: () -> Unit = {},
    onDismiss: () -> Unit = {},
    isMediaLoading: Boolean = false,
    verticalDragEnabled: Boolean = true
) {
    val context = LocalContext.current
    val appSettings = remember { AppSettings.getInstance(context) }
    val miniPlayerThemeId by appSettings.miniPlayerThemeId.collectAsState()

    if (miniPlayerThemeId == ZEROMIX_MINI_PLAYER) {
        ZeroMixMiniPlayer(
            song = song ?: return,
            isPlaying = isPlaying,
            progress = progress,
            onPlayPause = onPlayPause,
            onOpen = onPlayerClick,
            onSkipNext = onSkipNext,
            onSkipPrevious = onSkipPrevious,
            modifier = modifier
        )
    } else if (miniPlayerThemeId == "EXPRESSIVE") {
        ExpressiveMiniPlayer(
            song = song,
            isPlaying = isPlaying,
            progress = progress,
            onPlayPause = onPlayPause,
            onPlayerClick = onPlayerClick,
            onSkipNext = onSkipNext,
            onSkipPrevious = onSkipPrevious,
            onDismiss = onDismiss,
            isMediaLoading = isMediaLoading,
            verticalDragEnabled = verticalDragEnabled,
            modifier = modifier
        )
    } else {
        MaterialMiniPlayer(
            song = song,
            isPlaying = isPlaying,
            progress = progress,
            onPlayPause = onPlayPause,
            onPlayerClick = onPlayerClick,
            onSkipNext = onSkipNext,
            onSkipPrevious = onSkipPrevious,
            onDismiss = onDismiss,
            isMediaLoading = isMediaLoading,
            verticalDragEnabled = verticalDragEnabled,
            modifier = modifier
        )
    }
}
