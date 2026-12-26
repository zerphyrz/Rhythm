/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chromahub.rhythm.app.R
import chromahub.rhythm.app.features.local.presentation.viewmodel.MusicViewModel
import chromahub.rhythm.app.shared.data.model.Album
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.data.model.Artist
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.ui.LocalMiniPlayerPadding
import chromahub.rhythm.app.util.ArtistSeparator
import chromahub.rhythm.app.util.windowScreenHeightDp
import chromahub.rhythm.app.util.windowScreenWidthDp
import coil.compose.AsyncImage
import coil.request.ImageRequest

/** An artist's photo, songs, albums and singles. */
@Composable
fun ZeroMixArtistScreen(
    name: String,
    library: ZeroMixLibrary,
    viewModel: MusicViewModel,
    appSettings: AppSettings,
    navigator: ZeroMixNavigator,
    onBack: () -> Unit
) {
    val delimiters by appSettings.artistSeparatorDelimiters.collectAsState()
    val split by appSettings.artistSeparatorEnabled.collectAsState()
    val byAlbumArtist by appSettings.groupByAlbumArtist.collectAsState()
    val artist = remember(library.artists, name) { library.artists.firstOrNull { it.name.equals(name, ignoreCase = true) } }
    val songs = remember(library.songs, name, delimiters, split, byAlbumArtist) {
        library.songs.filter { it.isBy(name, delimiters, split, byAlbumArtist) }
            .ifEmpty { library.songs.filter { it.isBy(name, delimiters, split, !byAlbumArtist) } }
            .sortedBy { it.title.lowercase() }
    }
    val albums = remember(library.albums, songs) {
        val ids = songs.mapTo(HashSet()) { it.id }
        library.albums.filter { album -> album.songs.any { it.id in ids } }
    }
    LaunchedEffect(artist?.id, artist?.artworkUri == null) {
        if (artist != null && artist.artworkUri == null) viewModel.refreshArtistImage(artist.id)
    }

    val listState = rememberLazyListState()
    val pastHeader by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    var songMenu by remember { mutableStateOf<Song?>(null) }
    val background = MaterialTheme.colorScheme.background
    val miniPlayer = LocalMiniPlayerPadding.current.calculateBottomPadding()

    Box(Modifier.fillMaxSize().background(background)) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = miniPlayer + 104.dp)) {
            item(key = "header") { ArtistHeader(name, artist?.artworkUri ?: library.artistCovers[name.lowercase()], songs) }
            item(key = "songs") { GroupTitle(R.string.zm_songs, Modifier.padding(top = 20.dp, bottom = 12.dp)) }
            itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                SongRow(
                    song = song,
                    isCurrent = song.id == library.currentSong?.id,
                    isPlaying = library.isPlaying,
                    onClick = { viewModel.playQueue(songs, enableShuffle = false, startIndex = index) },
                    onMenuClick = { songMenu = song }
                )
            }
            val (singles, full) = albums.partition { it.songs.size == 1 }
            albumRow(R.string.zm_albums, full, viewModel, navigator)
            albumRow(R.string.zm_singles, singles, viewModel, navigator)
        }
        ScreenTopBar(
            title = if (pastHeader) name else "",
            onBack = onBack,
            background = if (pastHeader) background else Color.Transparent
        ) { ArtistMenu(artist, songs, viewModel) }
        if (songs.isNotEmpty()) {
            FloatingActionButton(
                onClick = { viewModel.playSongs(songs) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 21.dp, bottom = miniPlayer + 21.dp).size(64.dp),
                shape = RoundedCornerShape(16.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
            ) {
                SymbolIcon(MaterialSymbolIcon("play_arrow", filled = true), stringResource(R.string.zm_play, name), Modifier.size(30.dp))
            }
        }
    }
    songMenu?.let { SongMenu(it, library, viewModel, appSettings, navigator) { songMenu = null } }
}

internal fun Song.isBy(name: String, delimiters: String, split: Boolean, byAlbumArtist: Boolean): Boolean {
    val owner = albumArtist?.trim()?.takeIf { byAlbumArtist && it.isNotEmpty() && !it.equals("<unknown>", ignoreCase = true) } ?: artist
    return owner.equals(name, ignoreCase = true) ||
        ArtistSeparator.splitArtistNames(owner, delimiters, split).any { it.equals(name, ignoreCase = true) }
}

@Composable
private fun ArtistHeader(name: String, photo: Any?, songs: List<Song>) {
    val colors = MaterialTheme.colorScheme
    // A square photo across the whole width, but never more than half of a tall or wide screen.
    val height = minOf(windowScreenWidthDp(), (windowScreenHeightDp() * 0.55f).toInt()).coerceAtLeast(240).dp
    Box(Modifier.fillMaxWidth().heightIn(min = height), contentAlignment = Alignment.BottomCenter) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current).data(photo).crossfade(true).build(),
            contentDescription = null,
            modifier = Modifier.fillMaxWidth().height(height).align(Alignment.TopCenter),
            // Faces are usually in the upper part.
            alignment = BiasAlignment(0f, -0.4f),
            contentScale = ContentScale.Crop
        )
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    // The first part keeps the status bar and buttons readable on bright photos.
                    0f to colors.background.copy(alpha = 0.35f),
                    0.25f to Color.Transparent,
                    0.6f to colors.background.copy(alpha = 0.05f),
                    0.95f to colors.background,
                    1f to colors.background
                )
            )
        )
        Column(
            Modifier.fillMaxWidth().padding(horizontal = contentMargin()).padding(top = 120.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = name,
                color = colors.onBackground,
                fontSize = 36.sp,
                lineHeight = 42.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = pluralStringResource(R.plurals.zm_song_count, songs.size, songs.size) + "  •  " + formatTrackTime(songs.sumOf { it.duration }),
                modifier = Modifier.padding(top = 4.dp),
                color = colors.onSurfaceVariant,
                fontSize = 15.sp,
                lineHeight = 20.sp
            )
        }
    }
}

@Composable
private fun GroupTitle(title: Int, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(title),
        modifier = modifier.padding(horizontal = contentMargin()),
        color = MaterialTheme.colorScheme.onBackground,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Bold
    )
}

private fun LazyListScope.albumRow(title: Int, albums: List<Album>, viewModel: MusicViewModel, navigator: ZeroMixNavigator) {
    if (albums.isEmpty()) return
    item(key = "band-$title") {
        Spacer(Modifier.padding(top = 16.dp).fillMaxWidth().height(12.dp).background(MaterialTheme.colorScheme.surfaceContainer))
        GroupTitle(title, Modifier.padding(top = 26.dp, bottom = 26.dp))
    }
    item(key = "albums-$title") {
        LazyRow(
            contentPadding = PaddingValues(horizontal = contentMargin()),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(albums, key = { it.id }) { album ->
                AlbumTile(
                    title = album.title,
                    artist = album.artist,
                    artwork = album.artworkUri,
                    onClick = { navigator.openAlbum(album) },
                    menu = albumMenu(album, viewModel, navigator),
                    onPlay = { viewModel.playAlbum(album) },
                    modifier = Modifier.width(homeTile())
                )
            }
        }
    }
}

@Composable
private fun ArtistMenu(artist: Artist?, songs: List<Song>, viewModel: MusicViewModel) {
    var open by remember { mutableStateOf(false) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && artist != null) viewModel.updateArtistArtwork(artist, uri)
    }
    val actions = buildList {
        if (songs.isNotEmpty()) {
            add(R.string.zm_shuffle to { viewModel.playShuffled(songs) })
            add(R.string.zm_add_to_queue to { viewModel.addSongsToQueue(songs) })
        }
        if (artist != null) {
            add(R.string.zm_change_photo to {
                pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            })
            add(R.string.zm_reset_photo to {
                viewModel.updateArtistArtwork(artist, null) { viewModel.refreshArtistImage(artist.id) }
            })
        }
    }
    if (actions.isEmpty()) return
    Box {
        IconButton(onClick = { open = true }) {
            SymbolIcon(MaterialSymbolIcon("more_vert"), stringResource(R.string.zm_more_options), tint = MaterialTheme.colorScheme.onSurface)
        }
        ActionMenu(open, actions) { open = false }
    }
}
