/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.widget.glance

import chromahub.rhythm.app.infrastructure.widget.glance.WidgetLayout.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLayoutTest {
    private fun layout(width: Int, height: Int, scale: Float = 1.23f) = widgetLayout(width.toFloat(), height.toFloat(), scale, true, true)

    @Test
    fun `a square widget has the cover above two lines of title`() {
        assertEquals(WidgetLayout(Kind.TALL, 74, 2, true), layout(254, 250).copy(cover = 74))
        assertTrue(layout(254, 250).cover in 70..80)
    }

    @Test
    fun `a low wide widget leaves the title enough room`() {
        val wide = layout(338, 166)
        assertEquals(Kind.WIDE, wide.kind)
        assertEquals(2, wide.titleLines)
        assertTrue(338 - 38 - wide.cover >= BUTTON_DP * 3)
    }

    @Test
    fun `a single row drops skip buttons before the title`() {
        assertEquals(BUTTON_DP * 3, layout(338, 70).controls)
        assertEquals(BUTTON_DP, layout(220, 70).controls)
        assertEquals(1, layout(220, 70).titleLines)
        assertEquals(0, layout(110, 48).titleLines)
    }

    @Test
    fun `everything fits at every size and text size`() {
        for (scale in listOf(0.85f, 1f, 1.23f, 2f)) for (width in 100..800 step 7) for (height in 48..800 step 7) {
            val it = layout(width, height, scale)
            val text = it.titleLines * TITLE_SP * scale * 1.36f + if (it.showDetails) DETAILS_SP * scale * 1.36f else 0f
            val name = "$width x $height at $scale: $it"
            when (it.kind) {
                Kind.TALL -> assertTrue(name, 24 + it.cover + text + 20 + BUTTON_DP <= height + 11)
                Kind.WIDE -> assertTrue(name, it.cover + 24 <= height && it.cover + 38 + BUTTON_DP * 3 <= width)
                Kind.ROW -> assertTrue(name, it.cover + it.controls <= width && text <= height)
            }
        }
    }
}
