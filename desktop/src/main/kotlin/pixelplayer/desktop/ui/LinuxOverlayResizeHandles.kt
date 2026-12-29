package pixelplayer.desktop.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import java.awt.Cursor
import java.awt.MouseInfo
import java.awt.Rectangle
import java.awt.Window

// Entering from another window with a button held synthesizes a Press with no changed button.
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal suspend fun AwaitPointerEventScope.awaitResizePress() = awaitFirstDown().takeIf {
    currentEvent.type == PointerEventType.Press && currentEvent.button == PointerButton.Primary
}

internal fun Rectangle.dragOverlayEdge(
    horizontal: Int, vertical: Int, dx: Int, dy: Int,
    widths: ClosedFloatingPointRange<Float>, heights: ClosedFloatingPointRange<Float>,
): Rectangle {
    val w = if (horizontal == 0) width else (width + dx * horizontal).coerceIn(widths.start.toInt(), widths.endInclusive.toInt())
    val h = if (vertical == 0) height else (height + dy * vertical).coerceIn(heights.start.toInt(), heights.endInclusive.toInt())
    return Rectangle(if (horizontal < 0) x + width - w else x, if (vertical < 0) y + height - h else y, w, h)
}

@Composable
internal fun BoxScope.LinuxOverlayResizeHandles(
    window: Window, widths: ClosedFloatingPointRange<Float>, heights: ClosedFloatingPointRange<Float>,
    onDragging: (Boolean) -> Unit = {}, onResize: (Rectangle, Rectangle) -> Unit,
) {
    @Composable
    fun Grip(alignment: Alignment, horizontal: Int, vertical: Int, cursor: Int) {
        val edge = Modifier.align(alignment)
            .then(if (horizontal == 0) Modifier.fillMaxWidth() else Modifier.width(8.dp))
            .then(if (vertical == 0) Modifier.fillMaxHeight() else Modifier.height(8.dp))
        Spacer(edge.pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(cursor))).pointerInput(window, widths, heights) {
            awaitEachGesture {
                val down = awaitResizePress() ?: return@awaitEachGesture
                val start = MouseInfo.getPointerInfo()?.location ?: return@awaitEachGesture
                val original = window.bounds
                var target = original
                down.consume()
                onDragging(true)
                try {
                    do {
                        val event = awaitPointerEvent()
                        val point = MouseInfo.getPointerInfo()?.location ?: break
                        target = original.dragOverlayEdge(horizontal, vertical, point.x - start.x, point.y - start.y,
                            widths, heights)
                        if (target != window.bounds) {
                            window.prepareWindowGrowth(target.width, target.height)
                            window.bounds = target
                        }
                    } while (event.buttons.isPrimaryPressed)
                    if (target != original) onResize(original, target)
                } finally {
                    onDragging(false)
                }
            }
        })
    }

    Grip(Alignment.CenterStart, -1, 0, Cursor.W_RESIZE_CURSOR)
    Grip(Alignment.CenterEnd, 1, 0, Cursor.E_RESIZE_CURSOR)
    Grip(Alignment.TopCenter, 0, -1, Cursor.N_RESIZE_CURSOR)
    Grip(Alignment.BottomCenter, 0, 1, Cursor.S_RESIZE_CURSOR)
    Grip(Alignment.TopStart, -1, -1, Cursor.NW_RESIZE_CURSOR)
    Grip(Alignment.TopEnd, 1, -1, Cursor.NE_RESIZE_CURSOR)
    Grip(Alignment.BottomStart, -1, 1, Cursor.SW_RESIZE_CURSOR)
    Grip(Alignment.BottomEnd, 1, 1, Cursor.SE_RESIZE_CURSOR)
}
