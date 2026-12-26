/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.widget.glance

/** Value of the "widget theme" setting for the default black widget. */
const val WIDGET_THEME_BLACK = 4

internal const val TITLE_SP = 19
internal const val DETAILS_SP = 15
internal const val BUTTON_DP = 40
private const val MAX_COVER_DP = 220
private const val MIN_COVER_DP = 36

/** What fits in a music widget. Sizes are in dp; a [cover] or [titleLines] of 0 leaves it out. */
internal data class WidgetLayout(
    val kind: Kind,
    val cover: Int,
    val titleLines: Int,
    val showDetails: Boolean,
    /** Width of the buttons in a [Kind.ROW]. */
    val controls: Int = BUTTON_DP * 3
) {
    enum class Kind { TALL, WIDE, ROW }
}

internal fun widgetLayout(width: Float, height: Float, fontScale: Float, cover: Boolean, details: Boolean): WidgetLayout {
    val line = TITLE_SP * fontScale * 1.36f
    val detailsLine = if (details) DETAILS_SP * fontScale * 1.36f else 0f
    fun coverFor(space: Float) = if (cover && space >= MIN_COVER_DP) space.toInt().coerceAtMost(MAX_COVER_DP) else 0

    if (height < 100) {
        val square = coverFor(minOf(height - 16, width - 28 - BUTTON_DP, 64f))
        // The song needs room for a few words, so the skip buttons go first.
        val controls = if (width - 40 - square - BUTTON_DP * 3 >= 70) BUTTON_DP * 3 else BUTTON_DP
        val text = width - 40 - square - controls >= 60 && height - 8 >= line
        return WidgetLayout(WidgetLayout.Kind.ROW, square, if (text) 1 else 0, details && text && height - 8 >= line + detailsLine, controls)
    }
    if (width >= 260 && height < 200) {
        val rest = height - 24 - BUTTON_DP - 6 - detailsLine
        val square = coverFor(minOf(height - 24, width - 38 - BUTTON_DP * 3))
        return WidgetLayout(WidgetLayout.Kind.WIDE, square, (rest / line).toInt().coerceIn(1, 2), details)
    }
    val fixed = 24 + BUTTON_DP + 20 + detailsLine
    val lines = if (height - fixed - line * 2 >= 64) 2 else if (height - fixed + 10 >= line) 1 else 0
    val square = coverFor(minOf(height - fixed - line * lines, width - 32))
    // The cover says more than the artist where only one of them fits.
    if (square == 0 && lines > 0 && details) return widgetLayout(width, height, fontScale, cover, details = false).let { less ->
        if (less.cover > 0) less else WidgetLayout(WidgetLayout.Kind.TALL, 0, lines, true)
    }
    return WidgetLayout(WidgetLayout.Kind.TALL, square, lines, details && lines > 0)
}
