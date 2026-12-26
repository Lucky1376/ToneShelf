package pixelplayer.desktop.ui

import pixelplayer.desktop.i18n.tr

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.library.displayTitle

@Composable
internal fun ImmersivePlayer(
    state: PlayerState, model: PlayerModel, cover: CoverData?, exit: () -> Unit,
    openAlbum: (() -> Unit)?, artists: List<ArtistOption>, openArtist: (String) -> Unit,
) {
    val palette = MaterialTheme.colorScheme
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }
    Surface(
        Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent { key ->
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
                listOf(palette.primaryContainer, palette.primary.copy(alpha = .085f), Color.Transparent),
                center = Offset(size.width * if (wide) .28f else .50f, size.height * .42f),
                radius = size.maxDimension * .65f,
            )
            val shade = Brush.verticalGradient(listOf(Color.Transparent, palette.surfaceContainerLowest))
            onDrawBehind {
                drawRect(accent)
                drawRect(shade)
            }
        }) {
            val width = maxWidth
            val height = maxHeight
            ToolIcon(Glyph.Close, tr("Выйти из полноэкранного режима"), Modifier.align(Alignment.TopEnd).padding(18.dp), onClick = exit)
            if (state.current == null) {
                Hint(tr("Пока тишина"), tr("Открой аудиофайл"), modifier = Modifier.fillMaxSize().padding(top = 60.dp)) {
                    androidx.compose.material3.FilledTonalButton(onClick = { selectAudio()?.let(model::openFile) }) { Text(tr("Открыть файл")) }
                }
                return@BoxWithConstraints
            }
            val track = state.current
            val settings = state.appearance
            val shape = rememberPlayerArtworkShape(settings.artworkShape, settings.artworkCornerRadiusDp.dp, settings.artworkPetalCount)
            val transition = updateTransition(PlayerTrackFrame(track, cover), label = "Immersive track")
            val animate = LocalPixelMotion.current
            val art: @Composable (Modifier) -> Unit = { bounds ->
                transition.AnimatedContent(
                    modifier = bounds.coverSwipe(model, track.path).clip(shape)
                        .playerLink(tr("Открыть альбом"), openAlbum, showHover = false),
                    contentKey = { it.track.path },
                    transitionSpec = { trackEnter(animate) togetherWith trackExit(animate) },
                ) { shown -> Cover(shown.cover, Modifier.fillMaxSize(), shape, shown.track, true) }
            }
            val controls: @Composable (Modifier) -> Unit = { bounds ->
                Column(bounds, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        transition.AnimatedContent(
                            modifier = Modifier.weight(1f).clipToBounds(),
                            contentKey = { it.track.path },
                            transitionSpec = { trackEnter(animate) togetherWith trackExit(animate) },
                        ) { shown ->
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(shown.track.displayTitle(), style = MaterialTheme.typography.displaySmall,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                PlayerArtistLabel(
                                    shown.track, artists.takeIf { shown.track.path == track.path }.orEmpty(), openArtist,
                                    MaterialTheme.typography.titleLarge, palette.onSurfaceVariant,
                                )
                                if (shown.track.path in state.downloadedPaths) DownloadedBadge()
                            }
                        }
                        PlayerDownloadAction(state, model)
                    }
                    SeekBar(state, model, showFile = settings.fileInfo)
                    Transport(state, model, if (height < 600.dp) 64.dp else 82.dp)
                    SecondaryControls(state, model)
                    VolumeControl(state, model, height < 600.dp)
                }
            }
            if (width >= 730.dp) {
                val edge = minOf(width * .43f, (height - 110.dp).coerceAtLeast(150.dp), 660.dp)
                Row(
                    Modifier.align(Alignment.Center).fillMaxWidth(.90f).padding(vertical = 56.dp),
                    horizontalArrangement = Arrangement.spacedBy(44.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    art(Modifier.size(edge))
                    controls(Modifier.widthIn(max = 510.dp).weight(1f, fill = false))
                }
            } else {
                val edge = minOf(width * .72f, (height - 390.dp).coerceAtLeast(100.dp), 440.dp)
                Column(
                    Modifier.align(Alignment.Center).padding(top = 48.dp, bottom = 16.dp).fillMaxWidth(.86f),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    art(Modifier.size(edge))
                    controls(Modifier.widthIn(max = 510.dp).fillMaxWidth())
                }
            }
        }
    }
}
