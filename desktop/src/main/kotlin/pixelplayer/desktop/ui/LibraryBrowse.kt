package pixelplayer.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import pixelplayer.desktop.i18n.tr

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
internal fun BrowseRail(
    title: String,
    count: Int,
    key: (index: Int) -> Any,
    content: @Composable (index: Int) -> Unit,
) {
    val scroll = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val wheelStep = with(LocalDensity.current) { 64.dp.toPx() }
    val buttonStep = (scroll.layoutInfo.viewportSize.width * .78f).coerceAtLeast(wheelStep)
    val overflowing = scroll.canScrollBackward || scroll.canScrollForward
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            if (overflowing) {
                FilledTonalIconButton(
                    enabled = scroll.canScrollBackward,
                    onClick = { scope.launch { scroll.animateScrollBy(-buttonStep) } },
                    modifier = Modifier.size(36.dp),
                ) { PixelIcon(Glyph.Back, tr("Прокрутить влево"), Modifier.size(17.dp)) }
                FilledTonalIconButton(
                    enabled = scroll.canScrollForward,
                    onClick = { scope.launch { scroll.animateScrollBy(buttonStep) } },
                    modifier = Modifier.size(36.dp),
                ) { PixelIcon(Glyph.Forward, tr("Прокрутить вправо"), Modifier.size(17.dp)) }
            }
        }
        LazyRow(
            state = scroll,
            modifier = Modifier.fillMaxWidth().pointerInput(scroll, wheelStep) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type != PointerEventType.Scroll || !event.keyboardModifiers.isShiftPressed) continue
                        val change = event.changes.firstOrNull() ?: continue
                        val delta = change.scrollDelta
                        val canMove = if (delta.y > 0f) scroll.canScrollForward else scroll.canScrollBackward
                        if (!change.isConsumed && canMove && abs(delta.y) > abs(delta.x)) {
                            change.consume()
                            scope.launch { scroll.scrollBy(delta.y * wheelStep) }
                        }
                    }
                }
            },
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            contentPadding = PaddingValues(end = 4.dp),
        ) {
            items(count, key) { content(it) }
        }
        if (overflowing) HorizontalScrollbar(
            adapter = rememberScrollbarAdapter(scroll),
            modifier = Modifier.fillMaxWidth(),
            style = LocalScrollbarStyle.current.copy(
                shape = CircleShape,
                unhoverColor = colors.onSurfaceVariant.copy(alpha = .35f),
                hoverColor = colors.primary,
                thickness = 6.dp,
            ),
        )
    }
}

@Composable
internal fun BrowseTile(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    open: () -> Unit,
    current: Boolean? = null,
    image: @Composable (Modifier) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val motion = LocalPixelMotion.current
    val color by animateColorAsState(if (hovered || focused) colors.secondaryContainer else colors.surfaceContainer,
        spatialMotion(motion), label = "Cover background")
    val inset by animateDpAsState(if (hovered || focused) 4.dp else 8.dp, spatialMotion(motion), label = "Cover inset")
    val highlight = if (current != null) playbackHighlight(current) else 0f
    val shape = RoundedCornerShape(24.dp + 12.dp * highlight)
    val fill = androidx.compose.ui.graphics.lerp(color, colors.primaryContainer, highlight)
    Column(modifier.fillMaxWidth().pressMotion(interaction, .97f).clip(shape).background(fill)
        .then(if (current != null) Modifier.semantics { selected = current } else Modifier)
        .then(if (focused) Modifier.border(2.dp, colors.primary, shape) else Modifier)
        .clickable(interactionSource = interaction, indication = LocalIndication.current, role = Role.Button,
            onClickLabel = title, onClick = open)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).padding(inset)) {
            image(Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp - inset + 56.dp * highlight)))
        }
        Column(Modifier.padding(start = 13.dp, end = 13.dp, bottom = 13.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, if (motion && (hovered || focused)) Modifier.basicMarquee() else Modifier, maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, if (motion && (hovered || focused)) Modifier.basicMarquee() else Modifier,
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ArtistPicture(art: CoverData?, modifier: Modifier, shape: Shape = CircleShape, bordered: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    if (art != null) {
        Cover(art, modifier, shape)
    } else {
        Box(
            modifier.clip(shape).background(if (bordered) colors.secondaryContainer else colors.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize(.59f)) {
                drawCircle(colors.onSecondaryContainer, radius = size.minDimension * .17f,
                    center = Offset(size.width * .5f, size.height * .25f))
                drawOval(colors.onSecondaryContainer, topLeft = Offset(size.width * .13f, size.height * .48f),
                    size = Size(size.width * .74f, size.height * .45f))
            }
        }
    }
}
