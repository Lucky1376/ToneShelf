package pixelplayer.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.displayTitle

internal val PlaybackCapsuleHeight = 47.dp
internal val PlaybackCapsuleGap = 8.dp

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
    val timedLines = remember(state.lyrics) { state.lyrics.filter { it.timeMs != null } }
    val timestamps = remember(timedLines) { timedLines.mapNotNull { it.timeMs } }
    val active = lyricIndex(timestamps, state.audio.positionMs - state.lyricsOffsetMs)
    val line = timedLines.getOrNull(active)?.text?.takeIf(String::isNotBlank)
    val snippet = line ?: track?.displayTitle() ?: tr("Сейчас играет")
    val lyricsLabel = tr("Текст песни")
    val openLyrics = { onStage(if (stage == Stage.Lyrics) Stage.Now else Stage.Lyrics) }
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
                    .padding(start = 9.dp, end = 5.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                PixelIcon(if (line == null) Glyph.Music else Glyph.Lyrics, null, Modifier.size(16.dp), tint)
                AnimatedContent(
                    snippet, Modifier.weight(1f).clipToBounds(),
                    transitionSpec = { trackEnter(motion) togetherWith trackExit(motion) },
                    label = "Live lyric",
                ) { text ->
                    Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                }
            }
            if (track != null && state.serverTracks.none { it.path == track.path }) {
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
