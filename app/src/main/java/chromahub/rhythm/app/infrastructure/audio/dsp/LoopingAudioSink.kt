/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.audio.dsp

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Part of the current item to repeat, in media time. */
data class LoopRegion(val startUs: Long, val endUs: Long)

/**
 * Repeats a [region] of the audio passing through it without a gap.
 *
 * Seeking back to the start on every pass would flush the audio track and restart the decoder, which
 * is audible. Instead the decoded audio is remembered while the region plays the first time and then
 * replayed from memory, sample-accurately, with a few milliseconds of crossfade over the seam. The
 * wrapped sink just sees one continuous stream; positions are translated back to media time here.
 *
 * Regions too large to remember fall back to [onSeekToStart].
 */
@OptIn(UnstableApi::class)
class LoopingAudioSink(
    sink: AudioSink,
    private val maxCaptureBytes: Long,
    /** Called on the playback thread when the player has to seek back to the start itself. */
    private val onSeekToStart: (LoopRegion) -> Unit
) : ForwardingAudioSink(sink) {

    /** May be set from any thread. Seek to the region afterwards; clearing it needs no seek. */
    @Volatile
    var region: LoopRegion? = null

    private enum class Mode {
        /** Input goes straight through (and is recorded while inside the region). */
        PASS,

        /** End of the region reached; gathering a little more audio to crossfade the seam with. */
        COLLECT_TAIL,
        REPLAY,

        /** Loop switched off and the last pass is done; playing what [COLLECT_TAIL] took. */
        EXIT,

        /** End of a region that is not in memory; waiting for it to be heard before seeking. */
        AWAIT_SEEK
    }

    private var listener: AudioSink.Listener? = null
    private var mode = Mode.PASS
    private var activeRegion: LoopRegion? = null
    private var format: Format? = null
    private var frameBytes = 0
    private var streamOffsetUs = 0L
    private var receivedSinceFlush = false
    private var skippingLeadIn = false

    // The input buffer being worked on, and the buffer the wrapped sink has not finished with.
    private var input: ByteBuffer? = null
    private var inputStart = 0
    private var inFlight: ByteBuffer? = null
    private var inFlightTimeUs = 0L
    private var inFlightUnits = 1

    // Recording of the region.
    private val capture = PcmCapture()
    private var regionFrames = 0L
    private var captureComplete = false
    private var seam: ByteBuffer? = null
    private var tail = ByteArray(0)

    // Replay. Output time runs on continuously while media time jumps back on every pass.
    private var cursorFrame = 0L
    private var passStartUs = 0L
    private var outputShiftUs = 0L
    private var seekRequested = false
    private val timeline = ArrayDeque<Segment>()
    private var lastMediaUs = Long.MIN_VALUE

    /** Changes to the wrapped sink that belong after the loop. */
    private val deferred = mutableListOf<() -> Unit>()

    private class Segment(val outputUs: Long, val mediaUs: Long)

    private val sampleRate: Int get() = format?.sampleRate ?: 0
    private val isPcm: Boolean get() = frameBytes > 0

    override fun setListener(listener: AudioSink.Listener) {
        this.listener = listener
        super.setListener(listener)
    }

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        afterLoop {
            val next = audioSinkConfig.format
            val pcm = MimeTypes.AUDIO_RAW == next.sampleMimeType && Util.isEncodingLinearPcm(next.pcmEncoding)
            val previous = format
            if (previous == null || previous.pcmEncoding != next.pcmEncoding ||
                previous.sampleRate != next.sampleRate || previous.channelCount != next.channelCount
            ) {
                clearCapture()
            }
            format = next
            frameBytes = if (pcm) Util.getPcmFrameSize(next.pcmEncoding, next.channelCount) else 0
            super.configure(audioSinkConfig)
        }
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        if (outputStreamOffsetUs != streamOffsetUs) closeRegionAtEndOfInput()
        afterLoop {
            streamOffsetUs = outputStreamOffsetUs
            super.setOutputStreamOffsetUs(outputStreamOffsetUs)
        }
    }

    override fun handleDiscontinuity() {
        closeRegionAtEndOfInput()
        afterLoop { super.handleDiscontinuity() }
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (!isPcm) return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        while (true) {
            if (!finishInFlight()) return false
            when (mode) {
                Mode.PASS -> {
                    if (input === buffer && !buffer.hasRemaining()) {
                        input = null
                        return true
                    }
                    if (input !== buffer) {
                        input = buffer
                        inputStart = buffer.position()
                        adoptRegion()
                    }
                    val timeUs = presentationTimeUs + framesToUs(((buffer.position() - inputStart) / frameBytes).toLong())
                    passInput(buffer, timeUs, encodedAccessUnitCount)
                }
                Mode.COLLECT_TAIL -> {
                    input = null
                    collectTail(buffer)
                    if (tail.size >= seamFrames() * frameBytes) startReplay()
                    return true
                }
                Mode.REPLAY -> if (!replay()) return false
                Mode.EXIT -> leaveLoop()
                Mode.AWAIT_SEEK -> {
                    if (region != activeRegion) {
                        mode = Mode.PASS
                        activeRegion = null
                        // Carry on with the rest of the buffer we stopped in.
                        continue
                    }
                    requestSeekWhenHeard()
                    return false
                }
            }
        }
    }

    /** Hands the next stretch of [buffer], up to a region boundary, to the wrapped sink. */
    private fun passInput(buffer: ByteBuffer, timeUs: Long, units: Int) {
        val region = activeRegion
        val frames = buffer.remaining() / frameBytes
        val firstAfterFlush = !receivedSinceFlush
        receivedSinceFlush = true
        if (region == null) {
            submit(buffer, timeUs, units)
            return
        }
        val mediaUs = timeUs - streamOffsetUs
        val toStart = usToFrames(region.startUs - mediaUs)
        // Once recording, count frames: container timestamps are not always sample-accurate.
        val toEnd = if (recording) regionFrames - capture.frames else usToFrames(region.endUs - mediaUs)

        if (toStart > 0) {
            // The player seeks a touch early so that no audio is missing at the start.
            if ((firstAfterFlush || skippingLeadIn) && region.startUs - mediaUs <= 2 * LEAD_IN_US) {
                skippingLeadIn = true
                buffer.position(buffer.position() + min(toStart, frames.toLong()).toInt() * frameBytes)
                return
            }
            submitFrames(buffer, min(toStart, frames.toLong()).toInt(), timeUs, units)
            return
        }
        skippingLeadIn = false
        if (toEnd <= 0) {
            if (inRegion) endOfRegion(timeUs) else submit(buffer, timeUs, units)
            return
        }
        inRegion = true
        if (!captureComplete && !recording && -toStart <= usToFrames(START_TOLERANCE_US)) {
            regionFrames = toEnd
            recording = regionFrames * frameBytes <= maxCaptureBytes
        }
        val count = min(toEnd, frames.toLong()).toInt()
        if (recording) {
            capture.append(buffer, count * frameBytes)
            captureComplete = capture.frames == regionFrames
        }
        submitFrames(buffer, count, timeUs, units)
    }

    /** Whether audio from inside the region went through since the last flush. */
    private var inRegion = false

    /** Whether this pass is the one being recorded; stays set until its end. */
    private var recording = false

    private fun endOfRegion(timeUs: Long) {
        inRegion = false
        recording = false
        regionEndTimeUs = timeUs
        if (captureComplete) {
            tail = ByteArray(0)
            if (seam == null) mode = Mode.COLLECT_TAIL else startReplay()
        } else {
            seekRequested = false
            mode = Mode.AWAIT_SEEK
        }
    }

    /** Renderer time of the first input frame after the region. */
    private var regionEndTimeUs = 0L

    private fun collectTail(buffer: ByteBuffer) {
        val grown = tail.copyOf(tail.size + buffer.remaining())
        buffer.get(grown, tail.size, buffer.remaining())
        tail = grown
    }

    private fun startReplay() {
        if (seam == null) seam = buildSeam()
        mode = Mode.REPLAY
        cursorFrame = 0
        passStartUs = regionEndTimeUs + outputShiftUs
        markJump(passStartUs, regionStartTimeUs())
    }

    private fun regionStartTimeUs() = regionEndTimeUs - framesToUs(regionFrames)

    /** Returns false when the wrapped sink is full, true once the loop is over. */
    private fun replay(): Boolean {
        while (finishInFlight()) {
            if (cursorFrame >= regionFrames) {
                passStartUs += framesToUs(regionFrames)
                if (region != activeRegion) {
                    mode = Mode.EXIT
                    return true
                }
                cursorFrame = 0
                markJump(passStartUs, regionStartTimeUs())
            }
            val seam = seam!!
            val seamLength = seam.capacity() / frameBytes
            val chunk = if (cursorFrame < seamLength) {
                seam.duplicate().order(ByteOrder.nativeOrder()).apply { position((cursorFrame * frameBytes).toInt()) }
            } else {
                capture.slice(cursorFrame * frameBytes, CHUNK_FRAMES * frameBytes)
            }
            val timeUs = passStartUs + framesToUs(cursorFrame)
            cursorFrame += chunk.remaining() / frameBytes
            hold(chunk, timeUs, 1)
        }
        return false
    }

    private fun leaveLoop() {
        outputShiftUs = passStartUs - regionEndTimeUs
        markJump(passStartUs, regionEndTimeUs)
        val rest = tail
        activeRegion = null
        clearCapture()
        mode = Mode.PASS
        // Finish what belongs to the old stream before letting the next one in.
        if (rest.isNotEmpty()) {
            val buffer = ByteBuffer.allocateDirect(rest.size).order(ByteOrder.nativeOrder())
            buffer.put(rest)
            buffer.flip()
            hold(buffer, regionEndTimeUs + outputShiftUs, 1)
        }
        if (deferred.isNotEmpty()) deferredAfterInFlight = true
        runDeferredIfReady()
    }

    private var deferredAfterInFlight = false

    private fun runDeferredIfReady() {
        if (!deferredAfterInFlight || inFlight != null) return
        deferredAfterInFlight = false
        val actions = deferred.toList()
        deferred.clear()
        actions.forEach { it() }
    }

    /**
     * Runs [action] now, unless a loop is replaying: then it is about audio that comes after it.
     */
    private fun afterLoop(action: () -> Unit) {
        if (mode == Mode.PASS && deferred.isEmpty()) action() else deferred += action
    }

    /** The track ended (or the next one began) before the end of the region: loop what there is. */
    private fun closeRegionAtEndOfInput() {
        val region = activeRegion ?: return
        if (region != this.region) return
        if (mode == Mode.PASS && inRegion && (captureComplete || capture.frames >= usToFrames(MIN_REGION_US))) {
            regionFrames = capture.frames
            captureComplete = true
            inRegion = false
            recording = false
            regionEndTimeUs = region.startUs + streamOffsetUs + framesToUs(regionFrames)
            tail = ByteArray(0)
            startReplay()
        } else if (mode == Mode.COLLECT_TAIL) {
            startReplay()
        }
    }

    override fun playToEndOfStream() {
        if (!isPcm) {
            super.playToEndOfStream()
            return
        }
        closeRegionAtEndOfInput()
        while (finishInFlight()) {
            when (mode) {
                Mode.PASS -> {
                    super.playToEndOfStream()
                    return
                }
                Mode.REPLAY -> if (!replay()) return
                Mode.EXIT -> leaveLoop()
                Mode.COLLECT_TAIL -> startReplay()
                Mode.AWAIT_SEEK -> {
                    if (region == activeRegion) {
                        requestSeekWhenHeard()
                        return
                    }
                    mode = Mode.PASS
                    activeRegion = null
                }
            }
        }
    }

    override fun isEnded(): Boolean = mode == Mode.PASS && inFlight == null && super.isEnded()

    private fun requestSeekWhenHeard() {
        val region = activeRegion ?: return
        if (seekRequested) return
        val heardUs = super.getCurrentPositionUs(false)
        if (!super.hasPendingData() ||
            (heardUs != AudioSink.CURRENT_POSITION_NOT_SET && heardUs >= regionEndTimeUs + outputShiftUs - SEEK_AHEAD_US)
        ) {
            seekRequested = true
            onSeekToStart(region)
        }
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val outputUs = super.getCurrentPositionUs(sourceEnded)
        if (outputUs == AudioSink.CURRENT_POSITION_NOT_SET) return outputUs
        while (timeline.size > 1 && timeline[1].outputUs <= outputUs) timeline.removeFirst()
        val segment = timeline.firstOrNull()?.takeIf { it.outputUs <= outputUs }
        val mediaUs = if (segment == null) outputUs - shiftBeforeTimeline else segment.mediaUs + (outputUs - segment.outputUs)
        // The renderer ignores backward movement unless told to expect it.
        if (mediaUs + BACKWARD_TOLERANCE_US < lastMediaUs) listener?.onPositionDiscontinuity()
        lastMediaUs = mediaUs
        return mediaUs
    }

    /** Offset that applied to output older than the first entry of [timeline]. */
    private var shiftBeforeTimeline = 0L

    private fun markJump(outputUs: Long, mediaUs: Long) {
        if (timeline.isEmpty()) shiftBeforeTimeline = outputShiftUs
        timeline.addLast(Segment(outputUs, mediaUs))
    }

    override fun flush() {
        super.flush()
        input = null
        inFlight = null
        mode = Mode.PASS
        outputShiftUs = 0L
        shiftBeforeTimeline = 0L
        seekRequested = false
        receivedSinceFlush = false
        skippingLeadIn = false
        inRegion = false
        recording = false
        timeline.clear()
        lastMediaUs = Long.MIN_VALUE
        if (!captureComplete) clearCapture()
        deferredAfterInFlight = deferred.isNotEmpty()
        runDeferredIfReady()
        adoptRegion()
    }

    override fun reset() {
        deferred.clear()
        deferredAfterInFlight = false
        flush()
        clearCapture()
        activeRegion = null
        super.reset()
    }

    private fun adoptRegion() {
        val next = region
        if (next == activeRegion) return
        activeRegion = next
        clearCapture()
        if (next != null) regionFrames = usToFrames(next.endUs - next.startUs)
    }

    private fun clearCapture() {
        capture.clear()
        recording = false
        captureComplete = false
        seam = null
        tail = ByteArray(0)
        activeRegion?.let { regionFrames = usToFrames(it.endUs - it.startUs) }
    }

    // --- Feeding the wrapped sink ---

    private fun submitFrames(buffer: ByteBuffer, frames: Int, timeUs: Long, units: Int) {
        if (frames * frameBytes == buffer.remaining()) {
            submit(buffer, timeUs, units)
            return
        }
        val part = buffer.duplicate().order(buffer.order())
        part.limit(part.position() + frames * frameBytes)
        buffer.position(part.limit())
        submit(part, timeUs, units)
    }

    private fun submit(buffer: ByteBuffer, timeUs: Long, units: Int) = hold(buffer, timeUs + outputShiftUs, units)

    private fun hold(buffer: ByteBuffer, outputTimeUs: Long, units: Int) {
        inFlight = buffer
        inFlightTimeUs = outputTimeUs
        inFlightUnits = units
    }

    /** The wrapped sink must be offered the same buffer until it has taken all of it. */
    private fun finishInFlight(): Boolean {
        val buffer = inFlight ?: return true
        if (!super.handleBuffer(buffer, inFlightTimeUs, inFlightUnits)) return false
        buffer.position(buffer.limit())
        inFlight = null
        runDeferredIfReady()
        return true
    }

    // --- Audio helpers ---

    private fun framesToUs(frames: Long): Long = (frames * MICROS.toDouble() / sampleRate).roundToLong()
    private fun usToFrames(us: Long): Long = (us * sampleRate.toDouble() / MICROS).roundToLong()
    private fun seamFrames(): Int = min((SEAM_US * sampleRate / MICROS), regionFrames / 2).toInt()

    /** The region's first few milliseconds, faded in over the audio that follows the region. */
    private fun buildSeam(): ByteBuffer {
        val frames = seamFrames()
        val channels = format!!.channelCount
        val encoding = format!!.pcmEncoding
        val bytesPerSample = frameBytes / channels
        val head = capture.slice(0, frames * frameBytes)
        val out = ByteBuffer.allocateDirect(frames * frameBytes).order(ByteOrder.nativeOrder())
        val after = ByteBuffer.wrap(tail).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val gain = 0.5 - 0.5 * cos(PI * (i + 0.5) / frames)
            for (c in 0 until channels) {
                val at = (i * channels + c) * bytesPerSample
                val from = if (at + bytesPerSample <= tail.size) readSample(after, at, encoding) else 0.0
                writeSample(out, at, encoding, from * (1 - gain) + readSample(head, head.position() + at, encoding) * gain)
            }
        }
        return out
    }

    private fun readSample(buffer: ByteBuffer, at: Int, encoding: Int): Double = when (encoding) {
        C.ENCODING_PCM_16BIT -> buffer.getShort(at).toDouble()
        C.ENCODING_PCM_FLOAT -> buffer.getFloat(at).toDouble()
        C.ENCODING_PCM_32BIT -> buffer.getInt(at).toDouble()
        C.ENCODING_PCM_24BIT ->
            ((buffer.get(at).toInt() and 0xff) or ((buffer.get(at + 1).toInt() and 0xff) shl 8) or (buffer.get(at + 2).toInt() shl 16)).toDouble()
        else -> 0.0
    }

    private fun writeSample(buffer: ByteBuffer, at: Int, encoding: Int, value: Double) {
        when (encoding) {
            C.ENCODING_PCM_16BIT -> buffer.putShort(at, value.roundToInt().toShort())
            C.ENCODING_PCM_FLOAT -> buffer.putFloat(at, value.toFloat())
            C.ENCODING_PCM_32BIT -> buffer.putInt(at, value.roundToInt())
            C.ENCODING_PCM_24BIT -> {
                val sample = value.roundToInt()
                buffer.put(at, sample.toByte())
                buffer.put(at + 1, (sample shr 8).toByte())
                buffer.put(at + 2, (sample shr 16).toByte())
            }
        }
    }

    /** Append-only recording kept in blocks, so growing it never copies. */
    private inner class PcmCapture {
        private val blocks = ArrayList<ByteBuffer>()
        private var bytes = 0L
        val frames: Long get() = if (frameBytes == 0) 0 else bytes / frameBytes
        private val blockBytes: Int get() = BLOCK_FRAMES * frameBytes

        fun append(source: ByteBuffer, count: Int) {
            val from = source.duplicate()
            var left = count
            while (left > 0) {
                val offset = (bytes % blockBytes).toInt()
                if (offset == 0) blocks += ByteBuffer.allocateDirect(blockBytes).order(ByteOrder.nativeOrder())
                val size = min(left, blockBytes - offset)
                from.limit(from.position() + size)
                blocks.last().duplicate().apply { position(offset) }.put(from)
                bytes += size
                left -= size
            }
        }

        /** Up to [maxBytes] from [at]; fewer at the end of a block or of the recording. */
        fun slice(at: Long, maxBytes: Int): ByteBuffer {
            val offset = (at % blockBytes).toInt()
            val size = min(min(maxBytes, blockBytes - offset).toLong(), regionFrames * frameBytes - at).toInt()
            return blocks[(at / blockBytes).toInt()].duplicate().order(ByteOrder.nativeOrder()).apply {
                position(offset)
                limit(offset + size)
            }
        }

        fun clear() {
            blocks.clear()
            bytes = 0L
        }
    }

    companion object {
        /** How early the player should seek so that the first frame of the region is not missed. */
        const val LEAD_IN_US = 80_000L
        const val MIN_REGION_US = 50_000L

        private const val MICROS = 1_000_000L
        private const val SEAM_US = 5_000L
        private const val START_TOLERANCE_US = 30_000L
        private const val SEEK_AHEAD_US = 30_000L
        private const val BACKWARD_TOLERANCE_US = 20_000L
        private const val CHUNK_FRAMES = 1024
        private const val BLOCK_FRAMES = 65_536
    }
}
