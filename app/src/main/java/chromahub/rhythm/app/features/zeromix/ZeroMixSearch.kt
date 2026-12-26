/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import chromahub.rhythm.app.R
import chromahub.rhythm.app.features.local.presentation.viewmodel.MusicViewModel
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.data.model.Playlist
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.ui.LocalMiniPlayerPadding
import chromahub.rhythm.app.util.M3ImageUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.math.min

private enum class SearchFilter(val labelRes: Int) {
    ALL(R.string.zm_search_all),
    SONGS(R.string.zm_songs),
    ALBUMS(R.string.zm_albums),
    ARTISTS(R.string.zm_artists),
    GENRES(R.string.zm_tag_genres),
    PLAYLISTS(R.string.zm_playlists)
}

/** Results of every kind that "All" shows before its arrow leads to the rest. */
private const val PREVIEW = 4

/** What was found for [query]. */
private class Found(val query: String, val results: SearchResults)

@Composable
fun ZeroMixSearchScreen(
    query: String,
    onQueryChange: (String) -> Unit,
    library: ZeroMixLibrary,
    viewModel: MusicViewModel,
    appSettings: AppSettings,
    navigator: ZeroMixNavigator,
    onBack: () -> Unit
) {
    val focus = LocalFocusManager.current
    var filter by rememberSaveable { mutableStateOf(SearchFilter.ALL) }
    var songMenu by remember { mutableStateOf<Song?>(null) }
    val leave = {
        focus.clearFocus()
        onQueryChange("")
        onBack()
    }
    BackHandler { leave() }
    ResizeForKeyboard()

    val search by produceState<LibrarySearch?>(null, library.songs, library.albums, library.artists, library.playlists) {
        value = withContext(Dispatchers.Default) {
            val playlists = library.playlists.filter { it.id !in Playlist.DEFAULT_PLAYLIST_IDS }
            LibrarySearch(library.songs, library.albums, library.artists, playlists)
        }
    }
    // The last results stay until the new ones are there, so that typing does not make the list flicker.
    val found by produceState<Found?>(null, search, query) {
        value = if (query.isBlank()) null else search?.let { withContext(Dispatchers.Default) { Found(query, it.find(query)) } } ?: value
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        SearchField(query, onQueryChange, leave, openKeyboard = appSettings.showKeyboardOnSearchOpen.value)
        FilterChips(filter) { filter = it }
        val shown = found?.takeIf { query.isNotBlank() }
        val rows = shown?.results?.only(filter)
        if (rows == null || rows.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(bottom = bottomSpace())) {
                if (shown != null) {
                    Text(
                        text = stringResource(R.string.search_no_results_query_format, shown.query.trim()),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = contentMargin()),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 15.sp
                    )
                }
                SearchArt(Modifier.fillMaxWidth().weight(1f))
            }
        } else {
            val state = remember(filter) { LazyListState() }
            LaunchedEffect(state, shown.query) { state.scrollToItem(0) }
            LaunchedEffect(state) {
                snapshotFlow { state.isScrollInProgress }.collectLatest { if (it) focus.clearFocus() }
            }
            val sections = Sections(filter, library, viewModel, navigator, { filter = it }, { songMenu = it }) { focus.clearFocus() }
            WithScrollHandle(state) {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state,
                    contentPadding = PaddingValues(bottom = bottomSpace() + 16.dp)
                ) { results(rows, sections) }
            }
        }
    }
    songMenu?.let { SongMenu(it, library, viewModel, appSettings, navigator) { songMenu = null } }
}

/** The keyboard or the mini player, whichever takes more room. */
@Composable
private fun bottomSpace() = max(
    with(LocalDensity.current) { WindowInsets.ime.getBottom(this).toDp() },
    LocalMiniPlayerPadding.current.calculateBottomPadding()
)

/** Without this, Android may push the whole screen up instead of telling how tall the keyboard is. */
@Composable
private fun ResizeForKeyboard() {
    val window = (LocalContext.current as? Activity)?.window ?: return
    DisposableEffect(window) {
        val before = window.attributes.softInputMode
        @Suppress("DEPRECATION")
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        onDispose { window.setSoftInputMode(before) }
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit, onBack: () -> Unit, openKeyboard: Boolean) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    var field by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
    // The query can also change from outside, for example when a genre is opened.
    if (field.text != query) field = TextFieldValue(query, TextRange(query.length))
    LaunchedEffect(Unit) { if (openKeyboard && query.isEmpty()) requester.requestFocus() }
    val style = TextStyle(color = colors.onSurface, fontSize = 17.sp, fontWeight = FontWeight.Medium, fontFamily = MaterialTheme.typography.bodyLarge.fontFamily)

    Spacer(Modifier.windowInsetsPadding(WindowInsets.statusBars))
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.surfaceContainer)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .height(64.dp)
            .padding(start = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            SymbolIcon(MaterialSymbolIcon("arrow_back"), stringResource(R.string.zm_back), tint = colors.onSurface.copy(alpha = 0.8f))
        }
        BasicTextField(
            value = field,
            onValueChange = {
                field = it
                if (it.text != query) onQueryChange(it.text)
            },
            modifier = Modifier.weight(1f).padding(start = 4.dp).focusRequester(requester),
            textStyle = style,
            singleLine = true,
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            decorationBox = { text ->
                Box(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.CenterStart) {
                    if (field.text.isEmpty()) {
                        Text(
                            text = stringResource(R.string.zm_search_hint),
                            color = colors.onSurfaceVariant,
                            style = style,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    text()
                }
            }
        )
        if (query.isNotEmpty()) {
            IconButton(onClick = {
                onQueryChange("")
                requester.requestFocus()
            }) {
                SymbolIcon(MaterialSymbolIcon("close"), stringResource(R.string.clear_search), tint = colors.onSurfaceVariant)
            }
        }
    }
    HorizontalDivider(color = colors.outline)
}

@Composable
private fun FilterChips(selected: SearchFilter, onSelect: (SearchFilter) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val scroll = rememberScrollState()
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(scroll)
            .padding(horizontal = contentMargin(), vertical = 22.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SearchFilter.entries.forEach { filter ->
            val isSelected = filter == selected
            val position = remember { BringIntoViewRequester() }
            LaunchedEffect(isSelected) {
                if (isSelected) if (filter.ordinal == 0) scroll.animateScrollTo(0) else position.bringIntoView()
            }
            Box(
                Modifier
                    .bringIntoViewRequester(position)
                    .height(36.dp)
                    .clip(ArtShape)
                    .then(if (isSelected) Modifier.background(colors.secondaryContainer) else Modifier.border(1.dp, colors.outline, ArtShape))
                    .selectable(selected = isSelected, role = Role.Tab) { onSelect(filter) }
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(filter.labelRes),
                    color = if (isSelected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

private fun SearchResults.isEmpty() =
    songs.isEmpty() && albums.isEmpty() && artists.isEmpty() && genres.isEmpty() && playlists.isEmpty()

private fun SearchResults.only(filter: SearchFilter) = when (filter) {
    SearchFilter.ALL -> this
    SearchFilter.SONGS -> SearchResults(songs = songs)
    SearchFilter.ALBUMS -> SearchResults(albums = albums)
    SearchFilter.ARTISTS -> SearchResults(artists = artists)
    SearchFilter.GENRES -> SearchResults(genres = genres)
    SearchFilter.PLAYLISTS -> SearchResults(playlists = playlists)
}

private class Sections(
    val filter: SearchFilter,
    val library: ZeroMixLibrary,
    val viewModel: MusicViewModel,
    val navigator: ZeroMixNavigator,
    val onFilter: (SearchFilter) -> Unit,
    val onSongMenu: (Song) -> Unit,
    val hideKeyboard: () -> Unit
)

private fun LazyListScope.results(found: SearchResults, on: Sections) {
    section(SearchFilter.SONGS, found.songs, on, { it.id }) { index, song ->
        SongRow(
            song = song,
            isCurrent = song.id == on.library.currentSong?.id,
            isPlaying = on.library.isPlaying,
            onClick = {
                on.hideKeyboard()
                on.viewModel.playQueue(found.songs, enableShuffle = false, startIndex = index)
            },
            onMenuClick = {
                on.hideKeyboard()
                on.onSongMenu(song)
            }
        )
    }
    section(SearchFilter.ALBUMS, found.albums, on, { it.id }) { _, album ->
        ItemRow(
            title = album.title,
            subtitle = album.artist,
            onClick = { on.navigator.openAlbum(album) },
            menu = albumMenu(album, on.viewModel, on.navigator)
        ) { M3ImageUtils.AlbumArt(album.artworkUri, album.title, Modifier.fillMaxSize(), ArtShape, applyExpressiveShape = false) }
    }
    section(SearchFilter.ARTISTS, found.artists, on, { it.id }) { _, artist ->
        ItemRow(
            title = artist.name,
            subtitle = pluralStringResource(R.plurals.zm_song_count, artist.numberOfTracks, artist.numberOfTracks),
            onClick = { on.navigator.openArtist(artist) }
        ) {
            M3ImageUtils.ArtistImage(on.library.artistImage(artist), artist.name, Modifier.fillMaxSize(), CircleShape, applyExpressiveShape = false)
        }
    }
    section(SearchFilter.GENRES, found.genres, on, { it.name }) { _, genre ->
        ItemRow(
            title = genre.name,
            subtitle = pluralStringResource(R.plurals.zm_song_count, genre.songs.size, genre.songs.size),
            onClick = {
                on.hideKeyboard()
                on.viewModel.playQueue(genre.songs, enableShuffle = false)
            },
            menu = listOf(
                R.string.zm_play_now to { on.viewModel.playSongs(genre.songs) },
                R.string.zm_shuffle to { on.viewModel.playShuffled(genre.songs) },
                R.string.zm_add_to_queue to { genre.songs.forEach(on.viewModel::addSongToQueue) }
            )
        ) { IconTile("music_note", MaterialTheme.colorScheme.primary) }
    }
    section(SearchFilter.PLAYLISTS, found.playlists, on, { it.id }) { _, playlist ->
        ItemRow(
            title = playlist.name,
            subtitle = pluralStringResource(R.plurals.zm_song_count, playlist.songs.size, playlist.songs.size),
            onClick = { on.navigator.openPlaylist(playlist) },
            menu = listOf(
                R.string.zm_play_now to { on.viewModel.playPlaylist(playlist) },
                R.string.zm_shuffle to { on.viewModel.playPlaylistShuffled(playlist) }
            )
        ) {
            val artwork = playlist.artworkUri ?: playlist.songs.firstNotNullOfOrNull { it.artworkUri }
            if (artwork == null) {
                IconTile("queue_music")
            } else {
                M3ImageUtils.PlaylistImage(artwork, playlist.name, Modifier.fillMaxSize(), ArtShape, applyExpressiveShape = false)
            }
        }
    }
}

private fun <T> LazyListScope.section(
    kind: SearchFilter,
    items: List<T>,
    on: Sections,
    key: (T) -> String,
    row: @Composable (Int, T) -> Unit
) {
    if (items.isEmpty()) return
    val all = on.filter == SearchFilter.ALL
    if (all) item(key = "title:$kind", contentType = "title") {
        SectionTitle(kind.labelRes, top = 0.dp, bottom = 4.dp, showArrow = items.size > PREVIEW) { on.onFilter(kind) }
    }
    itemsIndexed(if (all) items.take(PREVIEW) else items, key = { _, item -> "$kind:${key(item)}" }, contentType = { _, _ -> kind }) { index, item ->
        row(index, item)
    }
    if (all) item(key = "gap:$kind", contentType = "gap") { Spacer(Modifier.height(16.dp)) }
}

/** Size of the drawing that the coordinates below belong to. */
private const val ART_WIDTH = 1080f
private const val ART_HEIGHT = 744f

/** A shape around ([x], [y]), drawn as a dark body with an outline that is moved away from it by [shift]. */
private class ArtPiece(val x: Float, val y: Float, val shift: Offset, val path: Path)

private fun disc(x: Float, y: Float, radius: Float, hole: Float, shift: Offset) = ArtPiece(x, y, shift, Path().apply {
    fillType = PathFillType.EvenOdd
    addOval(Rect(Offset.Zero, radius))
    if (hole > 0) addOval(Rect(Offset.Zero, hole))
})

private fun artPieces(): List<ArtPiece> = listOf(
    disc(90f, 210f, 146f, 36f, Offset(23f, 20f)),
    disc(878f, 362f, 66f, 18f, Offset(11f, 8f)),
    disc(1040f, 607f, 116f, 25f, Offset(21f, 17f)),
    // A note: its head, stem and flag.
    disc(461f, 619f, 87f, 0f, Offset(36f, 40f)),
    ArtPiece(461f, 619f, Offset(38f, 41f), Path().apply {
        moveTo(47f, -358f)
        lineTo(121f, -380f)
        lineTo(181f, -161f)
        cubicTo(185f, -119f, 164f, -79f, 125f, -69f)
        close()
    }),
    ArtPiece(461f, 619f, Offset(37f, 41f), Path().apply {
        moveTo(148f, -441f)
        cubicTo(177f, -479f, 215f, -491f, 251f, -471f)
        lineTo(336f, -422f)
        cubicTo(308f, -381f, 268f, -373f, 233f, -392f)
        close()
    }),
    ArtPiece(331f, 358f, Offset(12f, 1f), Path().apply {
        moveTo(-48f, -15f)
        cubicTo(-46f, -45f, -25f, -67f, 2f, -67f)
        cubicTo(26f, -67f, 40f, -49f, 40f, -29f)
        cubicTo(40f, -9f, 29f, -4f, 31f, 17f)
        lineTo(8f, 27f)
        cubicTo(2f, 0f, 15f, -8f, 15f, -27f)
        cubicTo(15f, -36f, 9f, -41f, 0f, -41f)
        cubicTo(-13f, -41f, -21f, -31f, -22f, -14f)
        close()
        addOval(Rect(Offset(32f, 49f), 16.5f))
    }),
    ArtPiece(954f, 158f, Offset(5f, 5f), Path().apply {
        moveTo(-30f, -37f)
        cubicTo(-22f, -46f, -12f, -49f, -2f, -49f)
        cubicTo(20f, -49f, 31f, -36f, 31f, -21f)
        cubicTo(31f, 2f, 4f, 3f, -4f, 18f)
        lineTo(-21f, 12f)
        cubicTo(-14f, -7f, 12f, -6f, 12f, -20f)
        cubicTo(12f, -32f, -7f, -37f, -17f, -21f)
        close()
        addOval(Rect(Offset(-19f, 36f), 12f))
    })
)

/** The drawing at the bottom of an empty search. */
@Composable
private fun SearchArt(modifier: Modifier) {
    val body = MaterialTheme.colorScheme.surfaceContainer
    val outline = MaterialTheme.colorScheme.primary
    Spacer(
        modifier.clipToBounds().drawWithCache {
            val pieces = artPieces()
            // On wide screens the shapes move apart instead of growing without end.
            val scale = min(size.width, 520.dp.toPx()) / ART_WIDTH
            val top = size.height - ART_HEIGHT * scale
            val stroke = Stroke(1.dp.toPx() / scale)
            onDrawBehind {
                for (piece in pieces) {
                    val center = Offset(piece.x * size.width / ART_WIDTH, top + piece.y * scale)
                    piece(piece.path, center - piece.shift * scale, scale) { drawPath(it, body) }
                }
                for (piece in pieces) {
                    val center = Offset(piece.x * size.width / ART_WIDTH, top + piece.y * scale)
                    piece(piece.path, center, scale) { drawPath(it, outline, style = stroke) }
                }
            }
        }
    )
}

private inline fun DrawScope.piece(path: Path, at: Offset, scale: Float, crossinline draw: DrawScope.(Path) -> Unit) =
    withTransform({
        translate(at.x, at.y)
        scale(scale, scale, Offset.Zero)
    }) { draw(path) }
