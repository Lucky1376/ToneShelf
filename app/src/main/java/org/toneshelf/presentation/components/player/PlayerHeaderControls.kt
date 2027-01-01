package org.toneshelf.presentation.components.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import org.toneshelf.R
import kotlin.math.roundToInt

internal fun moveHeaderControl(order: List<String>, control: String, visible: List<String>, destination: Int): List<String> {
    val target = visible.getOrNull(destination) ?: return order
    if (control == target || control !in visible) return order
    val slots = visible.toMutableList()
    slots.add(destination, slots.removeAt(slots.indexOf(control)))
    val reordered = slots.iterator()
    return order.map { if (it in visible) reordered.next() else it }
}

@Composable
internal fun PlayerHeaderControls(
    available: List<String>,
    savedOrder: List<String>,
    collapsed: Boolean,
    width: Dp,
    onOrder: (List<String>) -> Unit,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (String, Dp) -> Unit
) {
    val base = (savedOrder + available).distinct()
    var draft by remember(base, available, collapsed) { mutableStateOf(base) }
    var dragged by remember(base, available, collapsed) { mutableStateOf<String?>(null) }
    var distance by remember { mutableFloatStateOf(0f) }
    var origin by remember { mutableIntStateOf(0) }
    val shownCount = if (collapsed) minOf(2, available.size) else available.size
    val ordered = draft.filter { it in available }
    val shown = ordered.take(shownCount)
    val gap = 4.dp
    val tab = 30.dp
    val diameter = ((width - tab - gap * available.size) / available.size.coerceAtLeast(1)).coerceIn(30.dp, 42.dp)
    val step = diameter + gap
    val barWidth by animateDpAsState(step * shownCount + tab, spring(stiffness = Spring.StiffnessMediumLow), label = "Player controls")
    val rotation by animateFloatAsState(if (collapsed) 180f else 0f, label = "Player controls chevron")
    val haptic = LocalHapticFeedback.current
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val save by rememberUpdatedState(onOrder)
    val left = stringResource(R.string.shelf_move_left)
    val right = stringResource(R.string.shelf_move_right)

    Box(
        modifier.width(barWidth).height(48.dp).pointerInput(base, available, shownCount, step, diameter, direction) {
            if (shownCount < 2) return@pointerInput
            val visible = base.filter { it in available }.take(shownCount)
            val spacing = step.toPx()
            awaitEachGesture {
                // Capture active reordering before the child button can treat the release as a tap.
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val fromStart = if (direction > 0) down.position.x else size.width - down.position.x
                val index = (fromStart / spacing).toInt()
                val control = visible.getOrNull(index) ?: return@awaitEachGesture
                if (fromStart < 0f || fromStart - spacing * index > diameter.toPx()) return@awaitEachGesture
                if (!waitForHeaderHold(down)) return@awaitEachGesture

                origin = index
                dragged = control
                distance = 0f
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                var committed = false
                try {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                            ?: break
                        change.consume()
                        if (!change.pressed) {
                            if (draft != base) {
                                save(draft)
                                committed = true
                            }
                            break
                        }
                        distance = (change.position.x - down.position.x) * direction
                        val target = (origin + (distance / spacing).roundToInt()).coerceIn(0, shownCount - 1)
                        draft = moveHeaderControl(base, control, visible, target)
                    }
                } finally {
                    if (!committed) draft = base
                    dragged = null
                }
            }
        }
    ) {
        for (control in available) key(control) {
            val index = ordered.indexOf(control)
            val position by animateDpAsState(step * index, spring(stiffness = Spring.StiffnessMediumLow), label = "Control position")
            val dragging = dragged == control
            val scale by animateFloatAsState(if (dragging) 1.10f else 1f, label = "Lift control")
            AnimatedVisibility(
                visible = control in shown,
                modifier = Modifier.align(Alignment.CenterStart).zIndex(if (dragging) 2f else 0f)
                    .offset {
                        val x = if (dragging) (step.toPx() * origin + distance)
                            .coerceIn(0f, step.toPx() * (shownCount - 1).coerceAtLeast(0))
                        else position.toPx()
                        IntOffset(x.roundToInt(), 0)
                    },
                enter = fadeIn() + scaleIn(initialScale = .72f),
                exit = fadeOut() + scaleOut(targetScale = .72f)
            ) {
                Box(Modifier.size(diameter).graphicsLayer { scaleX = scale; scaleY = scale }
                    .semantics {
                        customActions = listOf(-direction to left, direction to right).mapNotNull { (offset, label) ->
                            val destination = index + offset
                            if (destination !in shown.indices) null else CustomAccessibilityAction(label) {
                                save(moveHeaderControl(draft, control, shown, destination))
                                true
                            }
                        }
                    }, contentAlignment = Alignment.Center) {
                    content(control, diameter)
                }
            }
        }
        FilledTonalIconButton(onClick = onCollapse,
            modifier = Modifier.align(Alignment.CenterEnd).zIndex(1f).width(tab).height(42.dp)) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                stringResource(if (collapsed) R.string.shelf_more_controls else R.string.shelf_fewer_controls),
                Modifier.size(20.dp).graphicsLayer { rotationZ = rotation })
        }
    }
}


private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.waitForHeaderHold(
    down: androidx.compose.ui.input.pointer.PointerInputChange
): Boolean = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
    var held = true
    while (held) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val change = event.changes.firstOrNull { it.id == down.id }
        held = change != null && change.pressed && !change.isConsumed &&
            (change.position - down.position).getDistance() <= viewConfiguration.touchSlop &&
            event.changes.count { it.pressed } == 1
    }
    false
} ?: true
