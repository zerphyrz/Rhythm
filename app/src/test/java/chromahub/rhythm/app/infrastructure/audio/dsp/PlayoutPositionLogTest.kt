/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.audio.dsp

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayoutPositionLogTest {
    @Test
    fun followsTheTempoEachFrameWasRenderedWith() {
        val log = PlayoutPositionLog()
        log.add(1000, 1000.0) // normal speed
        log.add(2000, 1500.0) // then half speed
        log.add(3000, 3500.0) // then double speed
        assertEquals(500.0, log.mediaFrameAt(500, 2.0), 1e-6)
        assertEquals(1250.0, log.mediaFrameAt(1500, 2.0), 1e-6)
        assertEquals(2500.0, log.mediaFrameAt(2500, 2.0), 1e-6)
        assertEquals(3700.0, log.mediaFrameAt(3100, 2.0), 1e-6)
    }

    @Test
    fun startsAtZero() {
        assertEquals(0.0, PlayoutPositionLog().mediaFrameAt(0, 1.0), 0.0)
    }
}
