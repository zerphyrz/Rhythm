/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.util.LruCache
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import chromahub.rhythm.app.shared.data.model.AppSettings
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

object ZeroMixDimens {
    val MiniPlayerHeight = 64.dp
    val BottomBarHeight = 80.dp
    val ArtCorner = 8.dp
}

object ZeroMixDefaults {
    const val ACCENT = 0xFFFF1744.toInt()
    const val HIGHLIGHT = 0xFF00BCD4.toInt()
    const val HIGHLIGHT_ALPHA = 0.08f

    /** Value of the "color source" setting that selects [zeroMixColorScheme]. */
    const val COLOR_SOURCE = "ACCENT"

    val PALETTE = listOf(
        0xFFFF1744, 0xFFF50057, 0xFFD500F9, 0xFF651FFF, 0xFF3D5AFE, 0xFF2979FF,
        0xFF00B0FF, 0xFF00BCD4, 0xFF1DE9B6, 0xFF00E676, 0xFF76FF03, 0xFFC6FF00,
        0xFFFFEA00, 0xFFFFC400, 0xFFFF9100, 0xFFFF3D00, 0xFF8D6E63, 0xFF90A4AE
    ).map { it.toInt() }
}

/** Neutral greys with a single accent color. */
fun zeroMixColorScheme(accent: Color, dark: Boolean, extraDark: Boolean): ColorScheme {
    val onAccent = if (accent.luminance() > 0.45f) Color.Black else Color.White
    return if (dark) {
        val background = if (extraDark) Color.Black else Color(0xFF121212)
        val card = if (extraDark) Color(0xFF161616) else Color(0xFF1E1E1E)
        val tint = accent.copy(alpha = 0.24f).compositeOver(card)
        darkColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = tint,
            onPrimaryContainer = accent.lighten(0.35f),
            secondary = accent,
            onSecondary = onAccent,
            secondaryContainer = tint,
            onSecondaryContainer = accent,
            tertiary = accent.lighten(0.25f),
            onTertiary = Color.Black,
            tertiaryContainer = tint,
            onTertiaryContainer = accent.lighten(0.45f),
            background = background,
            onBackground = Color.White,
            surface = background,
            onSurface = Color.White,
            surfaceVariant = Color(0xFF242424),
            onSurfaceVariant = Color(0xFF9E9E9E),
            surfaceTint = accent,
            surfaceDim = background,
            surfaceBright = Color(0xFF303030),
            surfaceContainerLowest = background,
            surfaceContainerLow = if (extraDark) Color(0xFF0E0E0E) else Color(0xFF181818),
            surfaceContainer = card,
            surfaceContainerHigh = Color(0xFF242424),
            surfaceContainerHighest = Color(0xFF2E2E2E),
            outline = Color(0xFF6B6B6B),
            outlineVariant = Color(0xFF2A2A2A),
            inverseSurface = Color(0xFFEDEDED),
            inverseOnSurface = Color(0xFF161616),
            inversePrimary = accent
        )
    } else {
        val tint = accent.copy(alpha = 0.14f).compositeOver(Color.White)
        lightColorScheme(
            primary = accent,
            onPrimary = onAccent,
            primaryContainer = tint,
            onPrimaryContainer = accent.darken(0.35f),
            secondary = accent,
            onSecondary = onAccent,
            secondaryContainer = tint,
            onSecondaryContainer = accent,
            tertiary = accent.darken(0.25f),
            onTertiary = Color.White,
            tertiaryContainer = tint,
            onTertiaryContainer = accent.darken(0.45f),
            background = Color.White,
            onBackground = Color(0xFF161616),
            surface = Color.White,
            onSurface = Color(0xFF161616),
            surfaceVariant = Color(0xFFECECEC),
            onSurfaceVariant = Color(0xFF6B6B6B),
            surfaceTint = accent,
            surfaceDim = Color(0xFFE0E0E0),
            surfaceBright = Color.White,
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = Color(0xFFF8F8F8),
            surfaceContainer = Color(0xFFF2F2F2),
            surfaceContainerHigh = Color(0xFFEBEBEB),
            surfaceContainerHighest = Color(0xFFE3E3E3),
            outline = Color(0xFF9E9E9E),
            outlineVariant = Color(0xFFDDDDDD),
            inversePrimary = accent
        )
    }
}

private fun Color.lighten(amount: Float) = Color.White.copy(alpha = amount).compositeOver(this)
private fun Color.darken(amount: Float) = Color.Black.copy(alpha = amount).compositeOver(this)

/** How the song that is playing is marked in lists. */
data class SongHighlight(val color: Color, val alpha: Float)

@Composable
fun rememberSongHighlight(): SongHighlight {
    val context = LocalContext.current
    val prefs = remember(context) { AppSettings.getInstance(context).uiPrefs }
    val color by prefs.highlightColor.collectAsState()
    val alpha by prefs.highlightAlpha.collectAsState()
    return SongHighlight(Color(color), alpha)
}

/** Card colors taken from a piece of artwork. */
data class ArtworkColors(val background: Color, val title: Color, val body: Color)

private val artworkColorCache = LruCache<String, ArtworkColors>(300)

@Composable
fun rememberArtworkColors(artwork: Uri?): ArtworkColors {
    val context = LocalContext.current
    val fallback = ArtworkColors(
        background = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = MaterialTheme.colorScheme.onSurface,
        body = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val colors by produceState(artwork?.let { artworkColorCache.get(it.toString()) }, artwork) {
        value = artwork?.let { artworkColorCache.get(it.toString()) ?: loadArtworkColors(context, it) }
    }
    return colors ?: fallback
}

private suspend fun loadArtworkColors(context: Context, artwork: Uri): ArtworkColors? = withContext(Dispatchers.Default) {
    val request = ImageRequest.Builder(context).data(artwork).size(96).allowHardware(false).build()
    val bitmap = (context.imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap ?: return@withContext null
    artworkColors(bitmap)?.also { artworkColorCache.put(artwork.toString(), it) }
}

/**
 * The card continues the left edge of the artwork, and its text takes a contrasting color from the
 * rest of it, the way Android colors media notifications.
 */
internal fun artworkColors(bitmap: Bitmap): ArtworkColors? {
    val left = Palette.from(bitmap).clearFilters().setRegion(0, 0, maxOf(1, bitmap.width / 2), bitmap.height).generate()
    val dominant = left.dominantSwatch ?: return null
    val colorful = left.swatches.filterNot { it.isNearlyBlackOrWhite() }.maxByOrNull { it.population }
    // Mostly black or white artwork stays that way unless another color covers a good part of it.
    val background = if (dominant.isNearlyBlackOrWhite() && colorful != null && dominant.population < colorful.population * 2.5f) {
        colorful
    } else {
        dominant
    }
    val light = ColorUtils.calculateContrast(android.graphics.Color.BLACK, background.rgb) >
        ColorUtils.calculateContrast(android.graphics.Color.WHITE, background.rgb)
    val rest = Palette.from(bitmap)
        .setRegion((bitmap.width * 0.4f).toInt(), 0, bitmap.width, bitmap.height)
        .addFilter { _, hsl -> abs(hsl[0] - background.hsl[0]).let { it > 10 && it < 350 } }
        .generate()
    val foreground = (
        if (light) {
            listOf(rest.darkVibrantSwatch, rest.vibrantSwatch, rest.darkMutedSwatch, rest.mutedSwatch)
        } else {
            listOf(rest.lightVibrantSwatch, rest.vibrantSwatch, rest.lightMutedSwatch, rest.mutedSwatch)
        }
        ).firstOrNull { it != null }?.rgb ?: if (light) 0xFF333333.toInt() else android.graphics.Color.WHITE
    val body = readable(foreground, background.rgb, light, 4.5)
    return ArtworkColors(
        background = Color(background.rgb),
        title = Color(readable(body, background.rgb, light, 7.0)),
        body = Color(body)
    )
}

private fun Palette.Swatch.isNearlyBlackOrWhite() = hsl[2] <= 0.08f || hsl[2] >= 0.90f

/** Moves [color] away from [background] until it reaches [contrast], or as close as it can get. */
private fun readable(color: Int, background: Int, darker: Boolean, contrast: Double): Int {
    val hsl = FloatArray(3).also { ColorUtils.colorToHSL(color, it) }
    var result = color
    while (ColorUtils.calculateContrast(result, background) < contrast && hsl[2] in 0.001f..0.999f) {
        hsl[2] = (hsl[2] + if (darker) -0.02f else 0.02f).coerceIn(0f, 1f)
        result = ColorUtils.HSLToColor(hsl)
    }
    return result
}

fun formatTrackTime(milliseconds: Long): String {
    val seconds = (milliseconds / 1000).coerceAtLeast(0)
    val hours = seconds / 3600
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, seconds / 60 % 60, seconds % 60)
    } else {
        "%02d:%02d".format(seconds / 60, seconds % 60)
    }
}
