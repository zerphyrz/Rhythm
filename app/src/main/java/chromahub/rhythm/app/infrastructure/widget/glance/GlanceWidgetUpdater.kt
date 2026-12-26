/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.widget.glance

import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import chromahub.rhythm.app.shared.data.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import android.appwidget.AppWidgetManager
import androidx.core.net.toUri
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.compose
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import coil.request.ImageRequest
import coil.size.Size
import kotlinx.coroutines.withContext
import chromahub.rhythm.app.infrastructure.service.RhythmTileService
import androidx.core.content.edit

/**
 * Utility object for updating the Glance-based widget
 * 
 * This handles updating widget state when playback changes
 */
object GlanceWidgetUpdater {
    
    private const val COVER_WAIT_MS = 120L
    private const val FRAME_MS = 60L
    private const val SETTLE_MS = 300L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    
    /**
     * Update widget with current playback state
     */
    fun updateWidget(
        context: Context,
        song: Song?,
        isPlaying: Boolean,
        hasPrevious: Boolean = false,
        hasNext: Boolean = false,
        isFavorite: Boolean = false,
        isShuffleEnabled: Boolean = false,
        repeatMode: Int = 0
    ) {
        // Use the application context for every widget/state API so short-lived
        // contexts (e.g. the playback service) are never retained by Glance's
        // process-lifetime state cache.
        val appContext = context.applicationContext

        // Update SharedPreferences shared with the Glance widgets
        val prefs = appContext.getSharedPreferences("widget_prefs", Context.MODE_PRIVATE)
        prefs.edit {
            if (song != null) {
                putString(RhythmMusicWidget.KEY_SONG_ID, song.id)
                putString(RhythmMusicWidget.KEY_SONG_TITLE, song.title)
                putString(RhythmMusicWidget.KEY_ARTIST_NAME, song.artist)
                putString(RhythmMusicWidget.KEY_ALBUM_NAME, song.album)
                putString(RhythmMusicWidget.KEY_ARTWORK_URI, song.artworkUri?.toString())
            } else {
                putString(RhythmMusicWidget.KEY_SONG_ID, "")
                putString(RhythmMusicWidget.KEY_SONG_TITLE, "ZeroMix")
                putString(RhythmMusicWidget.KEY_ARTIST_NAME, "")
                putString(RhythmMusicWidget.KEY_ALBUM_NAME, "")
                remove(RhythmMusicWidget.KEY_ARTWORK_URI)
            }
            putBoolean(RhythmMusicWidget.KEY_IS_PLAYING, isPlaying)
            putBoolean(RhythmMusicWidget.KEY_HAS_PREVIOUS, hasPrevious)
            putBoolean(RhythmMusicWidget.KEY_HAS_NEXT, hasNext)
            putBoolean(RhythmMusicWidget.KEY_IS_FAVORITE, isFavorite)
            putBoolean("is_shuffle", isShuffleEnabled)
            putInt("repeat_mode", repeatMode)
        }
        
        playing.value = NowPlaying(appContext, song, isPlaying, hasPrevious, hasNext, isFavorite, isShuffleEnabled, repeatMode)
    }

    /** Changes only the play button. */
    fun setPlaying(context: Context, isPlaying: Boolean) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences("widget_prefs", Context.MODE_PRIVATE)
        val title = prefs.getString(RhythmMusicWidget.KEY_SONG_TITLE, null)
        if (title.isNullOrBlank() || title == "ZeroMix") return
        fun text(key: String) = prefs.getString(key, null).orEmpty()
        updateWidget(
            context = appContext,
            song = Song(
                id = text(RhythmMusicWidget.KEY_SONG_ID),
                title = title,
                artist = text(RhythmMusicWidget.KEY_ARTIST_NAME),
                album = text(RhythmMusicWidget.KEY_ALBUM_NAME),
                duration = 0L,
                uri = android.net.Uri.EMPTY,
                artworkUri = text(RhythmMusicWidget.KEY_ARTWORK_URI).ifEmpty { null }?.toUri()
            ),
            isPlaying = isPlaying,
            hasPrevious = prefs.getBoolean(RhythmMusicWidget.KEY_HAS_PREVIOUS, false),
            hasNext = prefs.getBoolean(RhythmMusicWidget.KEY_HAS_NEXT, false),
            isFavorite = prefs.getBoolean(RhythmMusicWidget.KEY_IS_FAVORITE, false),
            isShuffleEnabled = prefs.getBoolean("is_shuffle", false),
            repeatMode = prefs.getInt("repeat_mode", 0)
        )
    }

    private data class NowPlaying(
        val appContext: Context,
        val song: Song?,
        val isPlaying: Boolean,
        val hasPrevious: Boolean,
        val hasNext: Boolean,
        val isFavorite: Boolean,
        val isShuffleEnabled: Boolean,
        val repeatMode: Int
    )

    private val playing = MutableStateFlow<NowPlaying?>(null)

    private var shortcutsPlaying: Boolean? = null

    init {
        // Songs that come in while one is being drawn are skipped, except for the last.
        scope.launch {
            playing.filterNotNull().collect {
                drawMusicWidget(it.appContext)
                delay(FRAME_MS)
            }
        }
        // Everything that is slow waits until the user is done skipping.
        scope.launch {
            playing.filterNotNull().collectLatest {
                delay(SETTLE_MS)
                publish(it)
                if (shortcutsPlaying != it.isPlaying) {
                    shortcutsPlaying = it.isPlaying
                    withContext(Dispatchers.Default) { updateAppShortcuts(it.appContext, it.isPlaying) }
                }
            }
        }
    }

    private suspend fun drawMusicWidget(context: Context) {
        try {
            if (RhythmMusicWidget.ids(context).isEmpty()) return
            val data = RhythmMusicWidget.savedData(context)
            val uri = data.artworkUri?.toString()
            val loading = uri?.takeIf { data.showAlbumArt && RhythmMusicWidget.getCachedBitmap(it) == null }
                ?.let { scope.async { loadCover(context, it) } }
            // Give the cover a moment so that it changes together with the title, but never hold up the title.
            val ready = loading == null || withTimeoutOrNull(COVER_WAIT_MS) { loading.await(); true } == true
            suspend fun draw(data: WidgetData) = withContext(Dispatchers.Default) {
                RhythmMusicWidget.draw(context, data.copy(preloadedBitmap = uri?.let(RhythmMusicWidget::getCachedBitmap)))
            }
            draw(data)
            if (!ready) {
                val drawn = playing.value
                scope.launch {
                    loading?.await()
                    if (playing.value === drawn) draw(data)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("GlanceWidgetUpdater", "Could not draw the music widget", e)
        }
    }

    internal fun redrawMusicWidget(context: Context, result: android.content.BroadcastReceiver.PendingResult?) {
        val appContext = context.applicationContext
        scope.launch {
            try {
                drawMusicWidget(appContext)
            } finally {
                result?.finish()
            }
        }
    }

    /** Loads the covers of songs that may be next, so that they show at once. */
    fun preloadCovers(context: Context, uris: List<String>) {
        val appContext = context.applicationContext
        scope.launch {
            delay(SETTLE_MS)
            if (RhythmMusicWidget.ids(appContext).isEmpty()) return@launch
            for (uri in uris) if (RhythmMusicWidget.getCachedBitmap(uri) == null) loadCover(appContext, uri)
        }
    }

    private suspend fun loadCover(context: Context, uri: String) {
        try {
            val request = ImageRequest.Builder(context).data(uri).size(Size(360, 360)).allowHardware(false).build()
            val drawable = coil.Coil.imageLoader(context).execute(request).drawable
            (drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap?.let { RhythmMusicWidget.cacheBitmap(uri, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("GlanceWidgetUpdater", "No cover for the widget", e)
        }
    }

    /**
     * Draws the widgets here and now. Glance's own update goes through WorkManager, which the system may hold
     * back for a long time while the app is in the background.
     */
    private suspend fun draw(context: Context, vararg widgets: GlanceAppWidget) {
        val glance = GlanceAppWidgetManager(context)
        val manager = AppWidgetManager.getInstance(context)
        for (widget in widgets) {
            for (id in glance.getGlanceIds(widget.javaClass)) {
                try {
                    val appWidgetId = glance.getAppWidgetId(id)
                    val views = withContext(Dispatchers.Default) {
                        widget.compose(context, id, manager.getAppWidgetOptions(appWidgetId))
                    }
                    manager.updateAppWidget(appWidgetId, views)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    android.util.Log.e("GlanceWidgetUpdater", "Could not draw ${widget.javaClass.simpleName}", e)
                }
            }
        }
    }

    private suspend fun publish(now: NowPlaying) {
            val (appContext, song, isPlaying, hasPrevious, hasNext, isFavorite, isShuffleEnabled, repeatMode) = now
            try {
                val manager = GlanceAppWidgetManager(appContext)
                
                // Helper to update state for any music widget
                val updatePrefsHelper = { mutablePrefs: androidx.datastore.preferences.core.MutablePreferences ->
                    if (song != null) {
                        mutablePrefs[stringPreferencesKey(RhythmMusicWidget.KEY_SONG_ID)] = song.id
                        mutablePrefs[stringPreferencesKey(RhythmMusicWidget.KEY_SONG_TITLE)] = song.title
                        mutablePrefs[stringPreferencesKey(RhythmMusicWidget.KEY_ARTIST_NAME)] = song.artist
                        mutablePrefs[stringPreferencesKey(RhythmMusicWidget.KEY_ALBUM_NAME)] = song.album
                        song.artworkUri?.let {
                            mutablePrefs[stringPreferencesKey(RhythmMusicWidget.KEY_ARTWORK_URI)] = it.toString()
                        } ?: mutablePrefs.remove(stringPreferencesKey(RhythmMusicWidget.KEY_ARTWORK_URI))
                    } else {
                        mutablePrefs.remove(stringPreferencesKey(RhythmMusicWidget.KEY_SONG_ID))
                        mutablePrefs[stringPreferencesKey(RhythmMusicWidget.KEY_SONG_TITLE)] = "ZeroMix"
                        mutablePrefs[stringPreferencesKey(RhythmMusicWidget.KEY_ARTIST_NAME)] = ""
                        mutablePrefs[stringPreferencesKey(RhythmMusicWidget.KEY_ALBUM_NAME)] = ""
                        mutablePrefs.remove(stringPreferencesKey(RhythmMusicWidget.KEY_ARTWORK_URI))
                    }
                    mutablePrefs[booleanPreferencesKey(RhythmMusicWidget.KEY_IS_PLAYING)] = isPlaying
                    mutablePrefs[booleanPreferencesKey(RhythmMusicWidget.KEY_HAS_PREVIOUS)] = hasPrevious
                    mutablePrefs[booleanPreferencesKey(RhythmMusicWidget.KEY_HAS_NEXT)] = hasNext
                    mutablePrefs[booleanPreferencesKey(RhythmMusicWidget.KEY_IS_FAVORITE)] = isFavorite
                    mutablePrefs[booleanPreferencesKey("is_shuffle")] = isShuffleEnabled
                    mutablePrefs[intPreferencesKey("repeat_mode")] = repeatMode
                }

                try {
                    manager.getGlanceIds(RhythmCookieWidget::class.java).forEach { glanceId ->
                        updateAppWidgetState(appContext, glanceId) { prefs -> updatePrefsHelper(prefs) }
                    }
                } catch (_: Exception) {}
                
                // Update RhythmLyricsWidget as well
                val lyricGlanceIds = manager.getGlanceIds(RhythmLyricsWidget::class.java)
                lyricGlanceIds.forEach { glanceId ->
                    updateAppWidgetState(appContext, glanceId) { prefs ->
                        if (song != null) {
                            prefs[stringPreferencesKey(RhythmLyricsWidget.KEY_SONG_TITLE)] = song.title
                            prefs[stringPreferencesKey(RhythmLyricsWidget.KEY_ARTIST_NAME)] = song.artist
                            song.artworkUri?.let {
                                prefs[stringPreferencesKey(RhythmLyricsWidget.KEY_ARTWORK_URI)] = it.toString()
                            } ?: prefs.remove(stringPreferencesKey(RhythmLyricsWidget.KEY_ARTWORK_URI))
                        } else {
                            prefs[stringPreferencesKey(RhythmLyricsWidget.KEY_SONG_TITLE)] = "ZeroMix"
                            prefs[stringPreferencesKey(RhythmLyricsWidget.KEY_ARTIST_NAME)] = ""
                            prefs[stringPreferencesKey(RhythmLyricsWidget.KEY_LYRIC_LINES)] = ""
                            prefs[intPreferencesKey(RhythmLyricsWidget.KEY_ACTIVE_INDEX)] = -1
                            prefs.remove(stringPreferencesKey(RhythmLyricsWidget.KEY_ARTWORK_URI))
                        }
                        prefs[booleanPreferencesKey(RhythmLyricsWidget.KEY_IS_PLAYING)] = isPlaying
                    }
                }
                
                val cover = song?.artworkUri?.toString()?.takeIf { it.isNotBlank() && RhythmMusicWidget.getCachedBitmap(it) == null }
                if (cover != null && lyricGlanceIds.isNotEmpty()) loadCover(appContext, cover)
                draw(appContext, RhythmCookieWidget(), RhythmLyricsWidget())
                RhythmStatsWidget().updateAll(appContext)

                // Update Quick Settings Tile
try {
    android.service.quicksettings.TileService.requestListeningState(
        appContext,
        android.content.ComponentName(appContext, RhythmTileService::class.java)
    )
} catch (e: Exception) {
    android.util.Log.e("GlanceWidgetUpdater", "Error updating tile listening state", e)
}
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("GlanceWidgetUpdater", "Error updating widget", e)
            }
    }
    
    /**
     * Update widget to show "No song playing" state
     */
    fun updateWidgetEmpty(context: Context) {
        updateWidget(
            context = context,
            song = null,
            isPlaying = false,
            hasPrevious = false,
            hasNext = false
        )
    }
    
    /**
     * Force update all widgets
     */
    fun forceUpdateAll(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            drawMusicWidget(appContext)
            draw(appContext, RhythmCookieWidget(), RhythmLyricsWidget(), RhythmStatsWidget())
        }
    }

    /**
     * Update lyrics widget with dynamic lyric lines and active index
     */
    fun updateLyrics(
        context: Context,
        lyricTexts: List<String>,
        activeIndex: Int
    ) {
        val appContext = context.applicationContext
        scope.launch {
            try {
                val manager = GlanceAppWidgetManager(appContext)
                val glanceIds = manager.getGlanceIds(RhythmLyricsWidget::class.java)
                if (glanceIds.isEmpty()) return@launch
                
                val joined = lyricTexts.joinToString("##LINE##")
                glanceIds.forEach { glanceId ->
                    updateAppWidgetState(appContext, glanceId) { prefs ->
                        prefs[stringPreferencesKey(RhythmLyricsWidget.KEY_LYRIC_LINES)] = joined
                        prefs[intPreferencesKey(RhythmLyricsWidget.KEY_ACTIVE_INDEX)] = activeIndex
                    }
                }
                draw(appContext, RhythmLyricsWidget())
            } catch (e: Exception) {
                android.util.Log.e("GlanceWidgetUpdater", "Error updating lyrics widget", e)
            }
        }
    }

    /**
     * Update launcher app shortcuts dynamically
     */
    private fun updateAppShortcuts(context: Context, isPlaying: Boolean) {
        try {
            val shortcutManager = context.getSystemService(android.content.pm.ShortcutManager::class.java)
            if (shortcutManager != null) {
                val playPauseShortcut = android.content.pm.ShortcutInfo.Builder(context, "shortcut_play_pause")
                    .setShortLabel(if (isPlaying) "Pause" else "Play")
                    .setLongLabel(if (isPlaying) "Pause Music" else "Play Music")
                    .setIcon(android.graphics.drawable.Icon.createWithResource(context, if (isPlaying) chromahub.rhythm.app.R.drawable.ic_pause_shortcut else chromahub.rhythm.app.R.drawable.ic_play_shortcut))
                    .setIntent(Intent(context, chromahub.rhythm.app.activities.MainActivity::class.java).apply {
                        action = "chromahub.rhythm.app.action.SHORTCUT_PLAY_PAUSE"
                    })
                    .build()

                val nextShortcut = android.content.pm.ShortcutInfo.Builder(context, "shortcut_next")
                    .setShortLabel("Next")
                    .setLongLabel("Next Track")
                    .setIcon(android.graphics.drawable.Icon.createWithResource(context, chromahub.rhythm.app.R.drawable.ic_skip_next_shortcut))
                    .setIntent(Intent(context, chromahub.rhythm.app.activities.MainActivity::class.java).apply {
                        action = "chromahub.rhythm.app.action.SHORTCUT_SKIP_NEXT"
                    })
                    .build()

                val prevShortcut = android.content.pm.ShortcutInfo.Builder(context, "shortcut_previous")
                    .setShortLabel("Previous")
                    .setLongLabel("Previous Track")
                    .setIcon(android.graphics.drawable.Icon.createWithResource(context, chromahub.rhythm.app.R.drawable.ic_skip_previous_shortcut))
                    .setIntent(Intent(context, chromahub.rhythm.app.activities.MainActivity::class.java).apply {
                        action = "chromahub.rhythm.app.action.SHORTCUT_SKIP_PREVIOUS"
                    })
                    .build()

                val openPlayerShortcut = android.content.pm.ShortcutInfo.Builder(context, "shortcut_open_player")
                    .setShortLabel("Open Player")
                    .setLongLabel("Open Music Player")
                    .setIcon(android.graphics.drawable.Icon.createWithResource(context, chromahub.rhythm.app.R.drawable.rhythm_icon_small))
                    .setIntent(Intent(context, chromahub.rhythm.app.activities.MainActivity::class.java).apply {
                        action = Intent.ACTION_MAIN
                        putExtra("OPEN_PLAYER", true)
                    })
                    .build()

                shortcutManager.dynamicShortcuts = listOf(playPauseShortcut, nextShortcut, prevShortcut, openPlayerShortcut)
            }
        } catch (e: Exception) {
            android.util.Log.e("GlanceWidgetUpdater", "Error updating dynamic shortcuts", e)
        }
    }
}
