/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.audio.dsp

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

class LoopingAudioSinkTest {

    /** Takes a limited number of frames per "tick" and plays them back at the same pace. */
    private class Output {
        val samples = ArrayList<Short>()
        var room = 0
        var played = 0
        var ended = false
        var endRequested = false
        var firstTimeUs = C.TIME_UNSET
        var worstTimingUs = 0L
        var configurations = 0
        var held: ByteBuffer? = null

        val sink: AudioSink = Proxy.newProxyInstance(
            AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)
        ) { _, method, args ->
            when (method.name) {
                "handleBuffer" -> write(args!![0] as ByteBuffer, args[1] as Long)
                "getCurrentPositionUs" ->
                    if (firstTimeUs == C.TIME_UNSET) AudioSink.CURRENT_POSITION_NOT_SET
                    else firstTimeUs + played * 1_000_000L / RATE
                "playToEndOfStream" -> { endRequested = true; null }
                "isEnded" -> endRequested && played == samples.size
                "hasPendingData" -> played < samples.size
                "configure" -> { configurations++; null }
                "flush" -> {
                    samples.clear(); played = 0; firstTimeUs = C.TIME_UNSET; endRequested = false; held = null; null
                }
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    else -> null
                }
            }
        } as AudioSink

        private fun write(buffer: ByteBuffer, timeUs: Long): Boolean {
            assertTrue("a refused buffer must be offered again", held == null || held === buffer)
            if (held == null) {
                if (firstTimeUs == C.TIME_UNSET) firstTimeUs = timeUs
                worstTimingUs = maxOf(worstTimingUs, abs(firstTimeUs + samples.size * 1_000_000L / RATE - timeUs))
            }
            buffer.order(ByteOrder.nativeOrder())
            while (buffer.hasRemaining() && room > 0) {
                samples += buffer.short
                room--
            }
            held = buffer.takeIf { it.hasRemaining() }
            return held == null
        }
    }

    private val output = Output()
    private val seeks = mutableListOf<LoopRegion>()
    private var discontinuities = 0
    private lateinit var sink: LoopingAudioSink
    private val positions = ArrayList<Long>()

    @Before
    fun setUp() = build(1_000_000)

    private fun build(capacity: Long) {
        sink = LoopingAudioSink(output.sink, capacity) { seeks += it }
        sink.setListener(Proxy.newProxyInstance(
            AudioSink.Listener::class.java.classLoader, arrayOf(AudioSink.Listener::class.java)
        ) { _, method, _ -> if (method.name == "onPositionDiscontinuity") discontinuities++; null } as AudioSink.Listener)
        sink.configure(config())
        sink.setOutputStreamOffsetUs(OFFSET_US)
    }

    private fun config(): AudioSink.AudioSinkConfig = AudioSink.AudioSinkConfig.Builder(
        Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(C.ENCODING_PCM_16BIT)
            .setChannelCount(1).setSampleRate(RATE).build()
    ).build()

    /** Each frame's sample is its own index, so the output shows exactly which frames were played. */
    private inner class Track(var frame: Int, val length: Int) {
        private var buffer: ByteBuffer? = null
        private var timeUs = 0L

        fun tick(room: Int = 300) {
            output.room = room
            while (true) {
                if (buffer == null) {
                    val count = minOf(BUFFER_FRAMES, length - frame)
                    if (count <= 0) { sink.playToEndOfStream(); break }
                    val next = ByteBuffer.allocateDirect(count * 2).order(ByteOrder.nativeOrder())
                    repeat(count) { next.putShort((frame + it).toShort()) }
                    next.flip()
                    timeUs = OFFSET_US + frame * 1_000_000L / RATE
                    buffer = next
                    frame += count
                }
                if (!sink.handleBuffer(buffer!!, timeUs, 1)) break
                buffer = null
            }
            output.played = output.samples.size
            val position = sink.getCurrentPositionUs(false)
            if (position != AudioSink.CURRENT_POSITION_NOT_SET) positions += (position - OFFSET_US) * RATE / 1_000_000
        }
    }

    private fun region(start: Int, end: Int) =
        LoopRegion(start * 1_000_000L / RATE, end * 1_000_000L / RATE)

    @Test
    fun withoutRegionAudioIsUntouched() {
        val track = Track(0, 5000)
        repeat(30) { track.tick() }
        assertEquals((0 until 5000).toList(), output.samples.map { it.toInt() })
        assertTrue(sink.isEnded())
    }

    @Test
    fun repeatsExactlyBetweenAAndB() {
        sink.region = region(1000, 3000)
        val track = Track(960, 20_000) // As after a seek slightly ahead of A.
        repeat(60) { track.tick() }

        assertEquals(1000, output.samples.first().toInt())
        for ((index, sample) in output.samples.withIndex()) {
            val expected = 1000 + index % 2000
            val inSeam = index >= 2000 && index % 2000 < SEAM_FRAMES
            if (!inSeam) assertEquals("frame $index", expected, sample.toInt())
        }
        assertTrue("time must run on continuously: ${output.worstTimingUs}", output.worstTimingUs < 300)
        assertTrue(seeks.isEmpty())
        assertFalse(sink.isEnded())
    }

    @Test
    fun seamFadesFromWhatFollowsBIntoA() {
        sink.region = region(1000, 3000)
        val track = Track(960, 20_000)
        repeat(20) { track.tick() }
        val seam = output.samples.subList(2000, 2000 + SEAM_FRAMES).map { it.toInt() }
        assertEquals(3000.0, seam.first().toDouble(), 10.0) // No step from 2999.
        assertEquals(1000.0 + SEAM_FRAMES, seam.last().toDouble(), 10.0)
        assertTrue(seam.zipWithNext().all { (a, b) -> a - b in 0..80 })
    }

    @Test
    fun positionJumpsBackOnEveryPass() {
        sink.region = region(1000, 3000)
        val track = Track(960, 20_000)
        repeat(60) { track.tick() }
        assertTrue(positions.all { it in 999..3001 })
        assertEquals(positions.zipWithNext().count { (a, b) -> b < a }, discontinuities)
        assertTrue(discontinuities >= 7)
    }

    @Test
    fun clearingPlaysOnPastBWithoutAGap() {
        sink.region = region(1000, 3000)
        val track = Track(960, 20_000)
        repeat(20) { track.tick() }
        sink.region = null
        repeat(20) { track.tick() }
        val exit = output.samples.indexOfFirst { it.toInt() == 3200 }
        val after = output.samples.subList(exit - 300, output.samples.size).map { it.toInt() }
        assertEquals((2900 until 2900 + after.size).toList(), after)
        assertEquals(after.last() + 1L, positions.last())
    }

    @Test
    fun trackEndingBeforeBLoopsWhatThereIs() {
        sink.region = region(1000, 3000)
        val track = Track(960, 2500)
        repeat(30) { track.tick() }
        assertFalse(sink.isEnded())
        assertEquals(1000 + SEAM_FRAMES + 5, output.samples[1500 + SEAM_FRAMES + 5].toInt())
        assertEquals(2499, output.samples[2999].toInt())
        sink.region = null
        repeat(20) { track.tick() }
        assertEquals(2499, output.samples.last().toInt())
        assertTrue(sink.isEnded())
    }

    @Test
    fun seekWithinLoopKeepsRecording() {
        sink.region = region(1000, 3000)
        val track = Track(960, 20_000)
        repeat(20) { track.tick() }
        sink.flush()
        val resumed = Track(2000, 20_000)
        repeat(20) { resumed.tick() }
        assertEquals((2000 until 3000).toList(), output.samples.take(1000).map { it.toInt() })
        assertEquals(1500, output.samples[1500].toInt())
        assertTrue(seeks.isEmpty())
    }

    @Test
    fun formatChangeDuringTheFirstFramesDoesNotCutTheLoopShort() {
        sink.region = region(1000, 3000)
        val track = Track(960, 20_000)
        track.tick()
        track.tick()
        sink.configure(config())
        repeat(20) { track.tick() }
        assertEquals(2999, output.samples[1999].toInt())
        assertEquals(2, output.configurations)
    }

    @Test
    fun regionTooBigForMemorySeeksOnceBIsHeard() {
        build(capacity = 1000)
        sink.region = region(1000, 3000)
        val track = Track(960, 20_000)
        repeat(6) { track.tick() }
        assertTrue(seeks.isEmpty())
        repeat(6) { track.tick() }
        assertEquals(listOf(region(1000, 3000)), seeks)
        assertEquals(2999, output.samples.last().toInt())
    }

    @Test
    fun nextTrackWaitsUntilTheLoopIsOver() {
        sink.region = region(1000, 3000)
        val track = Track(960, 2500)
        // The renderer moves on to the next track without signalling the end.
        repeat(5) { output.room = 300; if (track.frame < 2500) track.tick() }
        while (track.frame < 2500) track.tick()
        track.tickUntilDrained()
        sink.handleDiscontinuity()
        sink.setOutputStreamOffsetUs(OFFSET_US + 1_000_000)
        val before = output.configurations
        sink.configure(config())
        assertEquals(before, output.configurations)
        val next = ByteBuffer.allocateDirect(200).order(ByteOrder.nativeOrder())
        repeat(100) { next.putShort(-7) }
        next.flip()
        repeat(10) { output.room = 300; assertFalse(sink.handleBuffer(next, OFFSET_US + 1_000_000, 1)) }
        sink.region = null
        repeat(20) { output.room = 300; if (next.hasRemaining()) sink.handleBuffer(next, OFFSET_US + 1_000_000, 1) }
        assertEquals(before + 1, output.configurations)
        val tail = output.samples.takeLast(101).map { it.toInt() }
        assertEquals(listOf(2499) + List(100) { -7 }, tail)
    }

    private fun Track.tickUntilDrained() {
        // Everything offered so far has been accepted once the last sample shows up.
        var guard = 0
        while (output.samples.lastOrNull()?.toInt() != 2499 && guard++ < 50) feedOnly()
    }

    private fun Track.feedOnly() {
        output.room = 300
        drainCurrent()
    }

    private fun Track.drainCurrent() {
        val field = Track::class.java.getDeclaredField("buffer").apply { isAccessible = true }
        val pending = field.get(this) as ByteBuffer? ?: return
        val time = Track::class.java.getDeclaredField("timeUs").apply { isAccessible = true }.getLong(this)
        if (sink.handleBuffer(pending, time, 1)) field.set(this, null)
    }

    private companion object {
        const val RATE = 8000
        const val OFFSET_US = 1_000_000_000_000L
        const val BUFFER_FRAMES = 160
        const val SEAM_FRAMES = 40
    }
}
