/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.infrastructure.service.player

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The A and B points set on a song. The loop runs once both are there. */
data class AbLoop(val mediaId: String, val startMs: Long?, val endMs: Long?) {
    val isComplete: Boolean get() = startMs != null && endMs != null

    fun contains(positionMs: Long): Boolean = startMs != null && endMs != null && positionMs in startMs until endMs

    /**
     * Position within the loop. A controller extrapolates the position between updates and so runs
     * past B for a moment on every pass.
     */
    fun wrap(positionMs: Long): Long {
        if (startMs == null || endMs == null || positionMs < endMs) return positionMs
        return startMs + (positionMs - startMs) % (endMs - startMs)
    }
}

/** Shares the loop between the UI and the player engine. */
object AbLoopController {
    const val MIN_LENGTH_MS = 100L

    private val _loop = MutableStateFlow<AbLoop?>(null)
    val loop: StateFlow<AbLoop?> = _loop.asStateFlow()

    val isLooping: Boolean get() = _loop.value?.isComplete == true

    fun setStart(mediaId: String, positionMs: Long, durationMs: Long) {
        val end = _loop.value?.takeIf { it.mediaId == mediaId }?.endMs
        val start = positionMs.coerceIn(0L, (durationMs - MIN_LENGTH_MS).coerceAtLeast(0L))
        // An A placed at or after B starts a new loop.
        _loop.value = AbLoop(mediaId, start, end?.takeIf { it - start >= MIN_LENGTH_MS })
    }

    fun setEnd(mediaId: String, positionMs: Long, durationMs: Long) {
        // Without an A the loop starts at the beginning of the song.
        val start = _loop.value?.takeIf { it.mediaId == mediaId }?.startMs ?: 0L
        val end = positionMs.coerceAtMost(durationMs)
        if (end < MIN_LENGTH_MS) return
        _loop.value = AbLoop(mediaId, if (end - start >= MIN_LENGTH_MS) start else 0L, end)
    }

    fun clear() {
        _loop.value = null
    }

    /** Drops a loop that belongs to another song. */
    fun onSongChanged(mediaId: String?) {
        if (_loop.value?.mediaId != mediaId) clear()
    }
}
