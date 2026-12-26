/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.service.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedQueueTest {
    private val ids = listOf("a", "b", "c", "d")
    private fun index(saved: Int, vararg left: String) = SavedQueue.indexAfterRemoval(ids, saved, left.toSet())

    @Test
    fun `the saved song is found again after others were deleted`() {
        assertEquals(2, index(2, "a", "b", "c", "d"))
        assertEquals(1, index(2, "b", "c", "d"))
        assertEquals(0, index(2, "c"))
    }

    @Test
    fun `a deleted song gives way to the one after it`() {
        assertEquals(1, index(1, "a", "c", "d"))
        assertEquals(1, index(3, "a", "b"))
        assertNull(index(1))
    }
}
