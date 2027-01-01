package pixelplayer.desktop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.Track
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun FavoriteOrderList(
    tracks: List<Track>, state: PlayerState, model: PlayerModel, edit: (Track) -> Unit, scroll: LazyListState,
    modifier: Modifier, move: (Int, Int) -> Unit
) {
    var drag by remember { mutableStateOf<FavoriteDrag?>(null) }
    var pointerY by remember { mutableFloatStateOf(0f) }
    var target by remember { mutableIntStateOf(0) }
    val applyMove by rememberUpdatedState(move)
    val direction = LocalLayoutDirection.current
    val density = LocalDensity.current
    val edgeSize = with(density) { 48.dp.toPx() }
    val maxSpeed = with(density) { 420.dp.toPx() }

    LaunchedEffect(drag) {
        val picked = drag ?: return@LaunchedEffect
        var lastFrame = withFrameNanos { it }
        while (true) {
            val frame = withFrameNanos { it }
            val elapsed = (frame - lastFrame).coerceIn(0L, 32_000_000L) / 1_000_000_000f
            lastFrame = frame
            val layout = scroll.layoutInfo
            val velocity = favoriteDragScrollSpeed(pointerY, layout.viewportEndOffset.toFloat(), edgeSize, maxSpeed)
            if (velocity < 0 && scroll.canScrollBackward || velocity > 0 && scroll.canScrollForward) {
                scroll.scrollBy(velocity * elapsed)
            }
            target = scroll.layoutInfo.dropIndex(picked, pointerY)
        }
    }

    val up = tr("Переместить выше")
    val down = tr("Переместить ниже")
    Box(modifier.fillMaxWidth().clipToBounds().pointerInput(scroll, direction) {
        awaitEachGesture {
            val downEvent = awaitFirstDown(requireUnconsumed = false)
            val touch = downEvent.position
            val gripWidth = 42.dp.toPx()
            val gripX = if (direction == LayoutDirection.Ltr) touch.x else size.width - touch.x
            if (gripX !in 0f..gripWidth) return@awaitEachGesture
            val row = scroll.layoutInfo.visibleItemsInfo.firstOrNull {
                abs(touch.y - it.offset - it.size / 2f) <= gripWidth / 2
            } ?: return@awaitEachGesture
            val tracked = awaitVerticalTouchSlopOrCancellation(downEvent.id) { change, _ -> change.consume() }
                ?: return@awaitEachGesture
            val picked = FavoriteDrag(row.index, row.size, touch.y - row.offset)
            pointerY = tracked.position.y
            target = scroll.layoutInfo.dropIndex(picked, pointerY)
            drag = picked
            try {
                val released = verticalDrag(tracked.id) { change ->
                    pointerY = change.position.y
                    target = scroll.layoutInfo.dropIndex(picked, pointerY)
                    change.consume()
                }
                if (released && picked.index != target) {
                    scroll.requestScrollToItem(scroll.firstVisibleItemIndex, scroll.firstVisibleItemScrollOffset)
                    applyMove(picked.index, target)
                }
            } finally {
                drag = null
            }
        }
    }) {
        LazyColumn(Modifier.fillMaxSize(), state = scroll, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(tracks, key = { _, track -> track.path }) { index, track ->
                val picked = drag
                if (index == picked?.index) {
                    Spacer(Modifier.height(with(density) { picked.size.toDp() }))
                } else {
                    val shift = if (picked == null) 0f else {
                        val stride = picked.size + scroll.layoutInfo.mainAxisItemSpacing.toFloat()
                        when {
                            index > picked.index && index <= target -> -stride
                            index >= target && index < picked.index -> stride
                            else -> 0f
                        }
                    }
                    val translation by animateFloatAsState(shift, label = "Favorite drop space")
                    val focusSource = remember { MutableInteractionSource() }
                    val focused by focusSource.collectIsFocusedAsState()
                    Row(Modifier.fillMaxWidth().graphicsLayer {
                        translationY = if (drag == null) 0f else translation
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(42.dp).pointerHoverIcon(PointerIcon.Hand)
                            .onKeyEvent { event ->
                                val destination = when (event.key) {
                                    Key.DirectionUp -> index - 1
                                    Key.DirectionDown -> index + 1
                                    else -> index
                                }
                                if (event.type == KeyEventType.KeyDown && destination != index && destination in tracks.indices) {
                                    applyMove(index, destination)
                                    true
                                } else false
                            }
                            .focusable(interactionSource = focusSource)
                            .semantics {
                                contentDescription = track.title
                                customActions = listOfNotNull(
                                    if (index > 0) CustomAccessibilityAction(up) { applyMove(index, index - 1); true } else null,
                                    if (index < tracks.lastIndex) CustomAccessibilityAction(down) { applyMove(index, index + 1); true } else null
                                )
                            }, contentAlignment = Alignment.Center) {
                            PixelIcon(Glyph.Grip, null, Modifier.size(24.dp),
                                if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box(Modifier.weight(1f)) { TrackRow(track, state, model, {}, edit, reordering = true) }
                    }
                }
            }
        }
        drag?.let { picked ->
            val track = tracks.getOrNull(picked.index) ?: return@let
            Row(Modifier.fillMaxWidth().offset {
                val bottom = (scroll.layoutInfo.viewportEndOffset - picked.size).coerceAtLeast(0)
                IntOffset(0, (pointerY - picked.grabOffset).roundToInt().coerceIn(0, bottom))
            }.clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                    PixelIcon(Glyph.Grip, null, Modifier.size(24.dp), MaterialTheme.colorScheme.primary)
                }
                Box(Modifier.weight(1f)) { TrackRow(track, state, model, {}, edit, reordering = true) }
            }
        }
    }
}

private data class FavoriteDrag(val index: Int, val size: Int, val grabOffset: Float)

private fun LazyListLayoutInfo.dropIndex(drag: FavoriteDrag, pointerY: Float): Int {
    val center = (pointerY - drag.grabOffset + drag.size / 2f).coerceIn(0f, viewportEndOffset.toFloat())
    return visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2f - center) }?.index ?: drag.index
}

internal fun favoriteDragScrollSpeed(pointerY: Float, height: Float, edge: Float, limit: Float): Float {
    val zone = minOf(edge, height / 2)
    if (zone <= 0f) return 0f
    val top = ((zone - pointerY) / zone).coerceIn(0f, 1f)
    val bottom = ((pointerY - (height - zone)) / zone).coerceIn(0f, 1f)
    return limit * (bottom * bottom - top * top)
}
