/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chromahub.rhythm.app.R
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.util.windowScreenHeightDp

/** What the entries of the player's 3-dot menu do. */
class PlayerMenuActions(
    val equalizer: () -> Unit,
    val saveQueue: () -> Unit,
    val clearQueue: () -> Unit,
    val goToAlbum: () -> Unit,
    val goToArtist: () -> Unit,
    val goToAlbumArtist: () -> Unit,
    val goToFolder: () -> Unit,
    val addToPlaylist: () -> Unit,
    val editTags: () -> Unit,
    val editLyrics: () -> Unit,
    val details: () -> Unit,
    val share: () -> Unit,
    val bookmarks: () -> Unit
)

private enum class Badge { NONE, ARROW, DISC, PENCIL }

private const val SCRIM = 0.32f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerMenu(actions: PlayerMenuActions, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    // The menu blends into the dimmed player behind it.
    val background = colors.surfaceContainer.let {
        if (it.luminance() < 0.5f) Color.Black.copy(alpha = SCRIM).compositeOver(it) else it
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        shape = RectangleShape,
        containerColor = background,
        contentColor = colors.onSurface,
        scrimColor = Color.Black.copy(alpha = SCRIM),
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0) }
    ) {
        @Composable
        fun Entry(label: Int, icon: String, action: () -> Unit, badge: Badge = Badge.NONE) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clickable(role = Role.Button) {
                        onDismiss()
                        action()
                    }
                    .padding(start = 20.dp, end = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BadgedIcon(icon, badge, colors.onSurface)
                Text(
                    text = stringResource(label),
                    modifier = Modifier.padding(start = 14.5.dp),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        @Composable
        fun Line() = HorizontalDivider(
            Modifier.padding(start = 60.dp, top = 8.dp, bottom = 12.dp),
            thickness = 1.dp,
            color = colors.onSurface.copy(alpha = 0.15f)
        )

        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = (windowScreenHeightDp() * 0.715f).dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(vertical = 12.dp)
        ) {
            Entry(R.string.zm_equalizer, "equalizer", actions.equalizer)
            Entry(R.string.zm_save_queue, "save", actions.saveQueue)
            Entry(R.string.zm_clear_queue, "clear_all", actions.clearQueue)
            Line()
            Entry(R.string.zm_go_to_album, "album", actions.goToAlbum, Badge.ARROW)
            Entry(R.string.zm_go_to_artist, "person", actions.goToArtist, Badge.ARROW)
            Entry(R.string.zm_go_to_album_artist, "person", actions.goToAlbumArtist, Badge.DISC)
            Entry(R.string.zm_go_to_folder, "folder", actions.goToFolder, Badge.ARROW)
            Line()
            Entry(R.string.zm_add_to_playlist, "playlist_add", actions.addToPlaylist)
            Entry(R.string.zm_tag_editor, "edit", actions.editTags)
            Entry(R.string.zm_tag_edit_lyrics, "chat_bubble", actions.editLyrics, Badge.PENCIL)
            Line()
            Entry(R.string.zm_details, "info", actions.details)
            Entry(R.string.zm_share, "share", actions.share)
            Entry(R.string.audio_bookmarks_title, "bookmark", actions.bookmarks)
        }
    }
}

/** A filled symbol with a small sign cut into its corner. */
@Composable
private fun BadgedIcon(icon: String, badge: Badge, tint: Color) {
    val cut = Modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    Box(if (badge == Badge.NONE) Modifier else cut, contentAlignment = Alignment.Center) {
        SymbolIcon(MaterialSymbolIcon(icon, filled = badge != Badge.PENCIL), null, Modifier.size(24.dp), tint)
        if (badge == Badge.PENCIL) {
            SymbolIcon(MaterialSymbolIcon("format_quote", filled = true), null, Modifier.padding(bottom = 3.dp, end = 4.dp).size(13.dp), tint)
        }
        if (badge != Badge.NONE) Canvas(Modifier.size(24.dp)) { badge(badge, tint) }
    }
}

private fun DrawScope.badge(badge: Badge, tint: Color) {
    val unit = size.width / 24
    fun at(x: Float, y: Float) = Offset(x * unit, y * unit)
    fun line(from: Offset, to: Offset, width: Float, color: Color = tint, blend: BlendMode = BlendMode.SrcOver) =
        drawLine(color, from, to, width * unit, blendMode = blend)
    when (badge) {
        Badge.ARROW -> {
            drawCircle(Color.Black, 6 * unit, at(18.5f, 17f), blendMode = BlendMode.Clear)
            line(at(14.5f, 17f), at(22.5f, 17f), 1.6f)
            line(at(14f, 17.4f), at(17.6f, 13.8f), 1.6f)
            line(at(14f, 16.6f), at(17.6f, 20.2f), 1.6f)
        }
        Badge.DISC -> {
            drawCircle(Color.Black, 5.8f * unit, at(17.8f, 16.5f), blendMode = BlendMode.Clear)
            drawCircle(tint, 3f * unit, at(17.8f, 16.5f), style = Stroke(2.6f * unit))
        }
        Badge.PENCIL -> {
            line(at(12f, 13.5f), at(23.5f, 2f), 6f, Color.Black, BlendMode.Clear)
            line(at(13f, 12.5f), at(20.2f, 5.3f), 2.8f)
            line(at(21f, 4.5f), at(22.4f, 3.1f), 2.8f)
        }
        Badge.NONE -> Unit
    }
}
