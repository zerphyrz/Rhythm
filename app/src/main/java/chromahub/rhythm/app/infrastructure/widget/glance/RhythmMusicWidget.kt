/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.widget.glance

import chromahub.rhythm.app.infrastructure.service.MediaPlaybackService
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import coil.request.ImageRequest
import coil.size.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import chromahub.rhythm.app.activities.MainActivity
import chromahub.rhythm.app.R
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.core.net.toUri

/** Shows the current song with its controls. */
class RhythmMusicWidget : GlanceAppWidget() {
    
    companion object {
        // Widget state keys
        const val KEY_SONG_ID = "song_id"
        const val KEY_SONG_TITLE = "song_title"
        const val KEY_ARTIST_NAME = "artist_name"
        const val KEY_ALBUM_NAME = "album_name"
        const val KEY_IS_PLAYING = "is_playing"
        const val KEY_ARTWORK_URI = "artwork_uri"
        const val KEY_HAS_PREVIOUS = "has_previous"
        const val KEY_HAS_NEXT = "has_next"
        const val KEY_IS_FAVORITE = "is_favorite"

        // LruCache for album art bitmaps
        private object AlbumArtCache {
            private const val CACHE_SIZE = 4 * 1024 * 1024 // 4 MiB
            private val cache = object : LruCache<String, Bitmap>(CACHE_SIZE) {
                override fun sizeOf(key: String, value: Bitmap) = value.byteCount
            }
            fun get(key: String): Bitmap? = cache.get(key)
            fun put(key: String, bitmap: Bitmap) { if (get(key) == null) cache.put(key, bitmap) }
            fun keyFor(data: ByteArray): String = data.contentHashCode().toString()
            fun clear() { cache.evictAll() }
        }

        fun cacheBitmap(uri: String, bitmap: Bitmap) {
            AlbumArtCache.put(uri, bitmap)
        }

        fun getCachedBitmap(uri: String): Bitmap? {
            return AlbumArtCache.get(uri)
        }

        /** Released on app onTrimMemory so background bitmap memory is freed. */
        fun clearArtCache() {
            AlbumArtCache.clear()
        }
    }
    
    // Use preferences-based state definition for reactive updates
    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition
    
    // Exact size mode for pixel-perfect responsive layouts
    override val sizeMode = SizeMode.Exact
    
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appSettings = try {
            chromahub.rhythm.app.shared.data.model.AppSettings.getInstance(context)
        } catch (e: Exception) {
            null
        }
        
        provideContent {
            // What is playing right now, or what was playing if the app was restarted since.
            val live by GlanceWidgetUpdater.songState.collectAsState()
            val currentPrefs = live ?: currentState<Preferences>()
            val artworkUriString = currentPrefs[stringPreferencesKey(KEY_ARTWORK_URI)]
            
            // Resolve bitmap instantly from cache or asynchronously load it
            var bitmap by remember(artworkUriString) {
                mutableStateOf<Bitmap?>(artworkUriString?.let { getCachedBitmap(it) })
            }
            
            if (bitmap == null && !artworkUriString.isNullOrBlank()) {
                val glanceContext = LocalContext.current
                LaunchedEffect(artworkUriString) {
                    try {
                        val loaded = withContext(Dispatchers.IO) {
                            val imageLoader = coil.Coil.imageLoader(glanceContext)
                            val request = ImageRequest.Builder(glanceContext)
                                .data(artworkUriString)
                                .size(Size(512, 512))
                                .build()
                            val result = imageLoader.execute(request)
                            val loadedBmp = (result.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap
                            if (loadedBmp != null) {
                                cacheBitmap(artworkUriString, loadedBmp)
                            }
                            loadedBmp
                        }
                        if (loaded != null) {
                            bitmap = loaded
                        }
                    } catch (e: Exception) {
                        android.util.Log.e("RhythmMusicWidget", "Error fetching bitmap in content", e)
                    }
                }
            }
            
            val widgetData = try {
                getWidgetData(currentPrefs, appSettings).copy(preloadedBitmap = bitmap)
            } catch (e: Exception) {
                android.util.Log.e("RhythmMusicWidget", "Widget data error, using fallback", e)
                WidgetData(
                    songTitle = "ZeroMix",
                    artistName = "",
                    albumName = "",
                    isPlaying = false,
                    artworkUri = null,
                    hasPrevious = false,
                    hasNext = false,
                    isFavorite = false,
                    preloadedBitmap = null
                )
            }
            val currentSize = LocalSize.current
            GlanceTheme {
                WidgetUi(widgetData, currentSize)
            }
        }
    }
    
    /**
     * The cover with the title, artist and buttons centered below it. Low widgets put the cover on the
     * left, and the lowest ones show a single row.
     */
    @Composable
    private fun WidgetUi(data: WidgetData, size: DpSize) {
        val style = widgetStyle(data.widgetTheme)
        val fontScale = LocalContext.current.resources.configuration.fontScale
        val layout = widgetLayout(size.width.value, size.height.value, fontScale, data.showAlbumArt, data.showArtist || data.showAlbum)
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(data.cornerRadius.dp)
                .background(style.background)
                .clickable(actionStartActivity<MainActivity>()),
            contentAlignment = Alignment.Center
        ) {
            when (layout.kind) {
                WidgetLayout.Kind.TALL -> Column(
                    modifier = GlanceModifier.fillMaxSize().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (layout.cover > 0) {
                        Cover(data, style, layout.cover.dp)
                        Spacer(GlanceModifier.height(10.dp))
                    }
                    SongText(data, style, layout)
                    if (layout.titleLines > 0) Spacer(GlanceModifier.height(10.dp))
                    Controls(data, style, size.width.value - 24)
                }

                WidgetLayout.Kind.WIDE -> Row(
                    modifier = GlanceModifier.fillMaxSize().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (layout.cover > 0) {
                        Cover(data, style, layout.cover.dp)
                        Spacer(GlanceModifier.width(14.dp))
                    }
                    Column(
                        modifier = GlanceModifier.defaultWeight(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        SongText(data, style, layout)
                        Spacer(GlanceModifier.height(6.dp))
                        Controls(data, style, size.width.value - 38 - layout.cover)
                    }
                }

                WidgetLayout.Kind.ROW -> Row(
                    modifier = GlanceModifier.fillMaxSize().padding(horizontal = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (layout.cover > 0) Cover(data, style, layout.cover.dp)
                    if (layout.titleLines > 0) {
                        Column(GlanceModifier.defaultWeight().padding(horizontal = 10.dp)) {
                            SongText(data, style, layout, TextAlign.Start)
                        }
                    }
                    Controls(data, style, layout.controls.toFloat(), gap = 0)
                }
            }
        }
    }

    @Composable
    private fun Cover(data: WidgetData, style: WidgetStyle, size: Dp) {
        val bitmap = data.preloadedBitmap
        if (bitmap != null) {
            Image(
                provider = ImageProvider(bitmap),
                contentDescription = LocalContext.current.getString(R.string.settings_shapes_album_art),
                modifier = GlanceModifier.size(size).cornerRadius(4.dp),
                contentScale = ContentScale.Crop
            )
        } else {
            Image(
                provider = ImageProvider(R.drawable.ic_notification),
                contentDescription = LocalContext.current.getString(R.string.rhythmmusicwidget_album_art_placeholder),
                modifier = GlanceModifier.size(size),
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(style.title)
            )
        }
    }

    @Composable
    private fun SongText(data: WidgetData, style: WidgetStyle, layout: WidgetLayout, align: TextAlign = TextAlign.Center) {
        if (layout.titleLines > 0) {
            Text(
                text = data.songTitle,
                modifier = GlanceModifier.fillMaxWidth(),
                style = TextStyle(style.title, fontSize = TITLE_SP.sp, fontWeight = FontWeight.Bold, textAlign = align),
                maxLines = layout.titleLines
            )
        }
        val details = listOfNotNull(
            data.artistName.takeIf { data.showArtist && it.isNotBlank() },
            data.albumName.takeIf { data.showAlbum && it.isNotBlank() }
        ).joinToString(" • ")
        if (layout.showDetails && details.isNotEmpty()) {
            Text(
                text = details,
                modifier = GlanceModifier.fillMaxWidth(),
                style = TextStyle(style.body, fontSize = DETAILS_SP.sp, fontWeight = FontWeight.Bold, textAlign = align),
                maxLines = 1
            )
        }
    }

    /** As many buttons as fit in [width], play first. */
    @Composable
    private fun Controls(data: WidgetData, style: WidgetStyle, width: Float, gap: Int = 20) {
        val all = width >= BUTTON_DP * 3
        val favorite = data.showFavoriteButton && width >= BUTTON_DP * 4
        val count = if (favorite) 4 else 3
        val space = ((width - BUTTON_DP * count) / (count - 1)).coerceIn(0f, gap.toFloat()).dp
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (all) {
                WidgetButton(
                    icon = R.drawable.ic_widget_previous,
                    label = R.string.animatedplaybackcontrols_previous,
                    tint = style.title,
                    onClick = playerAction(LocalContext.current, MediaPlaybackService.ACTION_SKIP_PREVIOUS)
                )
                Spacer(GlanceModifier.width(space))
            }
            Box(
                GlanceModifier.size(BUTTON_DP.dp).clickable(playerAction(LocalContext.current, MediaPlaybackService.ACTION_PLAY_PAUSE)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_disc),
                    contentDescription = null,
                    modifier = GlanceModifier.size(38.dp),
                    colorFilter = ColorFilter.tint(style.title)
                )
                Image(
                    provider = ImageProvider(if (data.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play),
                    contentDescription = LocalContext.current.getString(if (data.isPlaying) R.string.action_pause else R.string.zm_play_now),
                    modifier = GlanceModifier.size(22.dp),
                    colorFilter = ColorFilter.tint(style.onTitle)
                )
            }
            if (all) {
                Spacer(GlanceModifier.width(space))
                WidgetButton(
                    icon = R.drawable.ic_widget_next,
                    label = R.string.onboarding_next,
                    tint = style.title,
                    onClick = playerAction(LocalContext.current, MediaPlaybackService.ACTION_SKIP_NEXT)
                )
            }
            if (favorite) {
                Spacer(GlanceModifier.width(space))
                WidgetButton(
                    icon = if (data.isFavorite) R.drawable.ic_favorite_filled else R.drawable.ic_favorite_border,
                    label = R.string.player_chip_favorite,
                    tint = style.title,
                    onClick = playerAction(LocalContext.current, MediaPlaybackService.ACTION_TOGGLE_FAVORITE)
                )
            }
        }
    }

    @Composable
    private fun WidgetButton(icon: Int, label: Int, tint: ColorProvider, onClick: Action) {
        Box(GlanceModifier.size(BUTTON_DP.dp).clickable(onClick), contentAlignment = Alignment.Center) {
            Image(
                provider = ImageProvider(icon),
                contentDescription = LocalContext.current.getString(label),
                modifier = GlanceModifier.size(24.dp),
                colorFilter = ColorFilter.tint(tint)
            )
        }
    }

    private class WidgetStyle(val background: ColorProvider, val title: ColorProvider, val body: ColorProvider, val onTitle: ColorProvider)

    @Composable
    private fun widgetStyle(theme: Int): WidgetStyle {
        fun fixed(background: Long, title: Long, body: Long, onTitle: Long) = WidgetStyle(
            ColorProvider(Color(background)), ColorProvider(Color(title)), ColorProvider(Color(body)), ColorProvider(Color(onTitle))
        )
        return when (theme) {
            0 -> WidgetStyle(
                background = GlanceTheme.colors.widgetBackground,
                title = GlanceTheme.colors.onSurface,
                body = GlanceTheme.colors.onSurfaceVariant,
                onTitle = GlanceTheme.colors.inverseOnSurface
            )
            1 -> fixed(0xFF131215, 0xFFE6E1E5, 0xFFCAC4D0, 0xFF131215)
            2 -> fixed(0xD9131215, 0xFFE6E1E5, 0xFFCAC4D0, 0xFF131215)
            3 -> fixed(0xFF2D235C, 0xFFFFFFFF, 0xFFE8DEF8, 0xFF2D235C)
            else -> fixed(0xFF000000, 0xFFFFFFFF, 0xFFC8C8C8, 0xFF000000)
        }
    }
    
    private fun getWidgetData(prefs: Preferences, appSettings: chromahub.rhythm.app.shared.data.model.AppSettings?): WidgetData {
        return try {
            WidgetData(
                songTitle = prefs[stringPreferencesKey(KEY_SONG_TITLE)] ?: "ZeroMix",
                artistName = prefs[stringPreferencesKey(KEY_ARTIST_NAME)] ?: "",
                albumName = prefs[stringPreferencesKey(KEY_ALBUM_NAME)] ?: "",
                isPlaying = prefs[booleanPreferencesKey(KEY_IS_PLAYING)] ?: false,
                artworkUri = prefs[stringPreferencesKey(KEY_ARTWORK_URI)]?.takeIf { it.isNotBlank() }?.let { 
                    try { 
                        (it).toUri() 
                    } catch (e: Exception) { 
                        null 
                    } 
                },
                hasPrevious = prefs[booleanPreferencesKey(KEY_HAS_PREVIOUS)] ?: false,
                hasNext = prefs[booleanPreferencesKey(KEY_HAS_NEXT)] ?: false,
                isFavorite = prefs[booleanPreferencesKey(KEY_IS_FAVORITE)] ?: false,
                showAlbumArt = appSettings?.widgetShowAlbumArt?.value ?: true,
                showArtist = appSettings?.widgetShowArtist?.value ?: true,
                showAlbum = appSettings?.widgetShowAlbum?.value ?: false,
                showFavoriteButton = appSettings?.widgetShowFavoriteButton?.value ?: false,
                cornerRadius = appSettings?.widgetCornerRadius?.value ?: 28,
                widgetTheme = appSettings?.widgetTheme?.value ?: WIDGET_THEME_BLACK
            )
        } catch (e: Exception) {
            android.util.Log.e("RhythmMusicWidget", "Error getting widget data", e)
            // Return default data if anything fails
            WidgetData(
                songTitle = "ZeroMix",
                artistName = "",
                albumName = "",
                isPlaying = false,
                artworkUri = null,
                hasPrevious = false,
                hasNext = false,
                isFavorite = false,
                widgetTheme = WIDGET_THEME_BLACK
            )
        }
    }
}

/**
 * Widget data class with M3 Expressive properties
 */
data class WidgetData(
    val songTitle: String,
    val artistName: String,
    val albumName: String,
    val isPlaying: Boolean,
    val artworkUri: android.net.Uri?,
    val hasPrevious: Boolean,
    val hasNext: Boolean,
    val isFavorite: Boolean = false,
    val showAlbumArt: Boolean = true,
    val showArtist: Boolean = true,
    val showAlbum: Boolean = false,
    val showFavoriteButton: Boolean = true,
    val cornerRadius: Int = 28,
    val widgetTheme: Int = 0,
    val preloadedBitmap: Bitmap? = null,
    val isShuffle: Boolean = false,
    val repeatMode: Int = 0,
    val cookieBottomLeft: Int = 0,
    val cookieBottomRight: Int = 0
)
