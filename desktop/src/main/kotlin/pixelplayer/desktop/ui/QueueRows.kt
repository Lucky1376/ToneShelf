package pixelplayer.desktop.ui

import pixelplayer.desktop.i18n.tr

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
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
    var pendingViewport by remember { mutableStateOf<QueueViewport?>(null) }
    val edge = with(LocalDensity.current) { 27.dp.toPx() }
    val maximumScrollSpeed = with(LocalDensity.current) { 420.dp.toPx() }

    fun moveRow(id: Long, from: Int, targetId: Long, to: Int, revealNeighbor: Boolean = false) {
        val first = scroll.firstVisibleItemIndex
        val offset = scroll.firstVisibleItemScrollOffset
        // LazyColumn normally follows the first visible item's key when the list is reordered.
        // When that item moves, keep the viewport at the slot it occupied.
        pendingViewport = when {
            revealNeighbor && to <= first && from >= first -> QueueViewport(id, to, to, 0)
            first in minOf(from, to)..maxOf(from, to) -> QueueViewport(id, to, first, offset)
            else -> null
        }
        model.moveInQueue(id, targetId)
    }

    SideEffect {
        val viewport = pendingViewport ?: return@SideEffect
        // The queue arrives through the player state. Wait for the new item order so an
        // intermediate remeasure of the old list cannot consume the scroll request.
        if (entries.getOrNull(viewport.destination)?.id == viewport.movedId) {
            pendingViewport = null
            scroll.requestScrollToItem(viewport.first, viewport.offset)
        }
    }

    fun moveAcrossRows(active: QueueDrag) {
        val items = scroll.layoutInfo.visibleItemsInfo
        val row = items.firstOrNull { it.key == active.id } ?: return
        // During placement, the old index may still be exposed by layoutInfo.
        active.requestedIndex?.let { requested ->
            if (requested != row.index) return
            active.requestedIndex = null
        }
        val target = queueDragTarget(items, row, active.center) ?: return
        active.requestedIndex = target.index
        moveRow(active.id, row.index, target.key as Long, target.index)
    }

    LaunchedEffect(drag, edge, maximumScrollSpeed) {
        val active = drag ?: return@LaunchedEffect
        var lastFrame = 0L
        var edgeStart = 0L
        var edgeDirection = 0
        while (true) {
            val now = withFrameNanos { it }
            val elapsedSeconds = if (lastFrame == 0L) 0f else (now - lastFrame).coerceIn(0L, 33_000_000L) / 1e9f
            lastFrame = now
            val layout = scroll.layoutInfo
            val zone = minOf(edge, (layout.viewportEndOffset - layout.viewportStartOffset) / 3f)
            val fraction = if (zone <= 0f) 0f else when (active.direction) {
                -1 -> -((layout.viewportStartOffset + zone - active.pointerY) / zone).coerceIn(0f, 1f)
                1 -> ((active.pointerY - layout.viewportEndOffset + zone) / zone).coerceIn(0f, 1f)
                else -> 0f
            }
            val direction = when {
                fraction < 0f -> -1
                fraction > 0f -> 1
                else -> 0
            }
            if (direction != edgeDirection) {
                edgeDirection = direction
                edgeStart = now
            }
            if (direction != 0 && now - edgeStart >= 170_000_000L) {
                scroll.scrollBy(fraction * abs(fraction) * maximumScrollSpeed * elapsedSeconds)
            }
            moveAcrossRows(active)
        }
    }

    LaunchedEffect(settling, animated) {
        val landing = settling ?: return@LaunchedEffect
        if (animated) landing.offset.animateTo(0f, spatialMotion(true))
        settling = null
    }

    LazyColumn(
        modifier.fillMaxWidth().clipToBounds().pointerInput(scroll, model) {
            awaitEachGesture {
                val down = awaitFirstDown(pass = PointerEventPass.Initial)
                if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                val gripRight = size.width - (rowPadding + menuWidth + rowSpacing).toPx()
                if (down.position.x !in (gripRight - gripWidth.toPx())..gripRight) return@awaitEachGesture
                val row = scroll.layoutInfo.visibleItemsInfo.firstOrNull { item ->
                    val top = item.center - gripHeight.toPx() / 2f
                    down.position.y in top..(top + gripHeight.toPx())
                } ?: return@awaitEachGesture
                val id = row.key as Long
                val slop = if (down.type == PointerType.Mouse) 3.dp.toPx() else viewConfiguration.touchSlop
                down.consume()
                try {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed || change.isConsumed) break
                        change.consume()
                        val pointerY = change.position.y
                        val active = drag
                        if (active == null) {
                            val distance = pointerY - down.position.y
                            if (abs(distance) >= slop) {
                                val slot = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: break
                                settling = null
                                drag = QueueDrag(id, down.position.y - slot.offset, slot.size, down.position.y)
                                    .also { it.followPointer(pointerY); moveAcrossRows(it) }
                            }
                        } else {
                            active.followPointer(pointerY)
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
            val title = track.displayTitle()
            val lifted = drag?.id == entry.id || settling?.id == entry.id
            val shape = RoundedCornerShape(15.dp)
            val hover = remember { MutableInteractionSource() }
            val playInteraction = remember { MutableInteractionSource() }
            val hovered by hover.collectIsHoveredAsState()
            val pressed by playInteraction.collectIsPressedAsState()
            val focused = playInteraction.keyboardFocused()
            val rowColor = when {
                lifted -> colors.secondaryContainer
                pressed || focused -> lerp(colors.surfaceContainerLow, colors.onSurface, .14f)
                hovered -> lerp(colors.surfaceContainerLow, colors.onSurface, .075f)
                else -> colors.surfaceContainerLow
            }
            val color = if (animated) animateColorAsState(rowColor, tween(110)).value else rowColor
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
                color = color,
                shadowElevation = if (lifted) 5.dp else 0.dp,
            ) {
                Row(
                    Modifier.fillMaxWidth().height(57.dp).hoverable(hover).padding(horizontal = rowPadding),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(rowSpacing),
                ) {
                    Row(
                        Modifier.weight(1f).fillMaxHeight().pressMotion(playInteraction, .975f).pointerHoverIcon(PointerIcon.Hand)
                            .clickable(
                                interactionSource = playInteraction,
                                indication = null,
                                role = Role.Button,
                                onClickLabel = tr("Воспроизвести {0}", title),
                            ) {
                                model.playFromQueue(entry.id)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(rowSpacing),
                    ) {
                        Cover(rememberArtwork(model, track), Modifier.size(37.dp), track = track)
                        Column(Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text((if (entry.source == pixelplayer.desktop.QueueSource.AUTOMATIC) tr("Подборка") + " · " else "") +
                                track.displayArtist(), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        TrackDownloadBadge(track)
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
                        up = entries.getOrNull(index - 1)?.let { { moveRow(entry.id, index, it.id, index - 1, revealNeighbor = true) } },
                        down = entries.getOrNull(index + 1)?.let { { moveRow(entry.id, index, it.id, index + 1) } },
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
        PlayerMenu(menu, { menu = false }) {
            PlayerMenuItem(text = { Text(tr("Вверх")) }, enabled = up != null, onClick = { menu = false; up?.invoke() })
            PlayerMenuItem(text = { Text(tr("Вниз")) }, enabled = down != null, onClick = { menu = false; down?.invoke() })
            PlayerMenuItem(text = { Text(tr("Убрать")) }, onClick = { menu = false; remove() })
        }
    }
}

private class QueueDrag(val id: Long, private val grabOffset: Float, private val height: Int, initialPointer: Float) {
    var pointerY by mutableFloatStateOf(initialPointer)
        private set
    val top: Float get() = pointerY - grabOffset
    val center: Float get() = top + height / 2f
    var direction = 0
        private set
    var requestedIndex: Int? = null

    fun followPointer(y: Float) {
        if (y != pointerY) direction = y.compareTo(pointerY)
        pointerY = y
    }
}

private data class QueueLanding(val id: Long, val offset: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>)

private data class QueueViewport(val movedId: Long, val destination: Int, val first: Int, val offset: Int)

private val LazyListItemInfo.center: Float get() = offset + size / 2f

internal fun queueDragTarget(items: List<LazyListItemInfo>, row: LazyListItemInfo, center: Float): LazyListItemInfo? =
    if (center > row.center) items.lastOrNull { it.index > row.index && center >= it.center }
    else items.firstOrNull { it.index < row.index && center <= it.center }
