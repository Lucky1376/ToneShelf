package pixelplayer.desktop.ui

import pixelplayer.desktop.i18n.tr

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.focusable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.ArtworkShape
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.library.displayTitle

@Composable
internal fun ImmersivePlayer(
    state: PlayerState, model: PlayerModel, cover: CoverData?, exit: () -> Unit,
    openAlbum: (() -> Unit)?, artists: List<ArtistOption>, openArtist: (String) -> Unit,
) {
    val palette = MaterialTheme.colorScheme
    val animate = LocalPixelMotion.current
    var lyricsOpen by remember { mutableStateOf(false) }
    val activity = remember { MutableStateFlow(0L) }
    var awake by remember { mutableStateOf(true) }
    val hideOnIdle = lyricsOpen && state.audio.playing && !LocalKeyboardFocus.current
    LaunchedEffect(hideOnIdle) {
        if (hideOnIdle) activity.collectLatest {
            awake = true
            delay(3500)
            awake = false
        }
    }
    val showTools = !hideOnIdle || awake
    val appear = if (animate) fadeIn(tween(160)) else EnterTransition.None
    val disappear = if (animate) fadeOut(tween(420)) else ExitTransition.None
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }
    Surface(
        Modifier.fillMaxSize().focusRequester(focus).focusable().pointerInput(activity) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Move || event.type == PointerEventType.Press ||
                        event.type == PointerEventType.Scroll) activity.value = System.nanoTime() / 100_000_000L
                }
            }
        }.onPreviewKeyEvent { key ->
            if (key.type == KeyEventType.KeyDown && key.key == Key.Escape) {
                exit()
                true
            } else false
        },
        color = palette.surfaceContainerLowest,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().drawWithCache {
            val wide = size.width > size.height
            val accent = Brush.radialGradient(
                listOf(palette.primaryContainer, palette.primaryContainer.copy(alpha = .60f), Color.Transparent),
                center = Offset(size.width * if (wide) .28f else .50f, size.height * .42f),
                radius = size.maxDimension * .65f,
            )
            val shade = Brush.verticalGradient(listOf(palette.surfaceContainerLowest.copy(alpha = .22f),
                Color.Transparent, palette.surfaceContainerLowest.copy(alpha = .91f)))
            val glow = Brush.radialGradient(
                listOf(palette.secondary.copy(alpha = .14f), Color.Transparent),
                center = Offset(size.width * .91f, size.height * .8f), radius = size.maxDimension * .52f,
            )
            onDrawBehind {
                drawRect(accent)
                drawRect(glow)
                drawRect(shade)
            }
        }) {
            val width = maxWidth
            val height = maxHeight
            if (state.current == null) {
                Hint(tr("Пока тишина"), tr("Открой аудиофайл"), modifier = Modifier.fillMaxSize().padding(top = 60.dp)) {
                    androidx.compose.material3.FilledTonalButton(onClick = { selectAudio()?.let(model::openFile) }) { Text(tr("Открыть файл")) }
                }
                ToolIcon(Glyph.Close, tr("Выйти из полноэкранного режима"), Modifier.align(Alignment.TopEnd).padding(18.dp), onClick = exit)
                return@BoxWithConstraints
            }
            val track = state.current
            val settings = state.appearance
            val spin = lyricsOpen && state.playback.lyricsSpinArtwork && settings.artworkShape == ArtworkShape.CIRCLE
            val transition = updateTransition(PlayerTrackFrame(track, cover), label = "Immersive track")
            val timeline = rememberLyricTimeline(state, model)
            if (settings.albumColors && cover != null) {
                // Upscale a tiny colour sample once per cover instead of blurring the entire screen each frame.
                val wash = remember(cover.image) {
                    ImageBitmap(6, 6).also { bitmap ->
                        Canvas(bitmap).drawImageRect(cover.image, dstSize = IntSize(6, 6),
                            paint = Paint().apply { filterQuality = FilterQuality.Medium })
                    }
                }
                Image(wash, null, Modifier.fillMaxSize(), alpha = .23f, contentScale = ContentScale.FillBounds,
                    filterQuality = FilterQuality.High)
            }
            val art: @Composable (Dp) -> Unit = { edge ->
                // Preserve the corner proportions of the typical 340 dp side-player cover.
                val radius = edge * (settings.artworkCornerRadiusDp / 340f)
                val shape = rememberPlayerArtworkShape(settings.artworkShape, radius, settings.artworkPetalCount)
                transition.AnimatedContent(
                    modifier = Modifier.size(edge).coverSwipe(model, track.path).clip(shape)
                        .playerLink(tr("Открыть альбом"), openAlbum, showHover = false),
                    contentKey = { it.track.path },
                    transitionSpec = { trackEnter(animate) togetherWith trackExit(animate) },
                ) { shown ->
                    Cover(shown.cover, Modifier.fillMaxSize().lyricRotation(shown.track.path, spin, state.audio.playing),
                        shape, shown.track, true)
                }
            }
            val controls: @Composable (Modifier, Boolean) -> Unit = { bounds, expanded ->
                val compact = height < 630.dp || (expanded && height < 930.dp) || width < 890.dp
                Column(bounds, verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 14.dp)) {
                    if (!expanded) PlaybackCapsule(state, model, Stage.Now, timeline, { lyricsOpen = true })
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        transition.AnimatedContent(
                            modifier = Modifier.weight(1f).clipToBounds(),
                            contentKey = { it.track.path },
                            transitionSpec = { trackEnter(animate) togetherWith trackExit(animate) },
                        ) { shown ->
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(shown.track.displayTitle(),
                                    style = when {
                                        compact -> MaterialTheme.typography.headlineSmall
                                        expanded && width > 1800.dp -> MaterialTheme.typography.displayMedium
                                        else -> MaterialTheme.typography.displaySmall
                                    }, fontWeight = if (expanded) FontWeight.Bold else null,
                                    maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                                PlayerArtistLabel(
                                    shown.track, artists.takeIf { shown.track.path == track.path }.orEmpty(), openArtist,
                                    if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                                    if (expanded) palette.onPrimaryContainer else palette.onSurfaceVariant,
                                )
                                if (shown.track.path in state.downloadedPaths) DownloadedBadge()
                            }
                        }
                        if (!expanded) PlayerDownloadAction(state, model)
                    }
                    SeekBar(state, model, showFile = !expanded && settings.fileInfo, tight = compact || expanded)
                    if (!expanded) {
                        Transport(state, model, if (compact) 60.dp else 82.dp)
                        SecondaryControls(state, model)
                        VolumeControl(state, model, compact)
                    }
                }
            }
            val wide = width >= 730.dp
            val gap = if (width >= 1120.dp) 44.dp else 18.dp
            AnimatedContent(
                lyricsOpen, Modifier.fillMaxSize(), contentAlignment = Alignment.Center,
                transitionSpec = { routeEnter(animate) togetherWith routeExit(animate) },
                label = "Immersive lyrics",
            ) { expanded ->
                if (expanded && wide) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val edge = minOf(width * .32f, height * .50f, 760.dp)
                        Row(
                            Modifier.widthIn(max = 2420.dp).fillMaxWidth(if (width < 1080.dp) .91f else .84f)
                                .padding(vertical = if (height < 680.dp) 62.dp else 82.dp)
                                .heightIn(max = 1220.dp).fillMaxHeight(),
                            horizontalArrangement = Arrangement.spacedBy(width * .065f),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.width(edge), verticalArrangement = Arrangement.spacedBy(gap * .67f)) {
                                art(edge)
                                controls(Modifier.fillMaxWidth(), true)
                            }
                            Box(Modifier.weight(1f).fillMaxHeight().padding(top = 52.dp)) {
                                LyricsPane(state, model, timeline, immersive = true, showTools = showTools) {}
                            }
                        }
                        AnimatedVisibility(showTools, Modifier.align(Alignment.BottomCenter),
                            enter = appear, exit = disappear) {
                            Row(
                                Modifier.padding(bottom = if (height < 680.dp) 8.dp else 18.dp)
                                    .widthIn(max = 1050.dp).fillMaxWidth(.91f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(24.dp),
                            ) {
                                Box(Modifier.weight(1f)) { SecondaryControls(state, model) }
                                Transport(state, model, if (height < 680.dp) 48.dp else 58.dp, Modifier.weight(.92f))
                                Box(Modifier.weight(1f)) { VolumeControl(state, model, true) }
                            }
                        }
                    }
                } else if (expanded) {
                    Box(Modifier.fillMaxSize().padding(start = 22.dp, end = 22.dp, top = 72.dp, bottom = 16.dp)) {
                        LyricsPane(state, model, timeline) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                art(64.dp)
                                Text(track.displayTitle(), style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                } else if (wide) {
                    val edge = minOf(width * .43f, (height - 110.dp).coerceAtLeast(150.dp), 660.dp)
                    Row(
                        Modifier.fillMaxWidth(.90f).padding(vertical = 48.dp),
                        horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        art(edge)
                        controls(Modifier.widthIn(max = 510.dp).weight(1f, fill = false), false)
                    }
                } else {
                    Column(
                        Modifier.padding(top = 52.dp, bottom = 16.dp).fillMaxWidth(.86f),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        BoxWithConstraints(Modifier.weight(1f, fill = false)) {
                            art(minOf(maxWidth, maxHeight, 440.dp))
                        }
                        controls(Modifier.widthIn(max = 510.dp).fillMaxWidth(), false)
                    }
                }
            }
            AnimatedVisibility(showTools, Modifier.align(Alignment.TopEnd).padding(16.dp), enter = appear, exit = disappear) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (lyricsOpen) {
                        PlayerDownloadAction(state, model)
                        ToolIcon(Glyph.Lyrics, tr("Свернуть текст")) { lyricsOpen = false }
                    }
                    ToolIcon(Glyph.Close, tr("Выйти из полноэкранного режима"), onClick = exit)
                }
            }
        }
    }
}
