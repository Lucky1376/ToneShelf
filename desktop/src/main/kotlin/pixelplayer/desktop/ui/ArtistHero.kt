package pixelplayer.desktop.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import pixelplayer.desktop.ArtistHeroView
import pixelplayer.desktop.ArtworkShape
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.ArtistGroup

private val avatarShapes = listOf(
    ArtworkShape.CIRCLE, ArtworkShape.CAPSULE, ArtworkShape.BLOSSOM, ArtworkShape.SQUIRCLE,
    ArtworkShape.CLOVER, ArtworkShape.DIAMOND, ArtworkShape.STAR, ArtworkShape.ROUNDED,
)

@Composable
internal fun ArtistHero(
    artist: ArtistGroup,
    art: CoverData?,
    model: PlayerModel,
    back: () -> Unit,
    view: ArtistHeroView,
    onView: (ArtistHeroView) -> Unit,
    actions: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val links = LocalUriHandler.current
    val motion = LocalPixelMotion.current
    val scope = rememberCoroutineScope()
    val expanded = view.banner
    val shapeMode = view.shape
    val latestUpdate by rememberUpdatedState(onView)
    val latestView by rememberUpdatedState(view)
    var dragProgress by remember { mutableStateOf<Float?>(null) }
    var animation by remember { mutableStateOf<Job?>(null) }
    val reveal = remember(artist.key) { Animatable(if (expanded) 1f else 0f) }
    val canReveal = art != null
    val progress = if (canReveal) (dragProgress ?: reveal.value).coerceIn(0f, 1f) else 0f
    val shape = rememberPlayerArtworkShape(
        if (progress >= .28f) ArtworkShape.ROUNDED else shapeMode, 25.dp, 9,
    )
    fun settle(next: Boolean) {
        val start = dragProgress ?: reveal.value
        animation?.cancel()
        if (next != latestView.banner) latestUpdate(latestView.copy(banner = next))
        animation = scope.launch {
            reveal.snapTo(start)
            dragProgress = null
            reveal.animateTo(if (next) 1f else 0f, spatialMotion(motion))
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cardWidth = maxWidth
        val wide = cardWidth >= 500.dp
        val cardHeight = if (wide) 263.dp else 337.dp
        val avatarHeight = if (wide) 175.dp else 146.dp
        val avatarWidth = if (shapeMode == ArtworkShape.CAPSULE) avatarHeight * 1.15f else avatarHeight
        val avatarLeft = cardWidth - avatarWidth - (if (wide) 28.dp else 19.dp)
        val avatarTop = if (wide) 55.dp else 61.dp
        val gestureThreshold = with(LocalDensity.current) { (cardWidth * .30f).coerceIn(96.dp, 210.dp).toPx() }
        val startX = with(LocalDensity.current) { avatarLeft.toPx() }
        val endX = with(LocalDensity.current) { (avatarLeft + avatarWidth).toPx() }
        val startY = with(LocalDensity.current) { avatarTop.toPx() }
        val endY = with(LocalDensity.current) { (avatarTop + avatarHeight).toPx() }
        val background = Brush.horizontalGradient(listOf(colors.surfaceContainerHigh, colors.primaryContainer))
        Box(
            Modifier.fillMaxWidth().height(cardHeight).clip(RoundedCornerShape(29.dp))
                .background(background)
                .pointerInput(canReveal, expanded, startX, endX, startY, endY, gestureThreshold, motion) {
                    if (!canReveal) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                        if (!expanded && (down.position.x !in startX..endX || down.position.y !in startY..endY)) {
                            return@awaitEachGesture
                        }
                        val direction = if (expanded) 1 else -1
                        var deltaX = 0f
                        val firstDrag = awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
                            if (overSlop * direction > 0) {
                                deltaX = overSlop
                                change.consume()
                            }
                        } ?: return@awaitEachGesture
                        animation?.cancel()
                        val start = reveal.value
                        fun update() {
                            dragProgress = (start - deltaX / gestureThreshold).coerceIn(0f, 1f)
                        }
                        update()
                        val finished = horizontalDrag(firstDrag.id) { change ->
                            deltaX += change.position.x - change.previousPosition.x
                            change.consume()
                            update()
                        }
                        val position = dragProgress ?: start
                        settle(if (finished) position > .5f else expanded)
                    }
                },
        ) {
            ArtistPicture(
                art,
                Modifier.offset(x = lerp(avatarLeft, 0.dp, progress), y = lerp(avatarTop, 0.dp, progress))
                    .size(lerp(avatarWidth, cardWidth, progress), lerp(avatarHeight, cardHeight, progress)),
                shape,
                bordered = true,
            )
            if (canReveal && progress > 0f) {
                val opacity = progress.coerceIn(0f, 1f)
                Box(
                    Modifier.matchParentSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = .10f * opacity),
                            .34f to Color.Black.copy(alpha = .16f * opacity),
                            1f to Color.Black.copy(alpha = .91f * opacity),
                        )
                    )
                )
                if (wide) Box(
                    Modifier.matchParentSize().background(
                        Brush.horizontalGradient(
                            0f to Color.Black.copy(alpha = .78f * opacity),
                            .49f to Color.Black.copy(alpha = .46f * opacity),
                            1f to Color.Transparent,
                        ),
                    ),
                )
            }
            if (!expanded && progress < .1f) {
                Box(
                    Modifier.offset(avatarLeft, avatarTop).size(avatarWidth, avatarHeight)
                        .clip(shape).pointerHoverIcon(PointerIcon.Hand)
                        .clickable(
                            interactionSource = null, indication = null,
                            role = Role.Button, onClickLabel = tr("Сменить форму аватара"),
                            onClick = {
                                val index = avatarShapes.indexOf(latestView.shape)
                                latestUpdate(latestView.copy(shape = avatarShapes[(index + 1) % avatarShapes.size]))
                            },
                        ),
                )
            }
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(15.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(onClick = back) { PixelIcon(Glyph.Back, tr("Назад")) }
                Spacer(Modifier.weight(1f))
                if (canReveal) {
                    FilledTonalIconButton(onClick = { settle(!expanded) }) {
                        PixelIcon(
                            if (expanded) Glyph.Forward else Glyph.Back,
                            if (expanded) tr("Свернуть фото в аватар") else tr("Развернуть фото на фон"),
                            Modifier.size(20.dp),
                        )
                    }
                }
                actions()
            }
            val foreground = lerp(colors.onSurface, Color.White, (progress * 1.6f).coerceAtMost(1f))
            val muted = lerp(colors.onSurfaceVariant, Color.White.copy(alpha = .84f), (progress * 1.6f).coerceAtMost(1f))
            val textWidth = if (wide) cardWidth - (avatarWidth + 32.dp) * (1f - progress) else cardWidth
            Column(
                Modifier.align(Alignment.BottomStart).width(textWidth).padding(horizontal = 24.dp, vertical = 23.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Text(
                    artist.name,
                    style = if (wide) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
                    color = foreground, maxLines = if (wide) 2 else 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    tr("Треков · {0}  •  Релизов · {1}", artist.tracks.size, artist.releaseKeys.size),
                    color = muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                art?.credit?.let { credit ->
                    Text(
                        listOf("Wikimedia Commons", credit.author, credit.license).filter(String::isNotBlank).joinToString(" · "),
                        Modifier.clickable(role = Role.Button, onClickLabel = tr("Открыть источник фото")) {
                            runCatching { links.openUri(credit.page) }
                        },
                        color = muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(onClick = { artist.tracks.firstOrNull()?.let { model.play(it, artist.tracks) } }) {
                        PixelIcon(Glyph.Play, null, Modifier.size(19.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(tr("Играть"))
                    }
                    FilledTonalIconButton(onClick = {
                        val shuffled = artist.tracks.shuffled()
                        shuffled.firstOrNull()?.let { model.play(it, shuffled) }
                    }) {
                        PixelIcon(Glyph.Shuffle, tr("Перемешать"))
                    }
                }
            }
        }
    }
}
