package com.justagallery.app.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Two-finger pinch steps the grid between 2 and 6 columns. Scrolling is never blocked. */
@Composable
fun Modifier.pinchColumns(columns: Int, onChange: (Int) -> Unit): Modifier {
    val current by rememberUpdatedState(columns)
    val change by rememberUpdatedState(onChange)
    return pointerInput(Unit) {
        awaitEachGesture {
            // Watched before the grid sees the touch, and never consumed, so scrolling still works
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var scale = 1f
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2) {
                    scale *= event.calculateZoom()
                    val base = if (current == 0) 4 else current
                    if (scale > 1.3f) { change((base - 1).coerceAtLeast(2)); scale = 1f }
                    else if (scale < 0.77f) { change((base + 1).coerceAtMost(6)); scale = 1f }
                }
            } while (event.changes.any { it.pressed })
        }
    }
}

/** The month under the finger and the handle's height on screen, for the glass bubble drawn by the caller. */
class ScrubBubble(val label: String, val y: Float)

/**
 * A handle on the right edge. Grab it to jump through the library; a pill shows the month you are over.
 * [timeline] holds the first grid index and the title of each month.
 */
@Composable
fun Modifier.timelineScrubber(
    state: LazyGridState, timeline: List<Pair<Int, String>>, total: Int, onBubble: (ScrubBubble?) -> Unit
): Modifier = timelineScrubber({ state.firstVisibleItemIndex }, { state.isScrollInProgress },
    { state.scrollToItem(it) }, timeline, total, onBubble)

/** The same handle for the staggered (masonry) grid. */
@Composable
fun Modifier.timelineScrubber(
    state: androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState, timeline: List<Pair<Int, String>>,
    total: Int, onBubble: (ScrubBubble?) -> Unit
): Modifier = timelineScrubber({ state.firstVisibleItemIndex }, { state.isScrollInProgress },
    { state.scrollToItem(it) }, timeline, total, onBubble)

@Composable
private fun Modifier.timelineScrubber(
    firstIndex: () -> Int, scrolling: () -> Boolean, scrollTo: suspend (Int) -> Unit,
    timeline: List<Pair<Int, String>>, total: Int, onBubble: (ScrubBubble?) -> Unit
): Modifier {
    val scope = rememberCoroutineScope()
    val months by rememberUpdatedState(timeline)
    val bubble by rememberUpdatedState(onBubble)
    var rootTop by remember { mutableFloatStateOf(0f) }
    DisposableEffect(Unit) { onDispose { bubble(null) } }
    var dragFraction by remember { mutableFloatStateOf(-1f) } // -1 means not dragging
    val handle = MaterialTheme.colorScheme.primary
    return onGloballyPositioned { rootTop = it.positionInRoot().y }.pointerInput(total) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (total < 60) return@awaitEachGesture
            val height = size.height.toFloat()
            val handleHeight = 56.dp.toPx()
            val top = firstIndex().toFloat() / (total - 1).coerceAtLeast(1) * (height - handleHeight)
            val onHandle = down.position.x > size.width - 48.dp.toPx() &&
                down.position.y in (top - 12.dp.toPx())..(top + handleHeight + 12.dp.toPx())
            if (!onHandle) return@awaitEachGesture
            down.consume()
            fun jump(y: Float) {
                val fraction = ((y - handleHeight / 2) / (height - handleHeight)).coerceIn(0f, 1f)
                dragFraction = fraction
                val index = (fraction * (total - 1)).toInt()
                scope.launch { scrollTo(index) }
                val label = months.lastOrNull { it.first <= index }?.second.orEmpty()
                bubble(ScrubBubble(label, rootTop + fraction * (height - handleHeight) + handleHeight / 2))
            }
            jump(down.position.y)
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull() ?: break
                change.consume()
                jump(change.position.y)
            } while (event.changes.any { it.pressed })
            dragFraction = -1f
            bubble(null)
        }
    }.drawWithContent {
        drawContent()
        if (total < 60) return@drawWithContent
        val handleHeight = 56.dp.toPx()
        val width = 10.dp.toPx()
        val margin = 4.dp.toPx()
        val dragging = dragFraction >= 0f
        val fraction = if (dragging) dragFraction else firstIndex().toFloat() / (total - 1).coerceAtLeast(1)
        val top = fraction * (size.height - handleHeight)
        val visible = dragging || scrolling()
        drawRoundRect(handle.copy(alpha = if (visible) 1f else 0.35f), Offset(size.width - width - margin, top),
            Size(width, handleHeight), CornerRadius(width / 2))
    }
}
