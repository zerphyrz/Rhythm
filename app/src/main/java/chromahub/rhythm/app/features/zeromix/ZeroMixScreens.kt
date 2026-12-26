/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chromahub.rhythm.app.R
import chromahub.rhythm.app.shared.presentation.components.dialogs.CreatePlaylistDialog
import chromahub.rhythm.app.features.local.presentation.viewmodel.MusicViewModel
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.data.model.FolderNode
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.shared.data.model.findAlbumForSong
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.AddToPlaylistBottomSheet
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.SongInfoBottomSheet
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.SongOverflowBottomSheet
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.ui.LocalMiniPlayerPadding

/** A plain list of songs: history, favorites, most played or recently added. */
@Composable
fun ZeroMixCollectionScreen(
    collection: SongCollection,
    library: ZeroMixLibrary,
    viewModel: MusicViewModel,
    appSettings: AppSettings,
    navigator: ZeroMixNavigator,
    onBack: () -> Unit
) {
    val favorites by viewModel.favoriteSongs.collectAsState()
    val playCounts by viewModel.songPlayCounts.collectAsState()
    val songs = remember(collection, library.songs, library.recentlyPlayed, favorites, playCounts) {
        when (collection) {
            SongCollection.HISTORY -> library.recentlyPlayed
            SongCollection.FAVORITES -> library.songs.filter { it.id in favorites }
            SongCollection.MOST_PLAYED -> library.songs.filter { (playCounts[it.id] ?: 0) > 0 }
                .sortedByDescending { playCounts[it.id] ?: 0 }.take(100)
            SongCollection.RECENTLY_ADDED -> library.songs.sortedByDescending { it.dateAdded }.take(200)
        }.distinctBy { it.id }
    }
    SongListScreen(stringResource(collection.titleRes), songs, library, viewModel, appSettings, navigator, onBack)
}

@Composable
private fun SongListScreen(
    title: String,
    songs: List<Song>,
    library: ZeroMixLibrary,
    viewModel: MusicViewModel,
    appSettings: AppSettings,
    navigator: ZeroMixNavigator,
    onBack: () -> Unit
) {
    var songMenu by remember { mutableStateOf<Song?>(null) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ScreenTopBar(title, onBack)
        if (songs.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(
                    title = stringResource(R.string.zm_no_songs_title),
                    text = stringResource(R.string.zm_no_history_text)
                ) {
                    Icon(
                        icon = MaterialSymbolIcon("library_music"),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        size = 72.dp
                    )
                }
            }
        } else {
            LazyColumn(contentPadding = bottomPadding()) {
                item(key = "header") { SongCountHeader(songs, viewModel) }
                itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                    SongRow(
                        song = song,
                        isCurrent = song.id == library.currentSong?.id,
                        isPlaying = library.isPlaying,
                        onClick = { viewModel.playQueue(songs, enableShuffle = false, startIndex = index) },
                        onMenuClick = { songMenu = song }
                    )
                }
            }
        }
    }
    songMenu?.let { SongMenu(it, library, viewModel, appSettings, navigator) { songMenu = null } }
}

@Composable
private fun bottomPadding() = PaddingValues(bottom = LocalMiniPlayerPadding.current.calculateBottomPadding() + 16.dp)

@Composable
private fun SongCountHeader(songs: List<Song>, viewModel: MusicViewModel) {
    val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
    Row(
        Modifier.fillMaxWidth().padding(start = contentMargin(), end = contentMargin() - 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = pluralStringResource(R.plurals.zm_song_count, songs.size, songs.size),
            modifier = Modifier.weight(1f),
            color = tint,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
        IconButton(onClick = { viewModel.playShuffled(songs) }) {
            SymbolIcon(MaterialSymbolIcon("shuffle"), stringResource(R.string.zm_shuffle_all), Modifier.size(22.dp), tint = tint)
        }
    }
}

/** Skips folders that only lead to a single other folder, such as /storage/emulated/0. */
internal fun FolderNode.firstBranch(): FolderNode {
    var node = this
    while (node.songs.isEmpty() && node.subFolders.size == 1) node = node.subFolders.values.first()
    return node
}

internal fun FolderNode.allSongs(): List<Song> = songs + subFolders.values.flatMap { it.allSongs() }

@Composable
fun ZeroMixFoldersScreen(
    library: ZeroMixLibrary,
    viewModel: MusicViewModel,
    appSettings: AppSettings,
    navigator: ZeroMixNavigator,
    onBack: () -> Unit
) {
    val tree by viewModel.folderTree.collectAsState()
    val visibleIds = remember(library.songs) { library.songs.mapTo(HashSet()) { it.id } }
    val root = remember(tree) { tree?.firstBranch() }
    // Names of the opened folders below the root.
    var trail by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val folder = trail.fold(root) { node, name -> node?.subFolders?.get(name)?.firstBranch() } ?: root
    var songMenu by remember { mutableStateOf<Song?>(null) }
    val goUp = { if (trail.isEmpty()) onBack() else trail = trail.dropLast(1) }

    BackHandler(enabled = trail.isNotEmpty()) { goUp() }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ScreenTopBar(
            title = if (trail.isEmpty()) stringResource(R.string.zm_folders) else folder?.name.orEmpty(),
            onBack = goUp
        )
        val folders = remember(folder, visibleIds) {
            folder?.subFolders.orEmpty().entries
                .map { (name, node) -> Triple(name, node.firstBranch(), node.allSongs().filter { it.id in visibleIds }) }
                .filter { it.third.isNotEmpty() }
                .sortedBy { it.second.name.lowercase() }
        }
        val songs = remember(folder, visibleIds) {
            folder?.songs.orEmpty().filter { it.id in visibleIds }.sortedBy { it.title.lowercase() }
        }
        LazyColumn(contentPadding = bottomPadding()) {
            items(folders, key = { "folder:${it.first}" }) { (name, node, content) ->
                ItemRow(
                    title = node.name,
                    subtitle = pluralStringResource(R.plurals.zm_song_count, content.size, content.size),
                    onClick = { trail = trail + name },
                    menu = listOf(
                        R.string.zm_play_now to { viewModel.playSongs(content) },
                        R.string.zm_shuffle to { viewModel.playShuffled(content) },
                        R.string.zm_add_to_queue to { content.forEach(viewModel::addSongToQueue) }
                    )
                ) { IconTile("folder", MaterialTheme.colorScheme.primary) }
            }
            if (songs.isNotEmpty()) {
                item(key = "header") { SongCountHeader(songs, viewModel) }
            }
            itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                SongRow(
                    song = song,
                    isCurrent = song.id == library.currentSong?.id,
                    isPlaying = library.isPlaying,
                    onClick = { viewModel.playQueue(songs, enableShuffle = false, startIndex = index) },
                    onMenuClick = { songMenu = song }
                )
            }
            if (folder != null && folders.isEmpty() && songs.isEmpty()) {
                item(key = "empty") { NoSongs(viewModel) }
            }
        }
    }
    songMenu?.let { SongMenu(it, library, viewModel, appSettings, navigator) { songMenu = null } }
}

private enum class SongMenuPage { ACTIONS, PLAYLISTS, NEW_PLAYLIST, INFO, EDIT }

/** The 3-dot menu of a song, with the sheets it leads to. */
@Composable
internal fun SongMenu(
    song: Song,
    library: ZeroMixLibrary,
    viewModel: MusicViewModel,
    appSettings: AppSettings,
    navigator: ZeroMixNavigator,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val favorites by viewModel.favoriteSongs.collectAsState()
    var page by remember(song.id) { mutableStateOf(SongMenuPage.ACTIONS) }
    val toast = { message: String -> Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    // An action that opens another page runs just before the sheet reports that it was dismissed.
    val dismiss = { from: SongMenuPage -> if (page == from) onDone() }

    when (page) {
        SongMenuPage.ACTIONS -> SongOverflowBottomSheet(
            song = song,
            onDismiss = { dismiss(SongMenuPage.ACTIONS) },
            onPlay = {
                val index = library.songs.indexOfFirst { it.id == song.id }
                if (index >= 0) viewModel.playQueue(library.songs, enableShuffle = false, startIndex = index) else viewModel.playSong(song)
            },
            onEditSong = { page = SongMenuPage.EDIT },
            onPlayNext = { viewModel.playNext(song) },
            onAddToQueue = { viewModel.addSongToQueue(song) },
            isFavorite = song.id in favorites,
            onToggleFavorite = { viewModel.toggleFavorite(song) },
            onAddToPlaylist = { page = SongMenuPage.PLAYLISTS },
            onGoToAlbum = { library.albums.findAlbumForSong(song)?.let(navigator.openAlbum) },
            onGoToArtist = { library.artists.findArtistForSong(song)?.let(navigator.openArtist) },
            onShowSongInfo = { page = SongMenuPage.INFO },
            onAddToBlacklist = { appSettings.addToBlacklist(song.id) },
            onDeleteSong = { viewModel.deleteSong(song) }
        )

        SongMenuPage.PLAYLISTS -> AddToPlaylistBottomSheet(
            song = song,
            playlists = library.playlists,
            onDismissRequest = { dismiss(SongMenuPage.PLAYLISTS) },
            onAddToPlaylist = { playlist ->
                viewModel.addSongToPlaylist(song, playlist.id) { toast(it) }
                onDone()
            },
            onCreateNewPlaylist = { page = SongMenuPage.NEW_PLAYLIST }
        )

        SongMenuPage.NEW_PLAYLIST -> CreatePlaylistDialog(
            onDismiss = onDone,
            onConfirm = { name ->
                viewModel.createPlaylist(name)
                onDone()
            },
            song = song,
            onConfirmWithSong = { name ->
                viewModel.createPlaylist(name, listOf(song))
                onDone()
            }
        )

        SongMenuPage.INFO, SongMenuPage.EDIT -> SongDetails(song, page == SongMenuPage.EDIT, viewModel, appSettings, onDone)
    }
}

@Composable
private fun SongDetails(
    song: Song,
    startInEditMode: Boolean,
    viewModel: MusicViewModel,
    appSettings: AppSettings,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    var onEditFinished by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val finish = { saved: Boolean, message: String ->
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        onEditFinished?.invoke(saved)
        onEditFinished = null
    }
    val writePermission = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            viewModel.completeMetadataWriteAfterPermission(
                onSuccess = { finish(true, context.getString(R.string.localnavigation_metadata_saved_successfully)) },
                onError = { finish(false, it) }
            )
        } else {
            viewModel.cancelPendingMetadataWrite()
            finish(false, context.getString(R.string.localnavigation_permission_denied_changes_saved))
        }
    }
    SongInfoBottomSheet(
        song = song,
        onDismiss = onDone,
        appSettings = appSettings,
        startInEditMode = startInEditMode,
        onEditSong = { title, artist, album, genre, year, trackNumber, artworkUri, removeArtwork, albumArtist, composer, discNumber, onComplete ->
            onEditFinished = onComplete
            viewModel.saveMetadataChanges(
                song = song,
                title = title,
                artist = artist,
                album = album,
                genre = genre,
                year = year,
                trackNumber = trackNumber,
                artworkUri = artworkUri,
                removeArtwork = removeArtwork,
                albumArtist = albumArtist,
                composer = composer,
                discNumber = discNumber,
                onSuccess = { finish(true, context.getString(R.string.localnavigation_metadata_saved_successfully)) },
                onError = { finish(false, it) },
                onPermissionRequired = { request ->
                    writePermission.launch(IntentSenderRequest.Builder(request.intentSender).build())
                }
            )
        }
    )
}
