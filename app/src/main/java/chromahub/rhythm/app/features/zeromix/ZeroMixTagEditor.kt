/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import chromahub.rhythm.app.R
import chromahub.rhythm.app.features.local.presentation.viewmodel.MusicViewModel
import chromahub.rhythm.app.network.NetworkClient
import chromahub.rhythm.app.network.YTMusicClient
import chromahub.rhythm.app.network.YTMusicContext
import chromahub.rhythm.app.network.YTMusicSearchRequest
import chromahub.rhythm.app.network.extractAlbumImageUrl
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.ExtendedSongInfo
import chromahub.rhythm.app.shared.presentation.components.bottomsheets.resolveSongInfoArtworkUri
import chromahub.rhythm.app.util.M3ImageUtils
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.ui.LocalMiniPlayerPadding
import chromahub.rhythm.app.util.MediaUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "ZeroMixTagEditor"

/** Writes the edited tags. The last argument reports whether that worked. */
typealias SaveTags = (
    title: String,
    artist: String,
    album: String,
    genre: String,
    year: Int,
    trackNumber: Int,
    artworkUri: Uri?,
    removeArtwork: Boolean,
    albumArtist: String?,
    composer: String?,
    discNumber: Int,
    onComplete: (success: Boolean) -> Unit
) -> Unit

/** The tag editor as a screen of its own, with the mini player below it. */
@Composable
fun ZeroMixTagEditorScreen(song: Song, viewModel: MusicViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val info by produceState<ExtendedSongInfo?>(null, song.id) {
        value = withContext(Dispatchers.IO) { MediaUtils.getExtendedSongInfo(context, song) }
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        SongTagEditor(
            song = song,
            info = info,
            onBack = onBack,
            onSave = rememberTagSaver(song, viewModel),
            bottomPadding = LocalMiniPlayerPadding.current.calculateBottomPadding()
        )
    }
}

/** The tag editor on top of whatever is open. */
@Composable
internal fun SongTagEditorDialog(
    song: Song,
    extendedInfo: ExtendedSongInfo?,
    onDismiss: () -> Unit,
    onSave: SaveTags,
    onShowLyricsEditor: (() -> Unit)?
) {
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
            SongTagEditor(song, extendedInfo, onDismiss, onSave, 0.dp, onShowLyricsEditor)
        }
    }
}

/** Saves tags through [viewModel], asking for permission to change the file when Android wants that. */
@Composable
internal fun rememberTagSaver(song: Song, viewModel: MusicViewModel): SaveTags {
    val context = LocalContext.current
    var onFinished by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val finish = { saved: Boolean, message: String ->
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        onFinished?.invoke(saved)
        onFinished = null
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
    return { title, artist, album, genre, year, trackNumber, artworkUri, removeArtwork, albumArtist, composer, discNumber, onComplete ->
        onFinished = onComplete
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
}

/** The editable text of a song's tags, in the order they are shown. */
internal data class TagFields(
    val title: String,
    val album: String,
    val artist: String,
    val albumArtist: String,
    val composer: String,
    val genre: String,
    val year: String,
    val track: String,
    val disc: String
) {
    companion object {
        fun of(song: Song, info: ExtendedSongInfo): TagFields {
            // Android stores disc 2, track 5 as 2005.
            val track = if (song.trackNumber >= 1000) song.trackNumber % 1000 else song.trackNumber
            val disc = if (song.trackNumber >= 1000) song.trackNumber / 1000 else song.discNumber.takeIf { it > 0 } ?: info.discNumber
            val year = if (song.year > 0) song.year else info.year
            return TagFields(
                title = song.title,
                album = song.album,
                artist = song.artist,
                albumArtist = song.albumArtist ?: info.albumArtist,
                composer = info.composer,
                genre = song.genre ?: info.genre,
                year = if (year > 0) year.toString() else "",
                track = if (track > 0) track.toString() else "",
                disc = if (disc > 0) disc.toString() else "1"
            )
        }
    }
}

/** [info] holds the tags that are read from the file itself; editing starts once they are there. */
@Composable
private fun SongTagEditor(
    song: Song,
    info: ExtendedSongInfo?,
    onBack: () -> Unit,
    onSave: SaveTags,
    bottomPadding: Dp,
    onShowLyricsEditor: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val original = remember(song.id, info) { info?.let { TagFields.of(song, it) } }
    // One value per field, so that the text survives a rotation.
    var title by rememberSaveable(song.id, original) { mutableStateOf(original?.title ?: song.title) }
    var album by rememberSaveable(song.id, original) { mutableStateOf(original?.album ?: song.album) }
    var artist by rememberSaveable(song.id, original) { mutableStateOf(original?.artist ?: song.artist) }
    var albumArtist by rememberSaveable(song.id, original) { mutableStateOf(original?.albumArtist.orEmpty()) }
    var composer by rememberSaveable(song.id, original) { mutableStateOf(original?.composer.orEmpty()) }
    var genre by rememberSaveable(song.id, original) { mutableStateOf(original?.genre.orEmpty()) }
    var year by rememberSaveable(song.id, original) { mutableStateOf(original?.year.orEmpty()) }
    var track by rememberSaveable(song.id, original) { mutableStateOf(original?.track.orEmpty()) }
    var disc by rememberSaveable(song.id, original) { mutableStateOf(original?.disc.orEmpty()) }
    var newCover by rememberSaveable(song.id) { mutableStateOf<Uri?>(null) }
    var removeCover by rememberSaveable(song.id) { mutableStateOf(false) }

    var saving by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val ready = original != null && !saving

    val currentCover by produceState(song.artworkUri, song.id, song.artworkUri) {
        value = withContext(Dispatchers.IO) { resolveSongInfoArtworkUri(context, song) }
    }
    val pickCover = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            newCover = uri
            removeCover = false
        }
    }
    fun toast(message: Int) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

    fun save() {
        saving = true
        onSave(
            title.trim(), artist.trim(), album.trim(), genre.trim(),
            year.toIntOrNull() ?: 0, track.toIntOrNull() ?: 0,
            newCover, removeCover, albumArtist.trim(), composer.trim(), disc.toIntOrNull() ?: 1
        ) { success ->
            saving = false
            if (success) onBack()
        }
    }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) save() else toast(R.string.localnavigation_permission_denied_changes_saved)
    }
    fun saveWithPermission() {
        val needed = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> Manifest.permission.READ_MEDIA_AUDIO
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> Manifest.permission.WRITE_EXTERNAL_STORAGE
            else -> null
        }
        if (needed == null || ContextCompat.checkSelfPermission(context, needed) == PackageManager.PERMISSION_GRANTED) {
            save()
        } else {
            askPermission.launch(needed)
        }
    }
    fun findCover() {
        searching = true
        scope.launch {
            val found = withContext(Dispatchers.IO) { runCatching { downloadCover(context, song.id, title, artist, album) } }
            searching = false
            found.onSuccess { uri ->
                if (uri != null) {
                    newCover = uri
                    removeCover = false
                } else {
                    toast(R.string.songinfobottomsheet_no_artwork_found_for)
                }
            }.onFailure {
                Log.w(TAG, "Cover search failed", it)
                toast(R.string.songinfobottomsheet_failed_to_download_artwork_1)
            }
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenTopBar(stringResource(R.string.zm_tag_editor), onBack) {
            val menu = buildList {
                if (NetworkClient.isDeezerApiEnabled() || NetworkClient.isYTMusicApiEnabled()) {
                    add(R.string.zm_tag_find_cover to { if (!searching && ready) findCover() })
                }
                onShowLyricsEditor?.let { add(R.string.zm_tag_edit_lyrics to it) }
            }
            if (menu.isNotEmpty()) {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        SymbolIcon(MaterialSymbolIcon("more_vert"), stringResource(R.string.zm_more_options))
                    }
                    ActionMenu(menuOpen, menu) { menuOpen = false }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 23.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(Modifier.widthIn(max = 640.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        Cover(
                            artwork = if (removeCover) null else newCover ?: currentCover,
                            title = song.title,
                            searching = searching,
                            enabled = ready,
                            onEdit = { pickCover.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            onRemove = {
                                newCover = null
                                removeCover = true
                            }
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = song.title,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 18.sp,
                                lineHeight = 22.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = song.artist,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    TagField(R.string.zm_tag_title, title, ready) { title = it }
                    TagField(R.string.zm_tag_album, album, ready) { album = it }
                    TagField(R.string.zm_tag_artist, artist, ready) { artist = it }
                    TagField(R.string.zm_tag_album_artist, albumArtist, ready) { albumArtist = it }
                    TagField(R.string.zm_tag_composer, composer, ready) { composer = it }
                    TagField(R.string.zm_tag_genres, genre, ready) { genre = it }
                    TagField(R.string.zm_tag_year, year, ready, digits = 4) { year = it }
                    TagField(R.string.zm_tag_track, track, ready, digits = 3) { track = it }
                    TagField(R.string.zm_tag_disc, disc, ready, digits = 3) { disc = it }
                    // Room to scroll the last field above the save button.
                    Box(Modifier.padding(PaddingValues(bottom = bottomPadding + 104.dp)))
                }
            }
            FloatingActionButton(
                onClick = { if (ready && title.isNotBlank() && artist.isNotBlank()) saveWithPermission() },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 21.dp, bottom = bottomPadding + 21.dp).size(64.dp),
                shape = RoundedCornerShape(16.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
            ) {
                if (saving) {
                    CircularProgressIndicator(Modifier.size(24.dp), color = MaterialTheme.colorScheme.onTertiaryContainer, strokeWidth = 3.dp)
                } else {
                    SymbolIcon(MaterialSymbolIcon("save", filled = true), stringResource(R.string.zm_tag_save))
                }
            }
        }
    }
}

@Composable
private fun Cover(artwork: Uri?, title: String, searching: Boolean, enabled: Boolean, onEdit: () -> Unit, onRemove: () -> Unit) {
    Box(Modifier.size(139.dp), contentAlignment = Alignment.Center) {
        M3ImageUtils.TrackImage(artwork, title, Modifier.fillMaxSize(), shape = ArtShape, applyExpressiveShape = false)
        if (searching) {
            CircularProgressIndicator(color = Color.White)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CoverButton("edit", R.string.zm_tag_change_cover, enabled, onEdit)
                if (artwork != null) CoverButton("delete", R.string.zm_tag_remove_cover, enabled, onRemove)
            }
        }
    }
}

@Composable
private fun CoverButton(icon: String, label: Int, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.75f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        SymbolIcon(MaterialSymbolIcon(icon, filled = true), stringResource(label), tint = Color.White)
    }
}

/** [digits] limits the field to a number of that length. */
@Composable
private fun TagField(label: Int, value: String, enabled: Boolean, digits: Int = 0, onChange: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value,
        onValueChange = { text -> onChange(if (digits > 0) text.filter(Char::isDigit).take(digits) else text) },
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(stringResource(label)) },
        textStyle = LocalTextStyle.current.copy(fontSize = 16.sp, lineHeight = 20.sp),
        singleLine = true,
        shape = RoundedCornerShape(4.dp),
        keyboardOptions = KeyboardOptions(
            capitalization = if (digits > 0) KeyboardCapitalization.None else KeyboardCapitalization.Words,
            keyboardType = if (digits > 0) KeyboardType.Number else KeyboardType.Text,
            imeAction = ImeAction.Next
        ),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedBorderColor = colors.outline,
            disabledBorderColor = colors.outline,
            disabledTextColor = colors.onSurface,
            disabledLabelColor = colors.onSurfaceVariant
        )
    )
}

/** Downloads the best matching cover to a temporary file, or returns null when there is none. */
private suspend fun downloadCover(context: Context, songId: String, title: String, artist: String, album: String): Uri? {
    var imageUrl: String? = null

    if (NetworkClient.isDeezerApiEnabled()) {
        val deezerApi = NetworkClient.deezerApiService
        if (deezerApi != null) {
            try {
                val query = if (artist.isNotBlank() && !artist.equals("Unknown", ignoreCase = true)) {
                    "${title.trim()} ${artist.trim()}"
                } else title.trim()
                val response = deezerApi.searchAlbums(query)
                val albumList = response.data
                if (!albumList.isNullOrEmpty()) {
                    val best = albumList.firstOrNull { albumItem ->
                        (album.isNotBlank() && albumItem.title.contains(album, ignoreCase = true)) ||
                        albumItem.artist?.name?.contains(artist, ignoreCase = true) == true
                    } ?: albumList.firstOrNull()
                    imageUrl = best?.coverXl ?: best?.coverBig ?: best?.coverMedium ?: best?.cover
                }
            } catch (e: Exception) {
                Log.w(TAG, "Deezer album search failed: ${e.message}")
            }
        }
    }

    if (imageUrl.isNullOrEmpty() && NetworkClient.isYTMusicApiEnabled()) {
        val apiService = NetworkClient.ytmusicApiService
        if (apiService != null) {
            try {
                val searchQuery = "${title.trim()} ${artist.trim()}"
                val searchRequest = YTMusicSearchRequest(
                    context = YTMusicContext(YTMusicClient()),
                    query = searchQuery,
                    params = "EgWKAQIIAWoKEAoQAxAEEAkQBQ%3D%3D"
                )
                val response = apiService.search(request = searchRequest)
                if (response.isSuccessful) {
                    imageUrl = response.body()?.extractAlbumImageUrl()
                } else {
                    Log.w(TAG, "YTMusic search unsuccessful: ${response.code()}")
                }
            } catch (e: Exception) {
                Log.w(TAG, "YTMusic album search failed: ${e.message}")
            }
        }
    }
    val url = imageUrl?.takeIf { it.isNotEmpty() } ?: return null
    val request = okhttp3.Request.Builder().url(url).build()
    return NetworkClient.genericHttpClient.newCall(request).execute().use { response ->
        check(response.isSuccessful) { "HTTP ${response.code}" }
        val file = File(context.cacheDir, "temp_artwork_fetched_${songId.hashCode()}_${System.currentTimeMillis()}.jpg")
        file.writeBytes(response.body.bytes())
        Uri.fromFile(file)
    }
}
