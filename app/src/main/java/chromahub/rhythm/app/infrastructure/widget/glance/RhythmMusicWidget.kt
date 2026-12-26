/*
 * SPDX-FileCopyrightText: 2024-2026 Anjishnu Nandi <https://github.com/cromaguy>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.widget.glance

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import android.util.LruCache
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import chromahub.rhythm.app.R
import chromahub.rhythm.app.activities.MainActivity
import chromahub.rhythm.app.infrastructure.service.MediaPlaybackService
import chromahub.rhythm.app.shared.data.model.AppSettings
import kotlin.math.max
import kotlin.math.min

/**
 * The music widget. It uses plain [RemoteViews] with fixed layouts, so that a launcher only has to change the
 * texts and pictures of the views it already shows, however fast the songs change.
 */
object RhythmMusicWidget {
    const val KEY_SONG_ID = "song_id"
    const val KEY_SONG_TITLE = "song_title"
    const val KEY_ARTIST_NAME = "artist_name"
    const val KEY_ALBUM_NAME = "album_name"
    const val KEY_IS_PLAYING = "is_playing"
    const val KEY_ARTWORK_URI = "artwork_uri"
    const val KEY_HAS_PREVIOUS = "has_previous"
    const val KEY_HAS_NEXT = "has_next"
    const val KEY_IS_FAVORITE = "is_favorite"

    private const val MAX_COVER_PX = 360

    private val covers = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun cacheBitmap(uri: String, bitmap: Bitmap) {
        covers.put(uri, bitmap)
    }

    fun getCachedBitmap(uri: String): Bitmap? = covers.get(uri)

    /** Released on app onTrimMemory so background bitmap memory is freed. */
    fun clearArtCache() = covers.evictAll()

    fun ids(context: Context): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, RhythmWidgetReceiver::class.java))

    fun draw(context: Context, data: WidgetData, ids: IntArray = ids(context)) {
        val manager = AppWidgetManager.getInstance(context)
        for (id in ids) {
            val options = manager.getAppWidgetOptions(id)
            fun size(key: String, fallback: Int) = options.getInt(key).takeIf { it > 0 }?.toFloat() ?: fallback.toFloat()
            val portrait = layout(
                context, data,
                size(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 254), size(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 250)
            )
            val landscape = layout(
                context, data,
                size(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 254), size(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 250)
            )
            val views = views(context, data, portrait)
            manager.updateAppWidget(id, if (landscape == portrait) views else RemoteViews(views(context, data, landscape), views))
        }
    }

    /** A layout with the width that is left for the buttons. */
    private data class Placed(val layout: WidgetLayout, val controls: Float)

    private fun layout(context: Context, data: WidgetData, width: Float, height: Float): Placed {
        val fontScale = context.resources.configuration.fontScale
        val layout = widgetLayout(width, height, fontScale, data.showAlbumArt, data.showArtist || data.showAlbum)
        val controls = when (layout.kind) {
            WidgetLayout.Kind.TALL -> width - 24
            WidgetLayout.Kind.WIDE -> width - 24 - if (layout.cover > 0) layout.cover + 14 else 0
            WidgetLayout.Kind.ROW -> layout.controls.toFloat()
        }
        return Placed(layout, controls)
    }

    private fun views(context: Context, data: WidgetData, placed: Placed): RemoteViews {
        val (layout, width) = placed
        val style = style(data.widgetTheme)
        val views = RemoteViews(
            context.packageName,
            when (layout.kind) {
                WidgetLayout.Kind.TALL -> R.layout.widget_music_tall
                WidgetLayout.Kind.WIDE -> R.layout.widget_music_wide
                WidgetLayout.Kind.ROW -> R.layout.widget_music_row
            }
        )
        fun color(id: Int, method: String, color: Paintable) = when {
            color.resource == 0 -> views.setInt(id, method, color.value)
            // The launcher looks the colour up itself, so it follows dark mode without an update.
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> views.setColor(id, method, color.resource)
            else -> views.setInt(id, method, ContextCompat.getColor(context, color.resource))
        }
        fun show(id: Int, visible: Boolean) = views.setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)

        color(android.R.id.background, "setBackgroundColor", style.background)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            views.setViewOutlinePreferredRadius(android.R.id.background, data.cornerRadius.toFloat(), TypedValue.COMPLEX_UNIT_DIP)
        }

        show(R.id.widget_cover, layout.cover > 0)
        if (layout.cover > 0) views.setImageViewBitmap(R.id.widget_cover, cover(context, data, layout.cover, style))

        val details = listOfNotNull(
            data.artistName.takeIf { data.showArtist && it.isNotBlank() },
            data.albumName.takeIf { data.showAlbum && it.isNotBlank() }
        ).joinToString(" • ")
        show(R.id.widget_title, layout.titleLines > 0)
        views.setTextViewText(R.id.widget_title, data.songTitle)
        views.setInt(R.id.widget_title, "setMaxLines", max(1, layout.titleLines))
        color(R.id.widget_title, "setTextColor", style.title)
        show(R.id.widget_details, layout.showDetails && details.isNotEmpty())
        views.setTextViewText(R.id.widget_details, details)
        color(R.id.widget_details, "setTextColor", style.details)

        val skip = width >= BUTTON_DP * 3
        val favorite = data.showFavoriteButton && width >= BUTTON_DP * 4
        val count = if (favorite) 4 else 3
        val density = context.resources.displayMetrics.density
        val gap = (((width - BUTTON_DP * count) / (count - 1)).coerceIn(0f, 20f) * density).toInt()
        show(R.id.widget_previous, skip)
        show(R.id.widget_next, skip)
        show(R.id.widget_favorite, favorite)
        views.setViewPadding(R.id.widget_previous, 0, 0, gap, 0)
        views.setViewPadding(R.id.widget_next, gap, 0, 0, 0)
        views.setViewPadding(R.id.widget_favorite, gap, 0, 0, 0)
        views.setImageViewResource(R.id.widget_play_icon, if (data.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play)
        views.setContentDescription(R.id.widget_play_icon, context.getString(if (data.isPlaying) R.string.action_pause else R.string.zm_play_now))
        views.setImageViewResource(R.id.widget_favorite_icon, if (data.isFavorite) R.drawable.ic_favorite_filled else R.drawable.ic_favorite_border)
        for (icon in intArrayOf(R.id.widget_previous_icon, R.id.widget_play_disc, R.id.widget_next_icon, R.id.widget_favorite_icon)) {
            color(icon, "setColorFilter", style.title)
        }
        color(R.id.widget_play_icon, "setColorFilter", style.background.opaque())

        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        fun onClick(id: Int, action: String) = views.setOnClickPendingIntent(
            id,
            PendingIntent.getBroadcast(
                context, 0, playerIntent(context, action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        )
        views.setOnClickPendingIntent(android.R.id.background, open)
        onClick(R.id.widget_previous, MediaPlaybackService.ACTION_SKIP_PREVIOUS)
        onClick(R.id.widget_play, MediaPlaybackService.ACTION_PLAY_PAUSE)
        onClick(R.id.widget_next, MediaPlaybackService.ACTION_SKIP_NEXT)
        onClick(R.id.widget_favorite, MediaPlaybackService.ACTION_TOGGLE_FAVORITE)
        return views
    }

    /** The cover as a rounded square whose density makes it exactly [size] dp large in the launcher. */
    private fun cover(context: Context, data: WidgetData, size: Int, style: Style): Bitmap {
        val pixels = min((size * context.resources.displayMetrics.density).toInt(), MAX_COVER_PX)
        val result = createBitmap(pixels, pixels)
        val canvas = Canvas(result)
        val source = data.preloadedBitmap
        if (source != null) {
            val scale = pixels / min(source.width, source.height).toFloat()
            val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            shader.setLocalMatrix(Matrix().apply {
                setScale(scale, scale)
                postTranslate((pixels - source.width * scale) / 2, (pixels - source.height * scale) / 2)
            })
            val radius = 4f * pixels / size
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
            canvas.drawRoundRect(0f, 0f, pixels.toFloat(), pixels.toFloat(), radius, radius, paint)
        } else {
            val icon = ContextCompat.getDrawable(context, R.drawable.ic_notification)?.mutate()
            icon?.setTint(if (style.title.resource != 0) ContextCompat.getColor(context, style.title.resource) else style.title.value)
            icon?.toBitmap(pixels / 2, pixels / 2)?.let { canvas.drawBitmap(it, pixels / 4f, pixels / 4f, null) }
        }
        result.density = 160 * pixels / size
        return result
    }

    /** A fixed colour, or a colour resource. */
    private class Paintable(val value: Int = 0, val resource: Int = 0) {
        fun opaque() = Paintable(value or 0xFF000000.toInt(), resource)
    }

    private class Style(val background: Paintable, val title: Paintable, val details: Paintable)

    private fun style(theme: Int): Style {
        fun fixed(background: Long, title: Long, details: Long) =
            Style(Paintable(background.toInt()), Paintable(title.toInt()), Paintable(details.toInt()))
        return when (theme) {
            0 -> Style(
                Paintable(resource = R.color.widget_music_background),
                Paintable(resource = R.color.widget_music_title),
                Paintable(resource = R.color.widget_music_details)
            )
            1 -> fixed(0xFF131215, 0xFFE6E1E5, 0xFFCAC4D0)
            2 -> fixed(0xD9131215, 0xFFE6E1E5, 0xFFCAC4D0)
            3 -> fixed(0xFF2D235C, 0xFFFFFFFF, 0xFFE8DEF8)
            else -> fixed(0xFF000000, 0xFFFFFFFF, 0xFFC8C8C8)
        }
    }

    /** What the widget shows for the song that was saved last, without its cover. */
    fun savedData(context: Context): WidgetData {
        val prefs = context.getSharedPreferences("widget_prefs", Context.MODE_PRIVATE)
        val settings = AppSettings.getInstance(context)
        return WidgetData(
            songTitle = prefs.getString(KEY_SONG_TITLE, null) ?: "ZeroMix",
            artistName = prefs.getString(KEY_ARTIST_NAME, null).orEmpty(),
            albumName = prefs.getString(KEY_ALBUM_NAME, null).orEmpty(),
            isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false),
            artworkUri = prefs.getString(KEY_ARTWORK_URI, null)?.takeIf { it.isNotBlank() }?.let(android.net.Uri::parse),
            hasPrevious = prefs.getBoolean(KEY_HAS_PREVIOUS, false),
            hasNext = prefs.getBoolean(KEY_HAS_NEXT, false),
            isFavorite = prefs.getBoolean(KEY_IS_FAVORITE, false),
            showAlbumArt = settings.widgetShowAlbumArt.value,
            showArtist = settings.widgetShowArtist.value,
            showAlbum = settings.widgetShowAlbum.value,
            showFavoriteButton = settings.widgetShowFavoriteButton.value,
            cornerRadius = settings.widgetCornerRadius.value,
            widgetTheme = settings.widgetTheme.value
        )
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
