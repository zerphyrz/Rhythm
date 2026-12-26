/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import android.media.AudioFormat
import chromahub.rhythm.app.shared.data.model.FolderNode
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZeroMixLogicTest {

    @Test
    fun `slider ends and middle match the documented tempo range`() {
        assertEquals(25, SpeedChangerScale.tempoAt(0f))
        assertEquals(100, SpeedChangerScale.tempoAt(0.5f))
        assertEquals(300, SpeedChangerScale.tempoAt(1f))
    }

    @Test
    fun `every tempo survives a trip through the slider`() {
        for (percent in SpeedChangerScale.MIN_TEMPO..SpeedChangerScale.MAX_TEMPO) {
            assertEquals(percent, SpeedChangerScale.tempoAt(SpeedChangerScale.tempoPosition(percent.toFloat())))
        }
    }

    @Test
    fun `every hundredth of a semitone survives the slider and the playback factor`() {
        for (cents in -1200..1200) {
            val semitones = cents / 100f
            assertEquals(semitones, SpeedChangerScale.semitonesAt(SpeedChangerScale.semitonesPosition(semitones)), 0.001f)
            assertEquals(semitones, SpeedChangerScale.semitones(SpeedChangerScale.pitchFactor(semitones)), 0.001f)
        }
        assertEquals(2f, SpeedChangerScale.pitchFactor(12f), 0.0001f)
        assertEquals(0.5f, SpeedChangerScale.pitchFactor(-12f), 0.0001f)
    }

    @Test
    fun `slider snaps to the original only when close`() {
        assertEquals(0.5f, SpeedChangerScale.snap(0.505f), 0f)
        assertEquals(0.52f, SpeedChangerScale.snap(0.52f), 0f)
    }

    @Test
    fun `peak collector keeps the loudest sample of each bin and grows past the expected length`() {
        val collector = PeakCollector(durationMs = 100)
        collector.add(10_000, 0.2f)
        collector.add(20_000, 0.8f)
        collector.add(30_000, 0.1f)
        collector.add(1_000_000, 1f)
        val waveform = collector.snapshot()
        assertEquals(21, waveform.decodedBins)
        assertEquals(0.8f, waveform.peak(0), 0.01f)
        assertEquals(0f, waveform.peak(1), 0f)
        assertEquals(1f, waveform.peak(20), 0f)
        assertEquals(0f, waveform.peak(21), 0f)
    }

    @Test
    fun `sample layouts read the same level from every encoding`() {
        fun level(encoding: Int, bytes: Int, write: ByteBuffer.() -> Unit): Float {
            val buffer = ByteBuffer.allocate(bytes).order(ByteOrder.nativeOrder()).apply(write)
            buffer.flip()
            val collector = PeakCollector(50)
            PcmLayout(encoding, channels = 2, sampleRate = 48_000).collect(buffer, 0, collector)
            return collector.snapshot().peak(0)
        }
        assertEquals(0.5f, level(AudioFormat.ENCODING_PCM_16BIT, 4) { putShort(0); putShort(-16_384) }, 0.01f)
        assertEquals(0.5f, level(AudioFormat.ENCODING_PCM_FLOAT, 8) { putFloat(0f); putFloat(0.5f) }, 0.01f)
        assertEquals(0.5f, level(AudioFormat.ENCODING_PCM_8BIT, 2) { put(128.toByte()); put(192.toByte()) }, 0.01f)
        assertEquals(0.5f, level(21, 6) { put(ByteArray(5)); put(64) }, 0.01f)
        assertEquals(0.5f, level(22, 8) { putInt(0); putInt(1 shl 30) }, 0.01f)
    }

    @Test
    fun `colour codes need six hex digits`() {
        assertEquals(0xFFFF1744.toInt(), parseHexColor("#FF1744"))
        assertEquals(0xFF00BCD4.toInt(), parseHexColor(" 00bcd4 "))
        listOf("", "#FFF", "-12345", "+12345", "GG0000", "#FF17441").forEach { assertNull(it, parseHexColor(it)) }
    }

    @Test
    fun `folders open at the first real choice`() {
        val music = FolderNode("Music", "/storage/emulated/0/Music", subFolders = mapOf("A" to FolderNode("A", "a"), "B" to FolderNode("B", "b")))
        val root = listOf("0", "emulated", "storage").fold(music) { child, name -> FolderNode(name, name, subFolders = mapOf(child.name to child)) }
        assertEquals("Music", root.firstBranch().name)
        assertEquals("empty", FolderNode("empty", "").firstBranch().name)
    }

    @Test
    fun `times`() {
        assertEquals("03:05", formatTrackTime(185_900))
        assertEquals("1:01:01", formatTrackTime(3_661_000))
        assertEquals("03:05.9", formatPreciseTime(185_900))
    }
}
