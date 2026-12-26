/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import android.content.ContentResolver
import android.content.Context
import android.database.ContentObserver
import android.media.AudioManager
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import chromahub.rhythm.app.R
import chromahub.rhythm.app.shared.data.model.Song
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

/** Player screens to choose from. The first is the default and keeps the id older versions stored. */
val PLAYER_THEMES = listOf("MATERIAL", "CLASSIC", "EXPRESSIVE")

/** What the full screen player shows. */
class ZeroMixPlayerState(
    val song: Song?,
    val isPlaying: Boolean,
    val isLoading: Boolean,
    val progress: () -> Float,
    val positionMs: Long,
    val durationMs: Long,
    val volume: Float,
    val shuffle: Boolean,
    val repeatMode: Int,
    val isFavorite: Boolean,
    val lyricsVisible: Boolean,
    val sleepTimerActive: Boolean,
    val speedChanged: Boolean
)

/** What the buttons of the full screen player do. */
class ZeroMixPlayerActions(
    val playPause: () -> Unit,
    val next: () -> Unit,
    val previous: () -> Unit,
    val seek: (Float) -> Unit,
    val setVolume: (Float) -> Unit,
    val toggleShuffle: () -> Unit,
    val toggleRepeat: () -> Unit,
    val toggleFavorite: () -> Unit,
    val toggleLyrics: () -> Unit,
    val openSleepTimer: () -> Unit,
    val openSpeedChanger: () -> Unit,
    val openQueue: () -> Unit,
    val openMore: () -> Unit,
    val openAlbum: () -> Unit,
    val openArtist: () -> Unit
)

internal val PlayerArtShape = RoundedCornerShape(10.dp)
private val ArtMargin = 22.dp

/** The full screen player. [artwork] fills the square it is given with the cover or the lyrics. */
@Composable
fun ZeroMixPlayerContent(
    state: ZeroMixPlayerState,
    actions: ZeroMixPlayerActions,
    modifier: Modifier = Modifier,
    artwork: @Composable () -> Unit
) {
    BoxWithConstraints(modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        val height = maxHeight
        if (maxWidth > maxHeight && maxWidth >= 500.dp) {
            val art = min(maxWidth / 2 - ArtMargin * 2, maxHeight - ArtMargin * 2)
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { Box(Modifier.size(art)) { artwork() } }
                Column(
                    Modifier.weight(1f).widthIn(max = 480.dp).fillMaxHeight().padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(Modifier.weight(1f))
                    PlayerControls(state, actions, height - 16.dp)
                    Spacer(Modifier.weight(1f))
                }
            }
        } else {
            // The cover gives way on short screens, so that every button stays reachable.
            val art = min(maxWidth - ArtMargin * 2, maxHeight - controlsHeight() - 120.dp).coerceAtLeast(96.dp).coerceAtMost(560.dp)
            Column(
                Modifier.fillMaxHeight().widthIn(max = 600.dp).align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(if (height > 640.dp) ArtMargin else 12.dp))
                Box(Modifier.size(art)) { artwork() }
                PlayerControls(state, actions, height - art - ArtMargin)
            }
        }
    }
}

@Composable
private fun lineHeight(size: TextUnit): Dp = with(LocalDensity.current) { (size * 1.3f).toDp() }

/** Height of everything below the cover, without the gaps between the rows. */
@Composable
private fun controlsHeight(): Dp =
    SliderHeight + lineHeight(14.sp) + lineHeight(20.sp) + lineHeight(16.sp) + 64.dp + VolumeHeight + lineHeight(16.sp) + 48.dp

private val SliderHeight = 32.dp
private val VolumeHeight = 40.dp

@Composable
private fun ColumnScope.PlayerControls(state: ZeroMixPlayerState, actions: ZeroMixPlayerActions, available: Dp) {
    val colors = MaterialTheme.colorScheme
    val quality = rememberAudioQuality(state.song)
    val showQuality = available >= controlsHeight()
    val showVolume = available >= controlsHeight() - lineHeight(16.sp)

    Spacer(Modifier.weight(26f))
    SeekBar(state, actions.seek)

    Spacer(Modifier.weight(28f))
    ScrollingText(
        text = state.song?.title ?: stringResource(R.string.zm_nothing_playing),
        color = colors.onSurface,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = ArtMargin).clickable(enabled = state.song != null, onClick = actions.openAlbum)
    )
    Text(
        text = state.song?.artist.orEmpty(),
        modifier = Modifier.padding(horizontal = ArtMargin).clickable(enabled = state.song != null, onClick = actions.openArtist),
        color = colors.onSurfaceVariant,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )

    Spacer(Modifier.weight(33f))
    TransportRow(state, actions)

    if (showVolume) {
        Spacer(Modifier.weight(33f))
        VolumeRow(state.volume, actions.setVolume)
    }
    if (showQuality) {
        Spacer(Modifier.weight(35f))
        Text(
            text = quality.joinToString("   •   "),
            color = colors.onSurfaceVariant,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            maxLines = 1
        )
    }
    Spacer(Modifier.weight(33f))
    ToolRow(state, actions)
}

@Composable
private fun SeekBar(state: ZeroMixPlayerState, onSeek: (Float) -> Unit) {
    var dragged by remember(state.song?.id) { mutableStateOf<Float?>(null) }
    val duration = state.durationMs
    val position = dragged?.let { (it * duration).toLong() } ?: state.positionMs
    val label = stringResource(R.string.zm_position)
    val time = formatTrackTime(position)
    Column(Modifier.fillMaxWidth().padding(horizontal = 29.dp)) {
        ThinSlider(
            value = dragged ?: state.progress().coerceIn(0f, 1f),
            enabled = duration > 0,
            onChange = { dragged = it },
            onRelease = {
                onSeek(it)
                dragged = null
            },
            modifier = Modifier.fillMaxWidth().height(SliderHeight).semantics {
                contentDescription = label
                stateDescription = time
            }
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            val color = MaterialTheme.colorScheme.onSurface
            Text(time, color = color, fontSize = 14.sp, lineHeight = 18.sp)
            Text(formatTrackTime(duration), color = color, fontSize = 14.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun TransportRow(state: ZeroMixPlayerState, actions: ZeroMixPlayerActions) {
    val colors = MaterialTheme.colorScheme
    val on = colors.onSurfaceVariant
    val off = colors.onSurfaceVariant.copy(alpha = 0.5f)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        PlayerButton(
            icon = if (state.repeatMode == Player.REPEAT_MODE_ONE) "repeat_one" else "repeat",
            label = R.string.zm_repeat,
            tint = if (state.repeatMode == Player.REPEAT_MODE_OFF) off else on,
            onClick = actions.toggleRepeat
        )
        PlayerButton("skip_previous", R.string.zm_previous, on, size = 30.dp, onClick = actions.previous)
        Box(
            Modifier
                .size(64.dp)
                .shadow(4.dp, CircleShape)
                .clip(CircleShape)
                .background(colors.primary)
                .clickable(role = Role.Button, onClick = actions.playPause),
            contentAlignment = Alignment.Center
        ) {
            if (state.isLoading) {
                CircularProgressIndicator(Modifier.size(28.dp), color = Color.White, strokeWidth = 3.dp)
            } else {
                SymbolIcon(
                    imageVector = MaterialSymbolIcon(if (state.isPlaying) "pause" else "play_arrow", filled = true),
                    contentDescription = stringResource(R.string.zm_play_pause),
                    modifier = Modifier.size(34.dp),
                    tint = Color.White
                )
            }
        }
        PlayerButton("skip_next", R.string.zm_next, on, size = 30.dp, onClick = actions.next)
        PlayerButton("shuffle", R.string.zm_shuffle, if (state.shuffle) on else off, onClick = actions.toggleShuffle)
    }
}

@Composable
private fun VolumeRow(volume: Float, onVolume: (Float) -> Unit) {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    val label = stringResource(R.string.zm_volume)
    Row(Modifier.fillMaxWidth().height(VolumeHeight).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        PlayerButton("volume_down", R.string.zm_volume_down, tint, size = 22.dp, filled = true) {
            onVolume((volume - 0.07f).coerceAtLeast(0f))
        }
        var dragged by remember { mutableStateOf<Float?>(null) }
        ThinSlider(
            value = dragged ?: volume,
            enabled = true,
            onChange = {
                dragged = it
                onVolume(it)
            },
            onRelease = {
                onVolume(it)
                dragged = null
            },
            modifier = Modifier.weight(1f).height(VolumeHeight).padding(horizontal = 14.dp).semantics { contentDescription = label }
        )
        PlayerButton("volume_up", R.string.zm_volume_up, tint, size = 22.dp, filled = true) {
            onVolume((volume + 0.07f).coerceAtMost(1f))
        }
    }
}

@Composable
private fun ToolRow(state: ZeroMixPlayerState, actions: ZeroMixPlayerActions) {
    val colors = MaterialTheme.colorScheme
    val idle = colors.onSurfaceVariant.copy(alpha = 0.8f)
    fun tint(active: Boolean) = if (active) colors.primary else idle
    Row(Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        IconButton(onClick = actions.toggleLyrics) {
            val color = tint(state.lyricsVisible)
            SymbolIcon(MaterialSymbolIcon("chat_bubble"), stringResource(R.string.zm_lyrics), Modifier.size(24.dp), color)
            SymbolIcon(MaterialSymbolIcon("format_quote", filled = true), null, Modifier.padding(bottom = 3.dp).size(14.dp), color)
        }
        PlayerButton("favorite", R.string.zm_favorite, tint(state.isFavorite), filled = state.isFavorite, onClick = actions.toggleFavorite)
        PlayerButton("bedtime", R.string.zm_sleep_timer, tint(state.sleepTimerActive), onClick = actions.openSleepTimer)
        PlayerButton("speed", R.string.zm_speed_changer, tint(state.speedChanged), onClick = actions.openSpeedChanger)
        PlayerButton("playlist_play", R.string.zm_playing_queue, idle, size = 28.dp, onClick = actions.openQueue)
        PlayerButton("more_horiz", R.string.zm_more_options, idle, onClick = actions.openMore)
    }
}

@Composable
private fun PlayerButton(
    icon: String,
    label: Int,
    tint: Color,
    size: Dp = 24.dp,
    filled: Boolean = false,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick) {
        SymbolIcon(MaterialSymbolIcon(icon, filled = filled), stringResource(label), Modifier.size(size), tint)
    }
}

/** A thin line with a round handle. Reacts to taps and sideways drags, so the player can still be swiped down. */
@Composable
internal fun ThinSlider(
    value: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    onRelease: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val change by rememberUpdatedState(onChange)
    val release by rememberUpdatedState(onRelease)
    fun fraction(x: Float, width: Int): Float {
        val fraction = (x / width.coerceAtLeast(1)).coerceIn(0f, 1f)
        return if (rtl) 1f - fraction else fraction
    }
    Canvas(
        modifier
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                if (enabled) {
                    setProgress {
                        release(it.coerceIn(0f, 1f))
                        true
                    }
                }
            }
            .then(
                if (!enabled) Modifier else Modifier
                    .pointerInput(rtl) { detectTapGestures { release(fraction(it.x, size.width)) } }
                    .pointerInput(rtl) {
                        var last = 0f
                        detectHorizontalDragGestures(
                            onDragEnd = { release(last) },
                            onDragCancel = { release(last) },
                            onDragStart = {
                                last = fraction(it.x, size.width)
                                change(last)
                            }
                        ) { pointer, _ ->
                            pointer.consume()
                            last = fraction(pointer.position.x, size.width)
                            change(last)
                        }
                    }
            )
    ) {
        val radius = 6.dp.toPx()
        val line = 2.5.dp.toPx()
        val y = size.height / 2
        val start = if (rtl) size.width else 0f
        val end = size.width - start
        // The handle stays inside the line at both ends.
        val travel = radius + (size.width - radius * 2) * value.coerceIn(0f, 1f)
        val x = if (rtl) size.width - travel else travel
        drawLine(colors.onSurfaceVariant.copy(alpha = 0.22f), Offset(start, y), Offset(end, y), line, StrokeCap.Round)
        drawLine(colors.primary, Offset(start, y), Offset(x, y), line, StrokeCap.Round)
        drawCircle(colors.onSurfaceVariant, radius, Offset(x, y))
    }
}

/** The phone's media volume from 0 to 1, following the volume keys, and a way to change it. */
@Composable
internal fun rememberMediaVolume(): Pair<Float, (Float) -> Unit> {
    val context = LocalContext.current
    val audio = remember(context) { context.getSystemService(AudioManager::class.java) }
    val max = remember(audio) { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    fun current() = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
    var volume by remember(audio) { mutableFloatStateOf(current()) }
    DisposableEffect(audio) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                volume = current()
            }
        }
        context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, observer)
        volume = current()
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return volume to { wanted ->
        // Do Not Disturb can forbid volume changes on some phones.
        runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (wanted * max).roundToInt().coerceIn(0, max), 0) }
        volume = current()
    }
}

/** Format, bitrate and sample rate, as far as they are known: "OPUS", "106 kb/s", "48.0 kHz". */
@Composable
private fun rememberAudioQuality(song: Song?): List<String> {
    val context = LocalContext.current
    val quality by produceState(emptyList<String>(), song?.id, song?.uri) {
        value = emptyList()
        if (song != null) value = withContext(Dispatchers.IO) { readAudioQuality(context, song) }
    }
    return quality
}

private fun readAudioQuality(context: Context, song: Song): List<String> {
    var codec = song.codec
    var sampleRate = song.sampleRate ?: 0
    var bitrate = song.bitrate ?: 0
    if (song.uri.scheme == ContentResolver.SCHEME_CONTENT || song.uri.scheme == ContentResolver.SCHEME_FILE) {
        val extractor = MediaExtractor()
        runCatching {
            extractor.setDataSource(context, song.uri, null)
            val format = (0 until extractor.trackCount).map(extractor::getTrackFormat)
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            if (format != null) {
                codec = codecName(format.getString(MediaFormat.KEY_MIME).orEmpty())
                if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                if (bitrate <= 0 && format.containsKey(MediaFormat.KEY_BIT_RATE)) bitrate = format.getInteger(MediaFormat.KEY_BIT_RATE)
            }
        }
        extractor.release()
        if (bitrate <= 0) {
            val retriever = MediaMetadataRetriever()
            runCatching {
                retriever.setDataSource(context, song.uri)
                bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
            }
            runCatching { retriever.release() }
        }
        if (bitrate <= 0 && song.duration > 0) {
            runCatching {
                context.contentResolver.openAssetFileDescriptor(song.uri, "r")?.use { file ->
                    if (file.length > 0) bitrate = (file.length * 8000 / song.duration).toInt()
                }
            }
        }
    }
    return audioQuality(codec, bitrate, sampleRate)
}

internal fun audioQuality(codec: String?, bitrate: Int, sampleRate: Int): List<String> = listOfNotNull(
    codec?.takeIf { it.isNotBlank() && !it.equals("Unknown", ignoreCase = true) }?.uppercase(Locale.ROOT),
    if (bitrate >= 1000) "${bitrate / 1000} kb/s" else null,
    if (sampleRate > 0) String.format(Locale.ROOT, "%.1f kHz", sampleRate / 1000f) else null
)

internal fun codecName(mime: String): String = when (val type = mime.substringAfter('/').lowercase(Locale.ROOT)) {
    "mpeg" -> "MP3"
    "mp4a-latm" -> "AAC"
    "raw" -> "WAV"
    else -> type.removePrefix("x-").uppercase(Locale.ROOT)
}
