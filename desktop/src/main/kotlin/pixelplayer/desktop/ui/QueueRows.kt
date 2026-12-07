package pixelplayer.desktop.ui

import pixelplayer.desktop.i18n.tr

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.QueueEntry
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.displayArtist
import pixelplayer.desktop.library.displayTitle

private val gripWidth = 28.dp
private val gripHeight = 40.dp
private val menuWidth = 35.dp
private val rowPadding = 8.dp
private val rowSpacing = 7.dp

@Composable
internal fun QueueRows(entries: List<QueueEntry<Track>>, model: PlayerModel, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val scroll = rememberLazyListState()
    val animated = LocalPixelMotion.current
    val latestMotion by rememberUpdatedState(animated)
    var drag by remember { mutableStateOf<QueueDrag?>(null) }
    var settling by remember { mutableStateOf<QueueLanding?>(null) }
    val edge = with(LocalDensity.current) { 38.dp.toPx() }
    val maximumScrollStep = with(LocalDensity.current) { 14.dp.toPx() }

    fun moveAcrossRows(active: QueueDrag) {
        val layout = scroll.layoutInfo
        if (active.lastMoveLayout === layout) return
        val row = layout.visibleItemsInfo.firstOrNull { it.key == active.id } ?: return
        val target = queueDragTarget(layout.visibleItemsInfo, row, active.center) ?: return
        active.lastMoveLayout = layout
        model.moveInQueue(active.id, target.key as Long)
    }

    LaunchedEffect(drag) {
        val active = drag ?: return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            val layout = scroll.layoutInfo
            val towardStart = (layout.viewportStartOffset + edge - active.center) / edge
            val towardEnd = (active.center - layout.viewportEndOffset + edge) / edge
            val fraction = towardEnd.coerceIn(0f, 1f) - towardStart.coerceIn(0f, 1f)
            if (fraction != 0f) scroll.scrollBy(fraction * maximumScrollStep)
            moveAcrossRows(active)
        }
    }

    LaunchedEffect(settling, animated) {
        val landing = settling ?: return@LaunchedEffect
        if (animated) landing.offset.animateTo(0f, spatialMotion(true))
        settling = null
    }

    LazyColumn(
        modifier.fillMaxWidth().pointerInput(scroll, model) {
            awaitEachGesture {
                val down = awaitFirstDown(pass = PointerEventPass.Initial)
                val gripRight = size.width - (rowPadding + menuWidth + rowSpacing).toPx()
                if (down.position.x !in (gripRight - gripWidth.toPx())..gripRight) return@awaitEachGesture
                val row = scroll.layoutInfo.visibleItemsInfo.firstOrNull { item ->
                    val top = item.center - gripHeight.toPx() / 2f
                    down.position.y in top..(top + gripHeight.toPx())
                } ?: return@awaitEachGesture
                val id = row.key as Long
                val slop = if (down.type == PointerType.Mouse) 3.dp.toPx() else viewConfiguration.touchSlop
                down.consume()
                var distance = 0f
                try {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed || change.isConsumed) break
                        val delta = change.positionChange().y
                        change.consume()
                        val active = drag
                        if (active == null) {
                            distance += delta
                            if (abs(distance) >= slop) {
                                val slot = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: break
                                settling = null
                                drag = QueueDrag(id, slot.offset + distance, slot.size).also(::moveAcrossRows)
                            }
                        } else {
                            active.top += delta
                            moveAcrossRows(active)
                        }
                    }
                } finally {
                    val active = drag
                    if (latestMotion && active != null) {
                        val slot = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }
                        if (slot != null) settling = QueueLanding(id, Animatable(active.top - slot.offset))
                    }
                    drag = null
                }
            }
        },
        state = scroll,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(entries, key = { _, entry -> entry.id }) { index, entry ->
            val track = entry.track
            val lifted = drag?.id == entry.id || settling?.id == entry.id
            val shape = RoundedCornerShape(15.dp)
            Surface(
                modifier = Modifier.zIndex(if (lifted) 1f else 0f)
                    .animateItem(fadeInSpec = null, placementSpec = if (animated && !lifted) spatialMotion(true) else null, fadeOutSpec = null)
                    .graphicsLayer {
                        val active = drag?.takeIf { it.id == entry.id }
                        val measured = active?.let { scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.key == entry.id } }
                        translationY = if (measured != null) active.top - measured.offset
                        else settling?.takeIf { it.id == entry.id }?.offset?.value ?: 0f
                    },
                shape = shape,
                color = if (lifted) colors.secondaryContainer else colors.surfaceContainerLow,
                shadowElevation = if (lifted) 5.dp else 0.dp,
            ) {
                Row(
                    Modifier.fillMaxWidth().height(57.dp).padding(horizontal = rowPadding),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(rowSpacing),
                ) {
                    Row(
                        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp))
                            .clickable(role = Role.Button, onClickLabel = tr("Воспроизвести {0}", track.displayTitle())) {
                                model.playFromQueue(entry.id)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(rowSpacing),
                    ) {
                        Cover(rememberArtwork(model, track), Modifier.size(37.dp), track = track)
                        Column(Modifier.weight(1f)) {
                            Text(track.displayTitle(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.displayArtist(), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Box(
                        Modifier.size(gripWidth, gripHeight).clip(CircleShape)
                            .background(if (lifted) colors.surfaceContainerHighest else Color.Transparent)
                            .pointerHoverIcon(PointerIcon.Hand),
                        contentAlignment = Alignment.Center,
                    ) {
                        PixelIcon(Glyph.Reorder, tr("Перетащить в очереди"), Modifier.size(19.dp), tint = colors.onSurfaceVariant)
                    }
                    QueueRowMenu(
                        up = entries.getOrNull(index - 1)?.let { { model.moveInQueue(entry.id, it.id) } },
                        down = entries.getOrNull(index + 1)?.let { { model.moveInQueue(entry.id, it.id) } },
                        remove = { model.removeFromQueue(entry.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueRowMenu(up: (() -> Unit)?, down: (() -> Unit)?, remove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        ToolIcon(Glyph.More, tr("Действия с очередью"), Modifier.size(menuWidth)) { menu = true }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem(text = { Text(tr("Вверх")) }, enabled = up != null, onClick = { menu = false; up?.invoke() })
            DropdownMenuItem(text = { Text(tr("Вниз")) }, enabled = down != null, onClick = { menu = false; down?.invoke() })
            DropdownMenuItem(text = { Text(tr("Убрать")) }, onClick = { menu = false; remove() })
        }
    }
}

private class QueueDrag(val id: Long, top: Float, private val height: Int) {
    var top by mutableFloatStateOf(top)
    val center: Float get() = top + height / 2f
    var lastMoveLayout: LazyListLayoutInfo? = null
}

private data class QueueLanding(val id: Long, val offset: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>)

private val LazyListItemInfo.center: Float get() = offset + size / 2f

internal fun queueDragTarget(items: List<LazyListItemInfo>, row: LazyListItemInfo, center: Float): LazyListItemInfo? =
    if (center > row.center) items.lastOrNull { it.index > row.index && center >= it.center }
    else items.firstOrNull { it.index < row.index && center <= it.center }
