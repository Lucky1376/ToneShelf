package pixelplayer.desktop.ui

import pixelplayer.desktop.online.isJioSaavnStream

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.displayTitle

internal val PlaybackCapsuleHeight = 47.dp
internal val PlaybackCapsuleGap = 8.dp
private val lyricLineHeight = 16.sp
private const val visibleLyricLines = 2

@Composable
internal fun PlaybackCapsule(
    state: PlayerState,
    model: PlayerModel,
    stage: Stage,
    onStage: (Stage) -> Unit,
    editTrack: (Track) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalPixelMotion.current
    val track = state.current
    val timedLines = rememberTimedLyricRows(state)
    val timestamps = remember(timedLines) { timedLines.mapNotNull { it.timeMs } }
    val line = if (timestamps.isEmpty()) null else {
        val position = model.collectPlaybackPosition(track?.path)
        val offset = state.lyricsOffsetMs
        val active by remember(timestamps, position, offset) {
            derivedStateOf(structuralEqualityPolicy()) { lyricIndex(timestamps, position.value - offset) }
        }
        timedLines.getOrNull(active)?.text
    }
    val snippet = (line ?: track?.displayTitle() ?: tr("Сейчас играет")) to (line == null)
    val lyricsLabel = tr("Текст песни")
    val openLyrics = { onStage(if (stage == Stage.Lyrics) Stage.Now else Stage.Lyrics) }
    val lyricViewportHeight = with(LocalDensity.current) { (lyricLineHeight * visibleLyricLines.toFloat()).toDp() + 2.dp }
        .coerceAtMost(PlaybackCapsuleHeight - 4.dp)
    Surface(
        Modifier.fillMaxWidth().padding(bottom = PlaybackCapsuleGap), shape = CircleShape,
        color = if (track != null) colors.secondaryContainer else colors.surfaceContainer,
        contentColor = if (track != null) colors.onSecondaryContainer else colors.onSurface,
    ) {
        val tint = LocalContentColor.current
        Row(
            Modifier.fillMaxWidth().height(PlaybackCapsuleHeight).padding(horizontal = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                Modifier.weight(1f).clip(CircleShape)
                    .clickable(enabled = track != null && stage != Stage.Lyrics, onClickLabel = lyricsLabel, onClick = openLyrics)
                    .padding(start = 9.dp, end = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                TrackDownloadBadge(track)
                AnimatedContent(
                    snippet, Modifier.weight(1f).height(lyricViewportHeight).clipToBounds(),
                    contentAlignment = Alignment.CenterStart,
                    transitionSpec = { trackEnter(motion) togetherWith trackExit(motion) },
                    label = "Live lyric",
                ) { (text, showTrackTitle) ->
                    if (!showTrackTitle && text.isBlank()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            InstrumentalNotes(state.audio.playing && motion && state.playback.lyricsMotion, 16.dp)
                        }
                        return@AnimatedContent
                    }
                    val scroll = rememberScrollState()
                    var lineCount by remember { mutableIntStateOf(0) }
                    val overflow = scroll.maxValue
                    val speed = with(LocalDensity.current) { 28.dp.toPx() }
                    LaunchedEffect(motion, lineCount, overflow, text) {
                        if (motion && lineCount > visibleLyricLines && overflow in 1 until Int.MAX_VALUE) {
                            delay(1000)
                            if (scroll.value == 0 && !scroll.isScrollInProgress) {
                                val duration = (overflow / speed * 1_000).toInt().coerceIn(450, 8_000)
                                scroll.animateScrollTo(overflow, tween(durationMillis = duration, easing = LinearEasing))
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        PixelIcon(if (showTrackTitle) Glyph.Music else Glyph.Lyrics, null, Modifier.size(16.dp), tint)
                        Text(
                            text,
                            Modifier.weight(1f).verticalScroll(scroll),
                            style = MaterialTheme.typography.labelLarge.copy(
                                lineHeight = lyricLineHeight,
                                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                            ),
                            onTextLayout = { lineCount = it.lineCount },
                        )
                    }
                }
            }
            if (track != null && !isJioSaavnStream(track.path) && state.serverTracks.none { it.path == track.path }) {
                ToolIcon(Glyph.Edit, tr("Изменить теги"), Modifier.size(36.dp), tint = tint) { editTrack(track) }
            }
            CapsuleToggle(Glyph.Lyrics, lyricsLabel, stage == Stage.Lyrics, enabled = track != null, action = openLyrics)
            CapsuleToggle(Glyph.Queue, tr("Очередь"), stage == Stage.Queue) {
                onStage(if (stage == Stage.Queue) Stage.Now else Stage.Queue)
            }
            AudioOutputPicker(model, tint)
        }
    }
}

@Composable
private fun CapsuleToggle(glyph: Glyph, label: String, selected: Boolean, enabled: Boolean = true, action: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.clip(CircleShape).then(if (selected) Modifier.background(colors.primary) else Modifier)) {
        ToolIcon(glyph, label, Modifier.size(36.dp),
            tint = if (selected) colors.onPrimary else LocalContentColor.current, enabled = enabled, onClick = action)
    }
}
