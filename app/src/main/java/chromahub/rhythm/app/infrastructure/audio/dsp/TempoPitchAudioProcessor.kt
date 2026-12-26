/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.audio.dsp

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import chromahub.rhythm.nativeaudio.NativeTempoPitch
import chromahub.rhythm.nativeaudio.TempoPitchEngine
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Last stage of the DSP chain: changes tempo and pitch independently.
 *
 * It stays in the chain at normal speed as well (where it is a bit-exact pass-through) so that moving
 * a slider never has to drain, flush or rebuild anything.
 */
@OptIn(UnstableApi::class)
class TempoPitchAudioProcessor(
    private val createEngine: (channels: Int, sampleRate: Int, isFloat: Boolean) -> TempoPitchEngine =
        NativeTempoPitch::create
) : BaseAudioProcessor() {

    private var engine: TempoPitchEngine? = null
    private var engineFormat: AudioProcessor.AudioFormat? = null
    private var output: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var copy: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var endRequested = false
    private var drained = false

    private val positions = PlayoutPositionLog()
    private var renderedFrames = 0L

    var speed = 1f
        private set
    var pitch = 1f
        private set

    /** Takes effect immediately, mid-stream. Call on the playback thread. */
    fun setParameters(speed: Float, pitch: Float) {
        this.speed = speed
        this.pitch = pitch
        engine?.setParameters(speed.toDouble(), pitch.toDouble())
    }

    /** Media time covered by the first [playoutDurationUs] of output since the last flush. */
    fun getMediaDuration(playoutDurationUs: Long): Long {
        val sampleRate = engineFormat?.sampleRate ?: return (playoutDurationUs * speed.toDouble()).toLong()
        val frames = playoutDurationUs * sampleRate / MICROS
        return (positions.mediaFrameAt(frames, speed.toDouble()) * MICROS / sampleRate).toLong()
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat
            else -> throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        val engine = engine ?: return
        if (size == 0) return
        val frames = size / inputAudioFormat.bytesPerFrame
        if (inputBuffer.isDirect) {
            engine.write(inputBuffer, inputBuffer.position(), frames)
            inputBuffer.position(inputBuffer.limit())
        } else {
            if (copy.capacity() < size) copy = allocate(size)
            copy.clear()
            copy.put(inputBuffer)
            engine.write(copy, 0, frames)
        }
    }

    override fun getOutput(): ByteBuffer {
        val engine = engine
        if (engine == null || drained || super.hasPendingOutput()) return super.getOutput()
        val frames = engine.read(output, OUTPUT_FRAMES)
        if (frames == 0) {
            drained = endRequested
            return AudioProcessor.EMPTY_BUFFER
        }
        renderedFrames += frames
        positions.add(renderedFrames, engine.inputPosition())
        output.position(0)
        output.limit(frames * outputAudioFormat.bytesPerFrame)
        return output
    }

    override fun onQueueEndOfStream() {
        endRequested = true
        engine?.endInput()
    }

    override fun isEnded(): Boolean = super.isEnded() && (drained || engine == null)

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        if (inputAudioFormat == AudioProcessor.AudioFormat.NOT_SET) return
        if (engine == null || engineFormat != inputAudioFormat) {
            engine?.close()
            engineFormat = inputAudioFormat
            engine = createEngine(
                inputAudioFormat.channelCount,
                inputAudioFormat.sampleRate,
                inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
            )
            output = allocate(OUTPUT_FRAMES * inputAudioFormat.bytesPerFrame)
        }
        engine?.setParameters(speed.toDouble(), pitch.toDouble())
        engine?.reset()
        restartClock()
    }

    override fun onReset() {
        engine?.close()
        engine = null
        engineFormat = null
        output = AudioProcessor.EMPTY_BUFFER
        copy = AudioProcessor.EMPTY_BUFFER
        restartClock()
    }

    private fun restartClock() {
        endRequested = false
        drained = false
        renderedFrames = 0L
        positions.clear()
    }

    private fun allocate(bytes: Int) = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())

    private companion object {
        const val OUTPUT_FRAMES = 1024
        const val MICROS = 1_000_000L
    }
}

/**
 * Remembers which media frame each rendered frame came from. The audio track plays a good fraction of
 * a second behind the renderer, so while the tempo moves the position heard has to be looked up.
 */
internal class PlayoutPositionLog {
    private val rendered = ArrayDeque<Long>()
    private val media = ArrayDeque<Double>()

    init { clear() }

    fun clear() {
        rendered.clear()
        media.clear()
        rendered.addLast(0L)
        media.addLast(0.0)
    }

    fun add(renderedFrame: Long, mediaFrame: Double) {
        rendered.addLast(renderedFrame)
        media.addLast(maxOf(mediaFrame, media.last()))
        if (rendered.size > MAX_ENTRIES) dropFirst()
    }

    fun mediaFrameAt(renderedFrame: Long, currentSpeed: Double): Double {
        while (rendered.size > 2 && rendered[1] <= renderedFrame) dropFirst()
        val start = rendered.first()
        if (rendered.size == 1 || renderedFrame <= start) {
            return (media.first() + (renderedFrame - start) * currentSpeed).coerceAtLeast(0.0)
        }
        val end = rendered[1]
        if (renderedFrame >= end) return media[1] + (renderedFrame - end) * currentSpeed
        val fraction = (renderedFrame - start).toDouble() / (end - start)
        return media.first() + (media[1] - media.first()) * fraction
    }

    private fun dropFirst() {
        rendered.removeFirst()
        media.removeFirst()
    }

    private companion object {
        /** About 90 s of 1024-frame blocks; far more than any audio track buffers. */
        const val MAX_ENTRIES = 4096
    }
}
