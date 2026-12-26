/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chromahub.rhythm.app.R
import chromahub.rhythm.app.shared.presentation.components.dialogs.CreatePlaylistDialog
import chromahub.rhythm.app.features.local.presentation.viewmodel.MusicViewModel
import chromahub.rhythm.app.features.local.presentation.viewmodel.MusicViewModel.SortOrder
import chromahub.rhythm.app.shared.data.model.Album
import chromahub.rhythm.app.util.ArtistSeparator
import chromahub.rhythm.app.shared.data.model.AlbumViewType
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.data.model.Artist
import chromahub.rhythm.app.shared.data.model.ArtistViewType
import chromahub.rhythm.app.shared.data.model.Playlist
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.shared.data.model.findAlbumForSong
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import chromahub.rhythm.app.util.windowScreenWidthDp
import chromahub.rhythm.app.ui.LocalMiniPlayerPadding
import chromahub.rhythm.app.util.M3ImageUtils

/** Songs gathered under one heading, opened from the home screen. */
enum class SongCollection(val titleRes: Int) {
    HISTORY(R.string.zm_history),
    FAVORITES(R.string.zm_favorites),
    MOST_PLAYED(R.string.zm_most_played),
    RECENTLY_ADDED(R.string.zm_recently_added)
}

/** Everything the library shows. */
data class ZeroMixLibrary(
    val songs: List<Song>,
    val albums: List<Album>,
    val artists: List<Artist>,
    val playlists: List<Playlist>,
    val recentlyPlayed: List<Song>,
    val currentSong: Song?,
    val isPlaying: Boolean,
    /** Cover art by lowercase artist name, for artists without a photo. */
    val artistCovers: Map<String, Uri> = emptyMap()
) {
    fun artistImage(artist: Artist): Uri? = artist.artworkUri ?: artistCovers[artist.name.lowercase()]
}

/** The cover of the newest song of every artist, also for the single names in "A & B". */
fun artistCovers(songs: List<Song>, delimiters: String, splitNames: Boolean): Map<String, Uri> = buildMap {
    for (song in songs.sortedByDescending { it.dateAdded }) {
        val cover = song.artworkUri ?: continue
        val names = ArtistSeparator.splitArtistNames(song.artist, delimiters, splitNames) + song.artist + song.albumArtist.orEmpty()
        for (name in names) putIfAbsent(name.lowercase(), cover)
    }
}

/** Where the library screens can lead. */
class ZeroMixNavigator(
    val openMenu: () -> Unit,
    val openSearch: () -> Unit,
    val openAlbum: (Album) -> Unit,
    val openArtist: (Artist) -> Unit,
    val openPlaylist: (Playlist) -> Unit,
    val openTagEditor: (Song) -> Unit,
    val openCollection: (SongCollection) -> Unit
)

@Composable
fun ZeroMixHome(
    tab: ZeroMixTab,
    onTabChange: (ZeroMixTab) -> Unit,
    library: ZeroMixLibrary,
    viewModel: MusicViewModel,
    appSettings: AppSettings,
    navigator: ZeroMixNavigator
) {
    var songMenu by remember { mutableStateOf<Song?>(null) }
    val savedTabs = rememberSaveableStateHolder()

    BackHandler(enabled = tab != ZeroMixTab.HOME) { onTabChange(ZeroMixTab.HOME) }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
    ) {
        Crossfade(targetState = tab, animationSpec = tween(180), label = "tab") { shown ->
            savedTabs.SaveableStateProvider(shown.name) {
                when (shown) {
                    ZeroMixTab.HOME -> HomeTab(library, viewModel, navigator, onTabChange) { songMenu = it }
                    ZeroMixTab.ALBUMS -> AlbumsTab(library, viewModel, appSettings, navigator)
                    ZeroMixTab.SONGS -> SongsTab(library, viewModel, appSettings, navigator) { songMenu = it }
                    ZeroMixTab.PLAYLISTS -> PlaylistsTab(library, viewModel, navigator)
                    ZeroMixTab.ARTISTS -> ArtistsTab(library, viewModel, appSettings, navigator)
                }
            }
        }
        StatusBarScrim()
    }

    songMenu?.let { SongMenu(it, library, viewModel, appSettings, navigator) { songMenu = null } }
}

/** Keeps the clock readable while content scrolls below it. */
@Composable
internal fun StatusBarScrim() {
    Box(
        Modifier
            .fillMaxWidth()
            .windowInsetsTopHeight(WindowInsets.statusBars)
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.7f))
    )
}

@Composable
internal fun listPadding(horizontal: Int = 0): PaddingValues = PaddingValues(
    start = horizontal.dp,
    end = horizontal.dp,
    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
    bottom = LocalMiniPlayerPadding.current.calculateBottomPadding() + 16.dp
)

@Composable
private fun HomeTab(
    library: ZeroMixLibrary,
    viewModel: MusicViewModel,
    navigator: ZeroMixNavigator,
    onTabChange: (ZeroMixTab) -> Unit,
    onSongMenu: (Song) -> Unit
) {
    val margin = contentMargin()
    val recentlyAdded = remember(library.songs) { library.songs.sortedByDescending { it.dateAdded }.take(20) }
    val playedAlbums = remember(library.recentlyPlayed, library.albums) {
        library.recentlyPlayed.take(60).mapNotNull { library.albums.findAlbumForSong(it) }.distinctBy { it.id }.take(20)
    }
    val playedArtists = remember(library.recentlyPlayed, library.artists) {
        library.recentlyPlayed.take(60).mapNotNull { library.artists.findArtistForSong(it) }.distinctBy { it.name }.take(20)
    }
    // Before anything has been played, offer something to start with.
    val albums = playedAlbums.ifEmpty {
        remember(library.albums) { library.albums.sortedByDescending { it.dateModified }.take(20) }
    }
    val artists = playedArtists.ifEmpty { library.artists.take(20) }
    val favoriteIds by viewModel.favoriteSongs.collectAsState()
    val favorites = remember(favoriteIds, library.songs) { library.songs.filter { it.id in favoriteIds } }

    val state = rememberLazyListState()
    ScrollToTopOnTap(ZeroMixTab.HOME, state)
    LazyColumn(Modifier.fillMaxSize(), state, contentPadding = listPadding()) {
        item(key = "search") {
            SearchBar(navigator.openMenu, navigator.openSearch, Modifier.padding(horizontal = margin))
        }
        item(key = "actions") {
            Row(
                Modifier.fillMaxWidth().padding(top = if (isWideScreen()) 24.dp else 14.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                QuickAction(R.string.zm_history, "history", Color(0xFF4285F4)) {
                    navigator.openCollection(SongCollection.HISTORY)
                }
                QuickAction(R.string.zm_favorites, "favorite", Color(0xFFE91E63)) {
                    navigator.openCollection(SongCollection.FAVORITES)
                }
                QuickAction(R.string.zm_most_played, "trending_up", Color(0xFF34A853)) {
                    navigator.openCollection(SongCollection.MOST_PLAYED)
                }
                QuickAction(R.string.zm_shuffle, "shuffle", Color(0xFFFBBC05)) { viewModel.playShuffled(library.songs) }
            }
        }
        if (library.songs.isEmpty()) {
            item(key = "empty") { NoSongs(viewModel) }
        }
        if (recentlyAdded.isNotEmpty()) {
            item(key = "added-title") {
                SectionTitle(R.string.zm_recently_added, top = if (isWideScreen()) 24.dp else 9.dp) { navigator.openCollection(SongCollection.RECENTLY_ADDED) }
            }
            item(key = "added") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = margin),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    itemsIndexed(recentlyAdded, key = { _, song -> song.id }) { index, song ->
                        SongCard(song) { viewModel.playQueue(recentlyAdded, enableShuffle = false, startIndex = index) }
                    }
                }
            }
        }
        if (albums.isNotEmpty()) {
            item(key = "albums-title") {
                SectionTitle(if (playedAlbums.isEmpty()) R.string.zm_new_albums else R.string.zm_recent_albums) {
                    onTabChange(ZeroMixTab.ALBUMS)
                }
            }
            item(key = "albums") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = margin),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(albums, key = { it.id }) { album ->
                        AlbumTile(
                            title = album.title,
                            artist = album.artist,
                            artwork = album.artworkUri,
                            onClick = { navigator.openAlbum(album) },
                            menu = albumMenu(album, viewModel, navigator),
                            modifier = Modifier.width(homeTile()),
                            onPlay = { viewModel.playAlbum(album) }
                        )
                    }
                }
            }
        }
        if (artists.isNotEmpty()) {
            item(key = "artists-title") {
                SectionTitle(if (playedArtists.isEmpty()) R.string.zm_discover_artists else R.string.zm_recent_artists) {
                    onTabChange(ZeroMixTab.ARTISTS)
                }
            }
            item(key = "artists") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = margin),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(artists, key = { it.id }) { artist ->
                        ArtistTile(
                            name = artist.name,
                            artwork = library.artistImage(artist),
                            onClick = { navigator.openArtist(artist) },
                            modifier = Modifier.width(homeTile())
                        )
                    }
                }
            }
        }
        if (favorites.isNotEmpty()) {
            item(key = "favorites-title") {
                SectionTitle(R.string.zm_favorites) { navigator.openCollection(SongCollection.FAVORITES) }
            }
            item(key = "favorites") {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = margin),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    itemsIndexed(favorites.take(20), key = { _, song -> song.id }) { index, song ->
                        SongTile(
                            song = song,
                            onClick = { viewModel.playQueue(favorites, enableShuffle = false, startIndex = index) },
                            onMenuClick = { onSongMenu(song) },
                            modifier = Modifier.width(if (isWideScreen()) 160.dp else 144.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun isWideScreen() = windowScreenWidthDp() >= 840

/** Two and a bit tiles fit on a phone; tablets show the larger size. */
@Composable
internal fun homeTile() = if (isWideScreen()) 178.dp else 163.dp

/** The artist whose name fills most of the song's artist field, so "A & B" finds "A & B" before "A". */
internal fun List<Artist>.findArtistForSong(song: Song): Artist? =
    firstOrNull { it.name.equals(song.artist, ignoreCase = true) }
        ?: filter { it.name.isNotBlank() && song.artist.contains(it.name, ignoreCase = true) }.maxByOrNull { it.name.length }

@Composable
private fun QuickAction(labelRes: Int, icon: String, color: Color, onClick: () -> Unit) {
    val neutral = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.025f)
    Column(
        Modifier.width(80.dp).clip(ArtShape).clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(color.copy(alpha = 0.1f).compositeOver(neutral)),
            contentAlignment = Alignment.Center
        ) {
            SymbolIcon(imageVector = MaterialSymbolIcon(icon), contentDescription = null, tint = color)
        }
        Text(
            text = stringResource(labelRes),
            modifier = Modifier.padding(top = 6.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun SectionTitle(titleRes: Int, top: Dp = 24.dp, bottom: Dp = 16.dp, showArrow: Boolean = true, onSeeAll: () -> Unit) {
    val margin = contentMargin()
    val title = stringResource(titleRes)
    Row(
        Modifier.fillMaxWidth().padding(start = margin, end = margin - 12.dp, top = top, bottom = bottom).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (showArrow) IconButton(onClick = onSeeAll) {
            SymbolIcon(
                imageVector = MaterialSymbolIcon("arrow_forward"),
                contentDescription = stringResource(R.string.zm_see_all, title),
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun SongCard(song: Song, onPlay: () -> Unit) {
    val colors = rememberArtworkColors(song.artworkUri)
    val wide = isWideScreen()
    Box(
        Modifier
            .size(width = if (wide) 296.dp else 242.dp, height = if (wide) 168.dp else 138.dp)
            .clip(ArtShape)
            .background(colors.background)
            .clickable(role = Role.Button, onClick = onPlay)
    ) {
        Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().aspectRatio(1f), contentAlignment = Alignment.Center) {
            M3ImageUtils.TrackImage(
                imageUrl = song.artworkUri,
                trackName = song.title,
                modifier = Modifier.fillMaxSize(),
                shape = RoundedCornerShape(0.dp),
                applyExpressiveShape = false
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(0f to colors.background, 0.75f to colors.background.copy(alpha = 0f))
                )
            )
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center
            ) {
                SymbolIcon(
                    imageVector = MaterialSymbolIcon("play_arrow").filled(),
                    contentDescription = stringResource(R.string.zm_play, song.title),
                    modifier = Modifier.size(22.dp),
                    tint = Color.White
                )
            }
        }
        Column(Modifier.align(Alignment.CenterStart).width(if (wide) 136.dp else 116.dp).padding(start = 16.dp)) {
            Text(song.title, color = colors.title, fontSize = 16.sp, lineHeight = 21.sp, maxLines = if (wide) 3 else 2, overflow = TextOverflow.Ellipsis)
            Text(song.artist, color = colors.body, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun NoSongs(viewModel: MusicViewModel) {
    // Nothing is known yet, so do not claim that there is no music.
    if (!viewModel.isLibraryLoaded.collectAsState().value) return
    val scanning by viewModel.isLibraryRefreshing.collectAsState()
    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        EmptyState(stringResource(R.string.zm_no_songs_title), stringResource(R.string.zm_no_songs_text)) {
            Icon(
                icon = MaterialSymbolIcon("library_music"),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                size = 72.dp
            )
        }
        Button(onClick = { viewModel.refreshLibrary() }, enabled = !scanning) {
            Text(stringResource(R.string.zm_scan_media))
        }
    }
}

internal fun albumMenu(album: Album, viewModel: MusicViewModel, navigator: ZeroMixNavigator): List<Pair<Int, () -> Unit>> = listOf(
    R.string.zm_play_now to { viewModel.playAlbum(album) },
    R.string.zm_shuffle to { viewModel.playAlbumShuffled(album) },
    // Queued back to front so that the album plays in order.
    R.string.zm_play_next to { album.songs.asReversed().forEach(viewModel::playNext) },
    R.string.zm_add_to_queue to { album.songs.forEach(viewModel::addSongToQueue) },
    R.string.zm_open to { navigator.openAlbum(album) }
)

private val songSorts = listOf(
    Triple(R.string.zm_sort_name, SortOrder.TITLE_ASC, SortOrder.TITLE_DESC),
    Triple(R.string.zm_sort_artist, SortOrder.ARTIST_ASC, SortOrder.ARTIST_DESC),
    Triple(R.string.zm_sort_album, SortOrder.ALBUM_ASC, SortOrder.ALBUM_DESC),
    Triple(R.string.zm_sort_year, SortOrder.YEAR_ASC, SortOrder.YEAR_DESC),
    Triple(R.string.zm_sort_date_added, SortOrder.DATE_ADDED_ASC, SortOrder.DATE_ADDED_DESC),
    Triple(R.string.zm_sort_date_modified, SortOrder.DATE_MODIFIED_ASC, SortOrder.DATE_MODIFIED_DESC)
)

@Composable
private fun SongsTab(
    library: ZeroMixLibrary,
    viewModel: MusicViewModel,
    appSettings: AppSettings,
    navigator: ZeroMixNavigator,
    onSongMenu: (Song) -> Unit
) {
    val margin = contentMargin()
    val order by viewModel.sortOrder.collectAsState()
    val keepShuffle by appSettings.keepShuffleOnSelection.collectAsState()
    val shuffled by viewModel.isShuffleEnabled.collectAsState()
    val songs = library.songs
    val state = rememberLazyListState()
    ScrollToTopOnTap(ZeroMixTab.SONGS, state)
    WithScrollHandle(state) {
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = listPadding()) {
            item(key = "search") {
                SearchBar(navigator.openMenu, navigator.openSearch, Modifier.padding(horizontal = margin))
            }
            if (songs.isEmpty()) {
                item(key = "empty") { NoSongs(viewModel) }
                return@LazyColumn
            }
            item(key = "header") {
                Row(
                    Modifier.fillMaxWidth().padding(start = margin - 8.dp, end = margin),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val current = songSorts.firstOrNull { it.second == order || it.third == order } ?: songSorts[1]
                    SortButton(
                        choices = songSorts.map { SortChoice(it, stringResource(it.first)) },
                        selected = current,
                        ascending = order.name.endsWith("ASC"),
                        onChange = { sort, ascending -> viewModel.setSortOrder(if (ascending) sort.second else sort.third) }
                    )
                    Box(Modifier.weight(1f))
                    IconButton(onClick = { viewModel.playShuffled(songs) }) {
                        SymbolIcon(
                            imageVector = MaterialSymbolIcon("shuffle"),
                            contentDescription = stringResource(R.string.zm_shuffle_all),
                            modifier = Modifier.size(22.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = pluralStringResource(R.plurals.zm_song_count, songs.size, songs.size),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            itemsIndexed(songs, key = { _, song -> song.id }, contentType = { _, _ -> "song" }) { index, song ->
                SongRow(
                    song = song,
                    isCurrent = song.id == library.currentSong?.id,
                    isPlaying = library.isPlaying,
                    onClick = {
                        val shuffle = keepShuffle && shuffled
                        viewModel.playQueue(songs, enableShuffle = shuffle, startIndex = index, pinStartIndex = shuffle)
                    },
                    onMenuClick = { onSongMenu(song) }
                )
            }
        }
    }
}

/** A stored sort is the choice's name, followed by "_DESC" when reversed. */
private enum class CollectionSort(val labelRes: Int) {
    NAME(R.string.zm_sort_name),
    ARTIST(R.string.zm_sort_artist),
    YEAR(R.string.zm_sort_year),
    SONGS(R.string.zm_sort_songs)
}

private fun parseSort(stored: String): Pair<CollectionSort, Boolean> {
    val ascending = !stored.endsWith("_DESC")
    val sort = CollectionSort.entries.firstOrNull { it.name == stored.removeSuffix("_DESC") } ?: CollectionSort.NAME
    return sort to ascending
}

@Composable
private fun CollectionHeader(
    sorts: List<CollectionSort>,
    stored: String,
    onStore: (String) -> Unit,
    isList: Boolean,
    onToggleList: () -> Unit,
    modifier: Modifier = Modifier,
    onShuffle: (() -> Unit)? = null
) {
    val (sort, ascending) = parseSort(stored)
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    // The offsets line the text and the last icon up with the margins; the touch areas reach past them.
    Row(modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        SortButton(
            modifier = Modifier.offset(x = (-8).dp),
            choices = sorts.map { SortChoice(it, stringResource(it.labelRes)) },
            selected = sort,
            ascending = ascending,
            onChange = { value, asc -> onStore(if (asc) value.name else "${value.name}_DESC") }
        )
        Box(Modifier.weight(1f))
        if (onShuffle != null) {
            IconButton(onClick = onShuffle, modifier = Modifier.offset(x = 12.dp)) {
                SymbolIcon(MaterialSymbolIcon("shuffle"), stringResource(R.string.zm_shuffle_all), Modifier.size(22.dp), tint = tint)
            }
        }
        IconButton(onClick = onToggleList, modifier = Modifier.offset(x = 12.dp)) {
            SymbolIcon(
                MaterialSymbolIcon(if (isList) "grid_view" else "format_list_bulleted"),
                stringResource(if (isList) R.string.zm_view_grid else R.string.zm_view_list),
                Modifier.size(22.dp),
                tint = tint
            )
        }
    }
}

private val gridCells = GridCells.Adaptive(150.dp)

@Composable
private fun AlbumsTab(library: ZeroMixLibrary, viewModel: MusicViewModel, appSettings: AppSettings, navigator: ZeroMixNavigator) {
    val stored by appSettings.uiPrefs.albumSort.collectAsState()
    val viewType by appSettings.albumViewType.collectAsState()
    val isList = viewType == AlbumViewType.LIST
    val albums = remember(library.albums, stored) {
        val (sort, ascending) = parseSort(stored)
        val byTitle = compareBy(String.CASE_INSENSITIVE_ORDER, Album::title)
        val order = when (sort) {
            CollectionSort.NAME -> byTitle
            CollectionSort.ARTIST -> compareBy(String.CASE_INSENSITIVE_ORDER, Album::artist).then(byTitle)
            CollectionSort.YEAR -> compareBy(Album::year).then(byTitle)
            CollectionSort.SONGS -> compareBy(Album::numberOfSongs).then(byTitle)
        }
        library.albums.sortedWith(if (ascending) order else order.reversed())
    }
    val margin = contentMargin()
    val header: @Composable (Modifier) -> Unit = { modifier ->
        CollectionHeader(
            sorts = CollectionSort.entries,
            stored = stored,
            onStore = appSettings.uiPrefs::setAlbumSort,
            isList = isList,
            onToggleList = { appSettings.setAlbumViewType(if (isList) AlbumViewType.GRID else AlbumViewType.LIST) },
            modifier = modifier,
            onShuffle = { viewModel.playShuffled(albums.flatMap { it.songs }) }
        )
    }
    CollectionLayout(
        tab = ZeroMixTab.ALBUMS,
        items = albums,
        key = { it.id },
        isList = isList,
        search = { SearchBar(navigator.openMenu, navigator.openSearch, it) },
        header = header,
        empty = { NoSongs(viewModel) },
        row = { album ->
            ItemRow(
                title = album.title,
                subtitle = "${album.artist}  •  " + pluralStringResource(R.plurals.zm_song_count, album.numberOfSongs, album.numberOfSongs),
                onClick = { navigator.openAlbum(album) },
                menu = albumMenu(album, viewModel, navigator)
            ) {
                M3ImageUtils.AlbumArt(album.artworkUri, album.title, Modifier.fillMaxSize(), ArtShape, applyExpressiveShape = false)
            }
        },
        tile = { album ->
            AlbumTile(
                title = album.title,
                artist = album.artist,
                artwork = album.artworkUri,
                onClick = { navigator.openAlbum(album) },
                menu = albumMenu(album, viewModel, navigator)
            )
        },
        margin = margin.value.toInt()
    )
}

@Composable
private fun ArtistsTab(library: ZeroMixLibrary, viewModel: MusicViewModel, appSettings: AppSettings, navigator: ZeroMixNavigator) {
    val stored by appSettings.uiPrefs.artistSort.collectAsState()
    val viewType by appSettings.artistViewType.collectAsState()
    val isList = viewType == ArtistViewType.LIST
    val artists = remember(library.artists, stored) {
        val (sort, ascending) = parseSort(stored)
        val byName = compareBy(String.CASE_INSENSITIVE_ORDER, Artist::name)
        val order = if (sort == CollectionSort.SONGS) compareBy(Artist::numberOfTracks).then(byName) else byName
        library.artists.sortedWith(if (ascending) order else order.reversed())
    }
    CollectionLayout(
        tab = ZeroMixTab.ARTISTS,
        items = artists,
        key = { it.id },
        isList = isList,
        search = { SearchBar(navigator.openMenu, navigator.openSearch, it) },
        header = { modifier ->
            CollectionHeader(
                sorts = listOf(CollectionSort.NAME, CollectionSort.SONGS),
                stored = stored,
                onStore = appSettings.uiPrefs::setArtistSort,
                isList = isList,
                onToggleList = { appSettings.setArtistViewType(if (isList) ArtistViewType.GRID else ArtistViewType.LIST) },
                modifier = modifier
            )
        },
        empty = { NoSongs(viewModel) },
        row = { artist ->
            ItemRow(
                title = artist.name,
                subtitle = pluralStringResource(R.plurals.zm_song_count, artist.numberOfTracks, artist.numberOfTracks),
                onClick = { navigator.openArtist(artist) }
            ) {
                M3ImageUtils.ArtistImage(
                    library.artistImage(artist),
                    artist.name,
                    Modifier.fillMaxSize(),
                    CircleShape,
                    applyExpressiveShape = false
                )
            }
        },
        tile = { artist ->
            ArtistTile(
                name = artist.name,
                artwork = library.artistImage(artist),
                onClick = { navigator.openArtist(artist) }
            )
        },
        margin = contentMargin().value.toInt()
    )
}

/** Search bar, sort header, then the items as rows or as a grid. */
@Composable
private fun <T> CollectionLayout(
    tab: ZeroMixTab,
    items: List<T>,
    key: (T) -> Any,
    isList: Boolean,
    search: @Composable (Modifier) -> Unit,
    header: @Composable (Modifier) -> Unit,
    empty: @Composable () -> Unit,
    row: @Composable (T) -> Unit,
    tile: @Composable (T) -> Unit,
    margin: Int
) {
    if (isList) {
        val state = rememberLazyListState()
        ScrollToTopOnTap(tab, state)
        WithScrollHandle(state) {
            LazyColumn(Modifier.fillMaxSize(), state, contentPadding = listPadding()) {
                item(key = "search") { search(Modifier.padding(horizontal = margin.dp)) }
                if (items.isEmpty()) {
                    item(key = "empty") { empty() }
                } else {
                    item(key = "header") { header(Modifier.padding(horizontal = margin.dp)) }
                    items(items, key = key, contentType = { "row" }) { row(it) }
                }
            }
        }
    } else {
        val fullWidth: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
        val state = rememberLazyGridState()
        ScrollToTopOnTap(tab, state)
        WithScrollHandle(state) {
            LazyVerticalGrid(
                columns = gridCells,
                state = state,
                modifier = Modifier.fillMaxSize(),
                contentPadding = listPadding(GRID_MARGIN),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item(key = "search", span = fullWidth) {
                    Column {
                        search(Modifier.padding(horizontal = (margin - GRID_MARGIN).dp))
                        if (items.isNotEmpty()) header(Modifier.padding(horizontal = (margin - GRID_MARGIN).dp))
                    }
                }
                if (items.isEmpty()) {
                    item(key = "empty", span = fullWidth) { empty() }
                } else {
                    items(items, key = key, contentType = { "tile" }) { tile(it) }
                }
            }
        }
    }
}

private const val GRID_MARGIN = 16

@Composable
private fun PlaylistsTab(library: ZeroMixLibrary, viewModel: MusicViewModel, navigator: ZeroMixNavigator) {
    val context = LocalContext.current
    // History, favorites and most played have their own place on the home screen.
    val playlists = remember(library.playlists) { library.playlists.filter { it.id !in Playlist.DEFAULT_PLAYLIST_IDS } }
    var addMenu by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Playlist?>(null) }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.importPlaylist(
                uri = uri,
                onResult = { result ->
                    val message = result.getOrElse { context.getString(R.string.backup_import_failed, it.message) }
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                }
            )
        }
    }

    val state = rememberLazyListState()
    ScrollToTopOnTap(ZeroMixTab.PLAYLISTS, state)
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = listPadding()) {
            item(key = "search") {
                SearchBar(navigator.openMenu, navigator.openSearch, Modifier.padding(horizontal = contentMargin()))
            }
            items(playlists, key = { it.id }) { playlist ->
                ItemRow(
                    title = playlist.name,
                    subtitle = pluralStringResource(R.plurals.zm_song_count, playlist.songs.size, playlist.songs.size),
                    onClick = { navigator.openPlaylist(playlist) },
                    menu = listOf(
                        R.string.zm_play_now to { viewModel.playPlaylist(playlist) },
                        R.string.zm_shuffle to { viewModel.playPlaylistShuffled(playlist) },
                        R.string.zm_open to { navigator.openPlaylist(playlist) },
                        R.string.zm_delete_playlist to { deleting = playlist }
                    )
                ) {
                    val artwork = playlist.artworkUri ?: playlist.songs.firstOrNull { it.artworkUri != null }?.artworkUri
                    if (artwork == null) {
                        IconTile("queue_music")
                    } else {
                        M3ImageUtils.PlaylistImage(artwork, playlist.name, Modifier.fillMaxSize(), ArtShape, applyExpressiveShape = false)
                    }
                }
            }
        }
        val bottom = LocalMiniPlayerPadding.current.calculateBottomPadding()
        if (playlists.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.zm_no_playlists_title),
                text = stringResource(R.string.zm_no_playlists_text),
                modifier = Modifier.align(Alignment.Center).padding(bottom = bottom / 2)
            ) { PlaylistPlusIcon() }
        }
        Box(Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = bottom + 24.dp)) {
            FloatingActionButton(
                onClick = { addMenu = true },
                shape = RoundedCornerShape(16.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
            ) {
                SymbolIcon(MaterialSymbolIcon("add"), stringResource(R.string.zm_add_playlist))
            }
            ActionMenu(
                addMenu,
                listOf(
                    R.string.zm_create_playlist to { creating = true },
                    R.string.zm_import_playlist to { importFile.launch(arrayOf("*/*")) }
                )
            ) { addMenu = false }
        }
    }

    if (creating) {
        CreatePlaylistDialog(
            onDismiss = { creating = false },
            onConfirm = { name ->
                viewModel.createPlaylist(name)
                creating = false
            }
        )
    }
    deleting?.let { playlist ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.zm_delete_playlist)) },
            text = { Text(stringResource(R.string.zm_delete_playlist_text, playlist.name)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deletePlaylist(playlist.id)
                    deleting = null
                }) { Text(stringResource(R.string.zm_delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.zm_cancel)) } }
        )
    }
}
