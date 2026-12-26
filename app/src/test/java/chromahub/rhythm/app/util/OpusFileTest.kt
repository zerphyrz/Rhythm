/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.util

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reads a real Opus file: one second of a 440 Hz tone, stereo, with tags. */
class OpusFileTest {
    private val file = File(requireNotNull(javaClass.getResource("/audio/tone.opus")).toURI())

    @Test
    fun `opus files are recognised`() {
        val header = requireNotNull(file.inputStream().use { AudioHeaderInspector.inspect(it, file.length()) })
        assertEquals("Opus", header.codec)
        assertEquals(48_000, header.sampleRateHz)
        assertEquals(2, header.channelCount)
    }

    @Test
    fun `opus tags are read`() {
        assertEquals("ZeroMix", MetadataHeuristics.extractArtistFromVorbisCommentTags(file.path))
        val tags = requireNotNull(MetadataHeuristics.extractVorbisCommentEntriesFromOgg(file.path))
        assertTrue(tags.toString(), tags.any { it.first == "TITLE" && it.second == "Opus tone" })
    }
}
