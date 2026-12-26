/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package chromahub.rhythm.app.features.zeromix

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

private val HandleWidth = 33.dp
private val HandleHeight = 54.dp
private const val HIDE_AFTER_MS = 1500L

/** What the handle needs to know about a list or a grid, in items. */
private interface Scrollable {
    val scrolling: Boolean
    val total: Int
    val visible: Int
    /** First item on screen, plus the part of it that is scrolled off. */
    val first: Float
    val atEnd: Boolean
    fun jump(item: Float)
}

private class ListScrollable(private val state: LazyListState) : Scrollable {
    override val scrolling get() = state.isScrollInProgress
    override val total get() = state.layoutInfo.totalItemsCount
    override val visible get() = state.layoutInfo.visibleItemsInfo.size
    override val first get() = state.firstVisibleItemIndex + scrolledPart(state.firstVisibleItemScrollOffset, height())
    override val atEnd get() = !state.canScrollForward
    override fun jump(item: Float) = state.requestScrollToItem(item.toInt(), ((item - item.toInt()) * height()).roundToInt())
    private fun height() = state.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0
}

private class GridScrollable(private val state: LazyGridState) : Scrollable {
    override val scrolling get() = state.isScrollInProgress
    override val total get() = state.layoutInfo.totalItemsCount
    override val visible get() = state.layoutInfo.visibleItemsInfo.size
    override val first get() = state.firstVisibleItemIndex + columns() * scrolledPart(state.firstVisibleItemScrollOffset, height())
    override val atEnd get() = !state.canScrollForward
    override fun jump(item: Float) {
        val columns = columns()
        // The search bar is the first item and fills a line of its own.
        val line = ((item - 1) / columns).coerceAtLeast(0f)
        val index = if (item < 1) 0 else 1 + line.toInt() * columns
        val part = if (item < 1) item else line - line.toInt()
        state.requestScrollToItem(index, (part * height()).roundToInt())
    }
    private fun height() = state.layoutInfo.visibleItemsInfo.lastOrNull()?.size?.height ?: 0
    private fun columns() = (state.layoutInfo.visibleItemsInfo.maxOfOrNull { it.column } ?: 0) + 1
}

private fun scrolledPart(offset: Int, size: Int) = if (size > 0) (offset / size.toFloat()).coerceIn(0f, 1f) else 0f

@Composable
internal fun WithScrollHandle(state: LazyListState, content: @Composable () -> Unit) =
    WithScrollHandle(remember(state) { ListScrollable(state) }, content)

@Composable
internal fun WithScrollHandle(state: LazyGridState, content: @Composable () -> Unit) =
    WithScrollHandle(remember(state) { GridScrollable(state) }, content)

/** Adds a handle at the edge that appears while scrolling and can be dragged through a long list. */
@Composable
private fun WithScrollHandle(list: Scrollable, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        content()
        val padding = listPadding()
        BoxWithConstraints(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding())
                .fillMaxHeight()
                .width(HandleWidth)
        ) {
            val track = with(LocalDensity.current) { (maxHeight - HandleHeight).toPx() }.coerceAtLeast(1f)
            // Set while the handle is held, so that it follows the finger and not the list.
            var held by remember(list) { mutableStateOf<Float?>(null) }
            val long by remember(list) { derivedStateOf { list.visible > 0 && list.total > list.visible * 2 } }
            var shown by remember(list) { mutableStateOf(false) }
            val active = long && (list.scrolling || held != null)
            LaunchedEffect(active) {
                if (active) {
                    shown = true
                } else {
                    delay(HIDE_AFTER_MS)
                    shown = false
                }
            }
            fun position(): Float = held ?: if (list.atEnd) 1f else (list.first / (list.total - list.visible).coerceAtLeast(1)).coerceIn(0f, 1f)

            AnimatedVisibility(
                visible = shown && long,
                modifier = Modifier.offset { IntOffset(0, (position() * track).roundToInt()) },
                enter = slideInHorizontally(tween(120)) { it } + fadeIn(tween(120)),
                exit = slideOutHorizontally(tween(200)) { it } + fadeOut(tween(200))
            ) {
                val arrows = MaterialTheme.colorScheme.primary
                Box(
                    Modifier
                        .size(HandleWidth, HandleHeight)
                        .systemGestureExclusion()
                        .clip(RoundedCornerShape(topStart = HandleHeight / 2, bottomStart = HandleHeight / 2))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .pointerInput(list, track) {
                            detectVerticalDragGestures(
                                onDragStart = { held = position() },
                                onDragEnd = { held = null },
                                onDragCancel = { held = null }
                            ) { change, amount ->
                                change.consume()
                                val to = ((held ?: position()) + amount / track).coerceIn(0f, 1f)
                                held = to
                                list.jump(if (to == 1f) list.total - 1f else to * (list.total - list.visible).coerceAtLeast(1))
                            }
                        }
                        .drawBehind {
                            val x = size.width - 10.dp.toPx()
                            val half = 5.5.dp.toPx()
                            for (up in listOf(-1f, 1f)) {
                                val base = center.y + up * 4.dp.toPx()
                                drawPath(
                                    Path().apply {
                                        moveTo(x - half, base)
                                        lineTo(x + half, base)
                                        lineTo(x, base + up * half)
                                        close()
                                    },
                                    arrows
                                )
                            }
                        }
                )
            }
        }
    }
}

/** The tab that was tapped while it was already open. */
internal val tabTappedAgain = MutableSharedFlow<ZeroMixTab>(extraBufferCapacity = 1)

@Composable
internal fun ScrollToTopOnTap(tab: ZeroMixTab, state: LazyListState) = OnTapAgain(tab, state) {
    if (state.firstVisibleItemIndex > NEAR_TOP) state.scrollToItem(NEAR_TOP)
    state.animateScrollToItem(0)
}

@Composable
internal fun ScrollToTopOnTap(tab: ZeroMixTab, state: LazyGridState) = OnTapAgain(tab, state) {
    if (state.firstVisibleItemIndex > NEAR_TOP) state.scrollToItem(NEAR_TOP)
    state.animateScrollToItem(0)
}

/** From further away than this many items the list jumps first, so that it is never a long ride. */
private const val NEAR_TOP = 12

@Composable
private fun OnTapAgain(tab: ZeroMixTab, state: Any, scroll: suspend () -> Unit) {
    LaunchedEffect(tab, state) {
        tabTappedAgain.collectLatest { if (it == tab) scroll() }
    }
}
