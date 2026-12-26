/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowInsetsControllerCompat
import chromahub.rhythm.app.R
import chromahub.rhythm.app.features.local.presentation.viewmodel.MusicViewModel
import chromahub.rhythm.app.infrastructure.service.player.AbLoop
import chromahub.rhythm.app.shared.data.model.AppSettings
import chromahub.rhythm.app.shared.presentation.components.common.rememberSyncedSliderState
import chromahub.rhythm.app.shared.presentation.components.icons.Icon
import chromahub.rhythm.app.shared.presentation.components.icons.MaterialSymbolIcon
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/** Converts between slider positions (0–1, original in the middle), shown values and playback factors. */
internal object SpeedChangerScale {
    const val MIN_TEMPO = 25
    const val MAX_TEMPO = 300
    const val MAX_SEMITONES = 12f

    fun tempoAt(position: Float): Int =
        if (position <= 0.5f) {
            (MIN_TEMPO + (100 - MIN_TEMPO) * position * 2).roundToInt()
        } else {
            (100 + (MAX_TEMPO - 100) * (position - 0.5f) * 2).roundToInt()
        }

    fun tempoPosition(percent: Float): Float =
        if (percent <= 100f) {
            (percent - MIN_TEMPO) / (100 - MIN_TEMPO) / 2
        } else {
            0.5f + (percent - 100) / (MAX_TEMPO - 100) / 2
        }.coerceIn(0f, 1f)

    fun semitonesAt(position: Float): Float = roundSemitones((position - 0.5f) * 2 * MAX_SEMITONES)

    fun semitonesPosition(semitones: Float): Float = (0.5f + semitones / MAX_SEMITONES / 2).coerceIn(0f, 1f)

    fun pitchFactor(semitones: Float): Float = 2f.pow(semitones / 12f)

    fun semitones(factor: Float): Float = roundSemitones(12f * log2(factor.coerceAtLeast(0.01f)))

    fun roundSemitones(value: Float): Float = ((value * 100).roundToInt() / 100f).coerceIn(-MAX_SEMITONES, MAX_SEMITONES)

    /** Makes the original value easy to hit. */
    fun snap(position: Float): Float = if (abs(position - 0.5f) < 0.012f) 0.5f else position
}

@Composable
fun SpeedChangerDialog(viewModel: MusicViewModel, onDismiss: () -> Unit, onOpenEqualizer: (() -> Unit)? = null) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val lightBars = MaterialTheme.colorScheme.background.luminance() > 0.5f
        LaunchedEffect(window, lightBars) {
            window?.let {
                WindowInsetsControllerCompat(it, it.decorView).apply {
                    isAppearanceLightStatusBars = lightBars
                    isAppearanceLightNavigationBars = lightBars
                }
            }
        }
        SpeedChangerScreen(viewModel, onDismiss, onOpenEqualizer)
    }
}

@Composable
private fun SpeedChangerScreen(viewModel: MusicViewModel, onClose: () -> Unit, onOpenEqualizer: (() -> Unit)?) {
    val context = LocalContext.current
    val appSettings = remember(context) { AppSettings.getInstance(context) }
    val song by viewModel.currentSong.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val playerDuration by viewModel.duration.collectAsState()
    val speed by viewModel.playbackSpeed.collectAsState()
    val pitch by viewModel.playbackPitch.collectAsState()
    val linked by appSettings.syncSpeedAndPitch.collectAsState()
    val routing by appSettings.audioRoutingMode.collectAsState()
    val loop by viewModel.abLoop.collectAsState()

    var tempo by remember { mutableStateOf((speed * 100).roundToInt()) }
    var semitones by remember { mutableFloatStateOf(SpeedChangerScale.semitones(pitch)) }
    // The player confirms every change a moment later; only the last confirmation counts.
    LaunchedEffect(speed, pitch) {
        delay(400)
        tempo = (speed * 100).roundToInt()
        semitones = SpeedChangerScale.semitones(pitch)
    }
    val apply = { newTempo: Int, newSemitones: Float ->
        if (newTempo != tempo || newSemitones != semitones) {
            tempo = newTempo
            semitones = newSemitones
            viewModel.setTempoAndPitch(newTempo / 100f, SpeedChangerScale.pitchFactor(newSemitones))
        }
    }
    val setTempo = { value: Int ->
        apply(value, if (linked) SpeedChangerScale.semitones(value / 100f) else semitones)
    }
    val setPitch = { value: Float ->
        apply(if (linked) (SpeedChangerScale.pitchFactor(value) * 100).roundToInt() else tempo, value)
    }

    val duration = playerDuration.takeIf { it > 0 } ?: song?.duration ?: 0L
    val position = remember { mutableLongStateOf(viewModel.currentPositionSnapshot()) }
    var scrubbing by remember { mutableStateOf(false) }
    LaunchedEffect(viewModel) {
        while (true) withFrameMillis { if (!scrubbing) position.longValue = viewModel.currentPositionSnapshot() }
    }
    val waveform by produceState<WaveformState>(WaveformState.Loading, song?.uri) {
        value = WaveformState.Loading
        val current = song ?: return@produceState
        WaveformLoader.load(context, current.uri, current.dateModified).collect {
            value = if (it == null) WaveformState.Unavailable else WaveformState.Ready(it)
        }
    }

    val colors = MaterialTheme.colorScheme
    val controls: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            if (routing == "app") {
                Text(
                    text = stringResource(R.string.zm_bit_perfect_note),
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                    color = colors.primary,
                    fontSize = 14.sp
                )
            }
            ValueControl(
                title = stringResource(R.string.zm_tempo),
                value = "$tempo%",
                position = SpeedChangerScale.tempoPosition(tempo.toFloat()),
                onPositionChange = { setTempo(SpeedChangerScale.tempoAt(SpeedChangerScale.snap(it))) },
                onReset = { setTempo(100) },
                editLabel = stringResource(R.string.zm_tempo_percent),
                onEdit = { setTempo(it.roundToInt().coerceIn(SpeedChangerScale.MIN_TEMPO, SpeedChangerScale.MAX_TEMPO)) }
            )
            HorizontalDivider(color = colors.outlineVariant)
            ValueControl(
                title = stringResource(R.string.zm_pitch),
                value = String.format(Locale.US, "%.2f", semitones),
                position = SpeedChangerScale.semitonesPosition(semitones),
                onPositionChange = { setPitch(SpeedChangerScale.semitonesAt(SpeedChangerScale.snap(it))) },
                onReset = { setPitch(0f) },
                editLabel = stringResource(R.string.zm_pitch_semitones),
                onEdit = { setPitch(SpeedChangerScale.roundSemitones(it)) }
            )
            HorizontalDivider(color = colors.outlineVariant)
            LoopControl(
                loop = loop,
                onStart = { viewModel.setLoopStart(position.longValue) },
                onEnd = { viewModel.setLoopEnd(position.longValue) },
                onClear = { viewModel.clearLoop() }
            )
            HorizontalDivider(color = colors.outlineVariant)
        }
    }
    val player: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            WaveformView(
                state = waveform,
                position = { position.longValue },
                duration = duration,
                loop = loop,
                onScrub = { target, finished ->
                    position.longValue = target
                    scrubbing = !finished
                    if (finished) viewModel.seekTo(target)
                },
                modifier = Modifier.weight(1f)
            )
            Transport(isPlaying, { position.longValue }, duration, viewModel)
        }
    }

    Column(Modifier.fillMaxSize().background(colors.background)) {
        TopBar(
            title = song?.title ?: stringResource(R.string.zm_nothing_playing),
            linked = linked,
            onLinkedChange = {
                appSettings.setSyncSpeedAndPitch(it)
                if (it) apply(tempo, SpeedChangerScale.semitones(tempo / 100f))
            },
            onResetAll = {
                apply(100, 0f)
                viewModel.clearLoop()
            },
            onClose = onClose,
            onOpenEqualizer = onOpenEqualizer
        )
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
        ) {
            if (maxHeight < 560.dp && maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize()) {
                    controls(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()))
                    player(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    controls(Modifier.widthIn(max = 840.dp).fillMaxWidth())
                    player(Modifier.weight(1f).fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun TopBar(
    title: String,
    linked: Boolean,
    onLinkedChange: (Boolean) -> Unit,
    onResetAll: () -> Unit,
    onClose: () -> Unit,
    onOpenEqualizer: (() -> Unit)?
) {
    var menuOpen by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.surfaceContainerHighest)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .height(60.dp)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onClose) {
            Icon(MaterialSymbolIcon("keyboard_arrow_down"), stringResource(R.string.zm_back), Modifier.size(28.dp), tint = colors.onSurface)
        }
        Text(
            text = title,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            color = colors.onSurface,
            fontSize = 19.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (onOpenEqualizer != null) {
            IconButton(onClick = onOpenEqualizer) {
                Icon(MaterialSymbolIcon("tune"), stringResource(R.string.zm_equalizer), tint = colors.onSurface)
            }
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(MaterialSymbolIcon("more_vert"), stringResource(R.string.zm_more_options), tint = colors.onSurface)
            }
            DropdownMenu(menuOpen, { menuOpen = false }, containerColor = colors.surfaceContainerHigh) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.zm_link_pitch)) },
                    trailingIcon = {
                        Icon(MaterialSymbolIcon(if (linked) "check_box" else "check_box_outline_blank"), null, tint = colors.primary)
                    },
                    onClick = {
                        menuOpen = false
                        onLinkedChange(!linked)
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.zm_reset_all)) },
                    onClick = {
                        menuOpen = false
                        onResetAll()
                    }
                )
            }
        }
    }
}

@Composable
private fun ValueControl(
    title: String,
    value: String,
    position: Float,
    onPositionChange: (Float) -> Unit,
    onReset: () -> Unit,
    editLabel: String,
    onEdit: (Float) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var editing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Box(Modifier.fillMaxWidth().height(48.dp).padding(start = 24.dp, end = 12.dp)) {
            Text(
                text = title,
                modifier = Modifier.align(Alignment.CenterStart),
                color = colors.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = value,
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(ArtShape)
                    .clickable(role = Role.Button, onClickLabel = editLabel) { editing = true }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                color = colors.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium
            )
            IconButton(onClick = onReset, modifier = Modifier.align(Alignment.CenterEnd)) {
                Icon(MaterialSymbolIcon("refresh"), stringResource(R.string.zm_reset, title), tint = colors.onSurface)
            }
        }
        CenteredSlider(position, onPositionChange, title, Modifier.padding(horizontal = 24.dp))
    }
    if (editing) {
        NumberDialog(editLabel, value.removeSuffix("%"), { editing = false }) {
            onEdit(it)
            editing = false
        }
    }
}

/** A slider whose filled part starts in the middle, where the song is unchanged. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CenteredSlider(position: Float, onPositionChange: (Float) -> Unit, label: String, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.onSurface
    Slider(
        state = rememberSyncedSliderState(position),
        onValueChange = onPositionChange,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = label },
        thumb = { Box(Modifier.size(22.dp).clip(CircleShape).background(color)) },
        track = { state ->
            Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                val line = size.height
                val radius = CornerRadius(line / 2)
                drawRoundRect(color.copy(alpha = 0.35f), Offset(0f, line * 0.2f), Size(size.width, line * 0.6f), radius)
                val middle = size.width / 2
                val at = size.width * state.value
                drawRoundRect(color, Offset(minOf(middle, at), 0f), Size(abs(at - middle), line), radius)
            }
        }
    )
}

@Composable
private fun NumberDialog(label: String, initial: String, onDismiss: () -> Unit, onConfirm: (Float) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val number = text.trim().replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() }
    val confirm = { if (number != null) onConfirm(number) }
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                isError = number == null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    // Number keyboards often lack a minus sign, which a lower pitch needs.
                    keyboardType = if (initial.contains('.')) KeyboardType.Text else KeyboardType.Number,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { confirm() })
            )
        },
        confirmButton = { TextButton(onClick = confirm, enabled = number != null) { Text(stringResource(R.string.zm_ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.zm_cancel)) } }
    )
}

@Composable
private fun LoopControl(loop: AbLoop?, onStart: () -> Unit, onEnd: () -> Unit, onClear: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(start = 24.dp, end = 12.dp)) {
        Text(
            text = stringResource(R.string.zm_loop),
            modifier = Modifier.align(Alignment.CenterStart),
            color = colors.onSurface,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium
        )
        Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            LoopButton("A", stringResource(R.string.zm_loop_start), loop?.startMs, onStart)
            LoopButton("B", stringResource(R.string.zm_loop_end), loop?.endMs, onEnd)
        }
        IconButton(onClick = onClear, enabled = loop != null, modifier = Modifier.align(Alignment.CenterEnd)) {
            Icon(
                MaterialSymbolIcon("close"),
                stringResource(R.string.zm_loop_clear),
                tint = colors.onSurface.copy(alpha = if (loop != null) 1f else 0.4f)
            )
        }
    }
}

@Composable
private fun LoopButton(letter: String, description: String, timeMs: Long?, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val isSet = timeMs != null
    Column(
        Modifier
            .clip(ArtShape)
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick)
            .widthIn(min = 64.dp)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(6.dp)).background(if (isSet) colors.primary else colors.onSurface),
            contentAlignment = Alignment.Center
        ) {
            Text(letter, color = if (isSet) colors.onPrimary else colors.background, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            text = timeMs?.let(::formatPreciseTime) ?: "–",
            modifier = Modifier.padding(top = 2.dp),
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
            lineHeight = 16.sp
        )
    }
}

internal fun formatPreciseTime(milliseconds: Long): String =
    "${formatTrackTime(milliseconds)}.${milliseconds % 1000 / 100}"

private sealed interface WaveformState {
    data object Loading : WaveformState
    data object Unavailable : WaveformState
    class Ready(val waveform: Waveform) : WaveformState
}

/** Screen width of one second of audio at each zoom step, in dp. */
private val zoomSteps = listOf(10f, 20f, 40f, 80f)

@Composable
private fun WaveformView(
    state: WaveformState,
    position: () -> Long,
    duration: Long,
    loop: AbLoop?,
    onScrub: (targetMs: Long, finished: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(R.string.zm_waveform)
    val measurer = rememberTextMeasurer()
    var dpPerSecond by rememberSaveable { mutableFloatStateOf(zoomSteps[1]) }
    val currentPosition by rememberUpdatedState(position)
    val currentScrub by rememberUpdatedState(onScrub)
    val currentDuration by rememberUpdatedState(duration)

    Box(modifier.fillMaxWidth()) {
        Canvas(
            Modifier
                .fillMaxSize()
                .semantics { contentDescription = description }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown()
                        val start = currentPosition()
                        var travelled = 0f
                        var target = start
                        var active = false
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.none { it.pressed }) break
                            if (event.changes.count { it.pressed } > 1 && event.calculateCentroidSize() > 0f) {
                                dpPerSecond = (dpPerSecond * event.calculateZoom()).coerceIn(zoomSteps.first(), zoomSteps.last())
                            }
                            travelled += event.calculatePan().x
                            if (!active && abs(travelled) > viewConfiguration.touchSlop) {
                                active = true
                                travelled = 0f
                            }
                            if (active) {
                                target = (start - travelled / dpPerSecond.dp.toPx() * 1000).toLong().coerceIn(0L, max(0L, currentDuration))
                                currentScrub(target, false)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                        if (active) currentScrub(target, true)
                    }
                }
        ) {
            val now = position()
            val center = size.width / 2
            val pxPerMs = dpPerSecond.dp.toPx() / 1000f
            fun x(timeMs: Long) = center + (timeMs - now) * pxPerMs

            val middle = size.height / 2
            val maxBar = size.height * 0.40f
            val loopStart = loop?.startMs
            val loopEnd = loop?.endMs
            if (loopStart != null) {
                val left = x(loopStart).coerceIn(0f, size.width)
                val right = loopEnd?.let { x(it).coerceIn(0f, size.width) } ?: left
                if (right > left) drawRect(colors.primary.copy(alpha = 0.14f), Offset(left, 0f), Size(right - left, size.height))
            }

            if (state is WaveformState.Ready) {
                // Bars stay at least 4 dp apart; each shows the loudest bin it covers.
                val binWidth = Waveform.BIN_MS * pxPerMs
                val binsPerBar = max(1, kotlin.math.ceil(4.dp.toPx() / binWidth).toInt())
                val slot = binWidth * binsPerBar
                val barWidth = minOf(slot * 0.62f, 4.dp.toPx())
                val firstBar = max(0, ((now - center / pxPerMs) / Waveform.BIN_MS / binsPerBar).toInt())
                var bar = firstBar
                while (bar * binsPerBar < state.waveform.decodedBins) {
                    val left = x(bar * binsPerBar * Waveform.BIN_MS)
                    if (left > size.width) break
                    var peak = 0f
                    for (bin in bar * binsPerBar until (bar + 1) * binsPerBar) peak = max(peak, state.waveform.peak(bin))
                    val height = max(peak * maxBar, 1.dp.toPx())
                    val played = left + barWidth / 2 < center
                    drawRoundRect(
                        color = colors.onSurface.copy(alpha = if (played) 0.45f else 0.9f),
                        topLeft = Offset(left, middle - height),
                        size = Size(barWidth, height * 2),
                        cornerRadius = CornerRadius(barWidth / 2)
                    )
                    bar++
                }
            }

            listOf("A" to loopStart, "B" to loopEnd).forEach { (letter, time) ->
                if (time == null) return@forEach
                val at = x(time)
                if (at < -24.dp.toPx() || at > size.width + 24.dp.toPx()) return@forEach
                drawLine(colors.primary, Offset(at, 0f), Offset(at, size.height), 2.dp.toPx())
                val label = measurer.measure(letter, TextStyle(color = colors.onPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold))
                val box = 22.dp.toPx()
                // A's flag points into the loop from the left, B's from the right.
                val left = if (letter == "A") at else at - box
                drawRect(colors.primary, Offset(left, 0f), Size(box, box))
                drawText(label, topLeft = Offset(left + (box - label.size.width) / 2, (box - label.size.height) / 2))
            }
            drawLine(colors.primary, Offset(center, middle - maxBar * 1.1f), Offset(center, middle + maxBar * 1.1f), 2.dp.toPx())
        }

        if (state is WaveformState.Unavailable) {
            Text(
                text = stringResource(R.string.zm_waveform_unavailable),
                modifier = Modifier.align(Alignment.Center).background(colors.background).padding(8.dp),
                color = colors.onSurfaceVariant,
                fontSize = 14.sp,
                textAlign = TextAlign.Center
            )
        }
        IconButton(
            onClick = { dpPerSecond = zoomSteps.firstOrNull { it > dpPerSecond * 1.05f } ?: zoomSteps.first() },
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 12.dp)
        ) {
            Icon(
                MaterialSymbolIcon(if (dpPerSecond >= zoomSteps.last() * 0.95f) "zoom_out" else "zoom_in"),
                stringResource(R.string.zm_zoom),
                tint = colors.onSurface
            )
        }
    }
}

@Composable
private fun Transport(isPlaying: Boolean, position: () -> Long, duration: Long, viewModel: MusicViewModel) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(80.dp).padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        PositionText(position, Modifier.weight(1f))
        IconButton(onClick = viewModel::skipToPrevious) {
            Icon(MaterialSymbolIcon("skip_previous").filled(), stringResource(R.string.zm_previous), Modifier.size(32.dp), tint = colors.onSurface)
        }
        Box(
            Modifier
                .padding(horizontal = 16.dp)
                .size(56.dp)
                .clip(CircleShape)
                .background(colors.onSurface)
                .clickable(role = Role.Button, onClick = viewModel::togglePlayPause),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                MaterialSymbolIcon(if (isPlaying) "pause" else "play_arrow").filled(),
                stringResource(R.string.zm_play_pause),
                Modifier.size(34.dp),
                tint = colors.background
            )
        }
        IconButton(onClick = viewModel::skipToNext) {
            Icon(MaterialSymbolIcon("skip_next").filled(), stringResource(R.string.zm_next), Modifier.size(32.dp), tint = colors.onSurface)
        }
        Text(
            text = formatTrackTime(duration),
            modifier = Modifier.weight(1f),
            color = colors.onSurfaceVariant,
            fontSize = 14.sp,
            textAlign = TextAlign.End
        )
    }
}

/** On its own so that only this text is redrawn as the song plays. */
@Composable
private fun PositionText(position: () -> Long, modifier: Modifier) {
    Text(formatPreciseTime(position()), modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
}
