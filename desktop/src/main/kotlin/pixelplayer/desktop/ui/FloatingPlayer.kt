package pixelplayer.desktop.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.sun.jna.Platform
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import pixelplayer.desktop.AppearanceSettings
import pixelplayer.desktop.ArtworkQuality
import pixelplayer.desktop.ArtworkShape
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.displayTitle
import pixelplayer.desktop.platform.Hyprland
import pixelplayer.desktop.usableScreens
import java.awt.Rectangle

// Fully transparent pixels let mouse events through on Windows, including the corner grips.
internal val overlayHitArea = Color(0x01000000)

internal fun AppearanceSettings.resizedMini(width: Float, height: Float, expanded: Boolean) =
    if (expanded) copy(miniWidthDp = width, miniExpandedHeightDp = height).normalized()
    else copy(miniWidthDp = width, miniHeightDp = height).normalized()

internal fun AppearanceSettings.resetMiniSize() = copy(
    miniWidthDp = AppearanceSettings.Default.miniWidthDp,
    miniHeightDp = AppearanceSettings.Default.miniHeightDp,
    miniExpandedHeightDp = AppearanceSettings.Default.miniExpandedHeightDp,
)

internal fun floatingBounds(anchor: Rectangle, screens: List<Rectangle>, width: Int, height: Int): Rectangle {
    val screen = screens.maxByOrNull {
        val overlap = it.intersection(anchor)
        overlap.width.coerceAtLeast(0).toLong() * overlap.height.coerceAtLeast(0)
    } ?: return Rectangle(anchor.x, anchor.y, width, height)
    return Rectangle(anchor.x.coerceIn(screen.x, screen.x + (screen.width - width).coerceAtLeast(0)),
        anchor.y.coerceIn(screen.y, screen.y + (screen.height - height).coerceAtLeast(0)), width, height)
}

@Composable
internal fun FloatingPlayerWindow(
    model: PlayerModel, icon: Painter?, anchorFrame: Rectangle, owner: java.awt.Window?, visible: Boolean,
    restore: () -> Unit, close: () -> Unit,
) {
    val state by model.displayState.collectAsState(model.state.value)
    val settings = state.appearance
    val width = settings.miniWidthDp.dp
    val hasTrack = state.current != null
    var expanded by remember { mutableStateOf(settings.miniPinned && hasTrack) }
    val reveal = remember { Animatable(if (expanded) 1f else 0f) }
    // Reserve the larger transparent frame once. Only the clipped surface moves each frame.
    val large by remember { derivedStateOf { expanded || reveal.value > 0f } }
    var lift by remember { mutableIntStateOf(0) }
    val height = if (large) settings.miniExpandedHeightDp.dp else settings.miniHeightDp.dp
    val anchor = remember {
        val x = anchorFrame.x + (anchorFrame.width - width.value.toInt() - 24).coerceAtLeast(0)
        floatingBounds(Rectangle(x, anchorFrame.y + 64, width.value.toInt(), height.value.toInt()),
            usableScreens(), width.value.toInt(), height.value.toInt())
    }
    val bounds = rememberWindowState(position = WindowPosition.Absolute(anchor.x.dp, anchor.y.dp),
        width = width, height = height)
    val input = remember { MutableInteractionSource() }
    val hovered by input.collectIsHoveredAsState()
    var keyboard by remember { mutableStateOf(false) }
    var resizing by remember { mutableStateOf(false) }
    var staleHover by remember { mutableStateOf(false) }
    val title = tr("Плавающий мини-плеер")
    OverlayWindow(owner, bounds, title, icon, close, visible = visible,
        onPreviewKeyEvent = {
            if (it.type == KeyEventType.KeyDown && it.key == Key.Tab) keyboard = true
            if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) { close(); true } else false
        }) {
        val focused = LocalWindowInfo.current.isWindowFocused
        // XWayland can keep the last pointer position when focus moves to a Wayland client.
        LaunchedEffect(focused) { staleHover = Platform.isLinux() && !focused && hovered }
        LaunchedEffect(hovered, focused) {
            if (hovered || !focused) keyboard = false
            if (!hovered) staleHover = false
        }
        val verifyHover = Hyprland.available && visible && hovered && focused && hasTrack && !settings.miniPinned &&
            !keyboard && !resizing
        LaunchedEffect(verifyHover, title, bounds.position, bounds.size) {
            if (!verifyHover) return@LaunchedEffect
            delay(300)
            val rect = Hyprland.activeBounds(title) ?: return@LaunchedEffect
            while (true) {
                val cursor = Hyprland.cursorPosition() ?: break
                staleHover = !rect.contains(cursor)
                delay(300)
            }
        }
        LaunchedEffect(visible, hovered, keyboard, hasTrack, settings.miniPinned, resizing, staleHover, focused) {
            if (resizing) return@LaunchedEffect
            val show = hasTrack && (settings.miniPinned || (visible && ((hovered && !staleHover) || keyboard)))
            if (!show && visible && hasTrack && expanded) {
                delay(150)
                // The window's resize grips sit above the hoverable player.
                while (!staleHover && (!Platform.isLinux() || focused) && window.mousePosition != null) delay(150)
            }
            expanded = show
        }
        LaunchedEffect(expanded, visible, settings.animations) {
            val target = if (expanded) 1f else 0f
            if (visible && settings.animations) {
                if (expanded && reveal.value == 0f) {
                    snapshotFlow { bounds.size.height }.first { it >= AppearanceSettings.miniExpandedHeights.start.dp }
                    withFrameNanos { }
                }
                reveal.animateTo(target, spring(dampingRatio = 1f, stiffness = 510f, visibilityThreshold = .001f))
            } else reveal.snapTo(target)
        }
        LaunchedEffect(bounds, width, height, large) {
            val previousLift = if (window.height >= AppearanceSettings.miniExpandedHeights.start) lift else 0
            if (Platform.isLinux()) {
                // Grips enforce the limits. Raising the native minimum adds a visible intermediate resize.
                window.prepareWindowGrowth(width.value.toInt(), height.value.toInt())
            } else {
                val range = if (large) AppearanceSettings.miniExpandedHeights else AppearanceSettings.miniHeights
                // Raising AWT's minimum first emits a spurious resize to the minimum height.
                if (large && window.height < range.start) window.setSize(width.value.toInt(), height.value.toInt())
                window.minimumSize = java.awt.Dimension(AppearanceSettings.miniWidths.start.toInt(), range.start.toInt())
            }
            val at = bounds.position as? WindowPosition.Absolute
            if (at != null) {
                val rect = Rectangle(at.x.value.toInt(), at.y.value.toInt() + previousLift, width.value.toInt(), height.value.toInt())
                val fit = floatingBounds(rect, usableScreens(), rect.width, rect.height)
                if (large) lift = (rect.y - fit.y).coerceIn(0, rect.height - settings.miniHeightDp.toInt())
                bounds.position = WindowPosition.Absolute(fit.x.dp, fit.y.dp)
            }
            val requested = DpSize(width, height)
            bounds.size = requested
            // Only a grip drag can change the stored size on Linux, never a compositor resize.
            if (Platform.isLinux()) return@LaunchedEffect
            snapshotFlow { bounds.size }.collectLatest { actual ->
                if (actual == requested) return@collectLatest
                delay(150)
                val look = model.state.value.appearance
                val next = look.resizedMini(actual.width.value, actual.height.value, large)
                if (next != look) model.setAppearance(next) else bounds.size = requested
            }
        }
        CompositionLocalProvider(LocalPixelMotion provides (visible && settings.animations && (!state.desktop.game || expanded)),
            LocalArtworkRevision provides state.artworkRevision, LocalArtworkQuality provides settings.artworkQuality) {
            val art = rememberArtwork(model, state.current, size = ArtworkSize.HERO, quality = ArtworkQuality.ORIGINAL)
            val accent = if (settings.albumColors && art != null && art.hue == null) 0x808080 else settings.activeCustomAccentRgb
            PixelTheme(state.dark, art?.hue.takeIf { settings.albumColors }, accent) {
                LinuxResizeBackground(window, MaterialTheme.colorScheme.primaryContainer)
                Box(Modifier.fillMaxSize()) {
                    FloatingPlayer(state, model, art, large, restore, close,
                        Modifier.fillMaxSize().hoverable(input).overlayFallback(MaterialTheme.colorScheme.primaryContainer),
                        lift.dp, { reveal.value }) { content ->
                        WindowDraggableArea(content = content)
                    }
                    if (Platform.isLinux()) LinuxOverlayResizeHandles(window, AppearanceSettings.miniWidths,
                        if (large) AppearanceSettings.miniExpandedHeights else AppearanceSettings.miniHeights,
                        onDragging = { resizing = it }) { _, to ->
                        model.setAppearance(model.state.value.appearance.resizedMini(to.width.toFloat(), to.height.toFloat(), large))
                    }
                }
            }
        }
    }
}

@Composable
internal fun FloatingPlayer(
    state: PlayerState, model: PlayerModel, art: CoverData?, expanded: Boolean, restore: () -> Unit, close: () -> Unit,
    modifier: Modifier, lift: Dp = 0.dp, progress: () -> Float = { if (expanded) 1f else 0f },
    drag: @Composable (@Composable () -> Unit) -> Unit,
) {
    val track = state.current
    val settings = state.appearance
    val c = MaterialTheme.colorScheme
    BoxWithConstraints(modifier) {
        val fraction = progress().coerceIn(0f, 1f)
        // AWT can still show the tall frame for a frame after the spring reaches zero.
        val tall = maxHeight >= AppearanceSettings.miniExpandedHeights.start.dp
        val compact = if (tall) settings.miniHeightDp.dp else maxHeight
        val openHeader = (settings.miniHeightDp.dp + (maxHeight - 220.dp).coerceAtLeast(0.dp) * .55f)
            .coerceIn(64.dp, minOf(202.dp, (maxWidth - 20.dp) * .4f, maxHeight - 146.dp).coerceAtLeast(64.dp))
        val header = lerp(compact, openHeader, fraction)
        val edge = (header - 20.dp).coerceIn(42.dp, maxOf(44.dp, (maxWidth - 20.dp) * .35f))
        val corner = when (settings.artworkShape) {
            ArtworkShape.SQUARE -> 14.dp
            ArtworkShape.ROUNDED -> lerp(30.dp, 24.dp, fraction)
            else -> 30.dp
        }
        val controlsHeight = (maxHeight - openHeader).coerceAtLeast(0.dp)
        val lineHeight = (maxHeight * .19f).coerceIn(40.dp, 72.dp)
        val panel = Modifier.offset(y = if (tall) lift * (1f - fraction) else 0.dp).fillMaxWidth()
            .height(lerp(compact, maxHeight, fraction)).background(overlayHitArea)
            .alpha(settings.miniOpacity)
        Surface(panel, RoundedCornerShape(corner), color = c.primaryContainer, contentColor = c.onPrimaryContainer) {
            Column(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
                Row(Modifier.fillMaxWidth().height(header), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.weight(1f)) {
                        drag {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                val shape = if (settings.artworkShape == ArtworkShape.ROUNDED) RoundedCornerShape(corner - 10.dp)
                                else rememberPlayerArtworkShape(settings.artworkShape,
                                    edge * (settings.artworkCornerRadiusDp / 340f), settings.artworkPetalCount)
                                Cover(art, Modifier.size(edge), shape, track)
                                Column(Modifier.weight(1f)) {
                                    Text(track?.displayTitle() ?: tr("Пока тишина"), style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(track?.artist?.ifBlank { track.album }?.ifBlank { "ToneShelf" } ?: "ToneShelf",
                                        style = MaterialTheme.typography.bodyMedium, color = c.onPrimaryContainer.copy(alpha = .8f),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    if (track != null) LyricTransportKey(state.audio.playing, model::togglePlayback)
                    else ToolIcon(Glyph.Display, tr("Вернуться в ToneShelf"), onClick = restore)
                    ToolIcon(Glyph.Close, tr("Закрыть мини-плеер"), Modifier.size(36.dp), tint = c.onPrimaryContainer, onClick = close)
                }
                if (expanded && track != null) {
                    Column(Modifier.fillMaxWidth().weight(1f).wrapContentHeight(Alignment.Top, unbounded = true)
                        .height(controlsHeight).padding(bottom = 10.dp).alpha(fraction),
                        verticalArrangement = Arrangement.SpaceEvenly) {
                        if (state.lyrics.isNotEmpty()) {
                            Surface(Modifier.fillMaxWidth().height(lineHeight), CircleShape, color = c.secondaryContainer) {
                                Box(Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                                    LiveLyricLabel(state, rememberLyricTimeline(state, model), tr("Текст песни"), Modifier.fillMaxWidth())
                                }
                            }
                        }
                        Column(Modifier.padding(horizontal = 6.dp)) { SeekBar(state, model, tight = true) }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilledTonalIconButton(model::previous, Modifier.size(40.dp)) {
                                PixelIcon(Glyph.Previous, tr("Предыдущий трек"), Modifier.size(22.dp))
                            }
                            FilledTonalIconButton(model::next, Modifier.size(40.dp)) {
                                PixelIcon(Glyph.Next, tr("Следующий трек"), Modifier.size(22.dp))
                            }
                            Box(Modifier.weight(1f)) { VolumeControl(state, model, compact = true) }
                            val pin = if (settings.miniPinned) tr("Снять закрепление") else tr("Оставлять развёрнутым")
                            DownloadTooltip(pin) {
                                FilledTonalIconToggleButton(settings.miniPinned, {
                                    model.setAppearance(settings.copy(miniPinned = it))
                                }, Modifier.size(36.dp)) { PixelIcon(Glyph.Pin, pin, Modifier.size(19.dp)) }
                            }
                            ToolIcon(Glyph.Display, tr("Вернуться в ToneShelf"), Modifier.size(38.dp),
                                tint = c.onPrimaryContainer, onClick = restore)
                        }
                    }
                }
            }
        }
    }
}
