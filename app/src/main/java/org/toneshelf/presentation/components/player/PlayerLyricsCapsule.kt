package org.toneshelf.presentation.components.player

import android.animation.ValueAnimator
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.draw.clipToBounds
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.toneshelf.presentation.components.rememberInterpolatedPlaybackPosition
import org.toneshelf.presentation.components.timedLyricsWithInstrumentalRows
import org.toneshelf.presentation.studio.LocalLook
import org.toneshelf.presentation.studio.lineGlimmer
import org.toneshelf.utils.BubblesLine
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.LocalContentColor
import org.toneshelf.presentation.components.SyncedWordFlow
import org.toneshelf.presentation.components.buildLyricClusters
import org.toneshelf.data.preferences.LyricsWordHighlightStyle
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.toneshelf.R
import org.toneshelf.data.model.Lyrics

@Composable
internal fun PlayerLyricsCapsule(
    songTitle: String,
    lyrics: Lyrics?,
    playbackPosition: StateFlow<Long>,
    isPlaying: Boolean,
    playbackSpeed: Float,
    colors: ColorScheme,
    offsetMs: Long,
    durationMs: Long,
    onOpenLyrics: () -> Unit,
    onAudioOutput: () -> Unit,
    onHide: () -> Unit,
) {
    var showHidePrompt by remember { mutableStateOf(false) }
    if (showHidePrompt) {
        AlertDialog(
            onDismissRequest = { showHidePrompt = false },
            title = { Text(stringResource(R.string.toneshelf_hide_lyrics_panel)) },
            confirmButton = {
                TextButton(onClick = { showHidePrompt = false; onHide() }) { Text(stringResource(R.string.toneshelf_hide)) }
            },
            dismissButton = { TextButton(onClick = { showHidePrompt = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    val lines = remember(lyrics?.synced, offsetMs, durationMs) {
        timedLyricsWithInstrumentalRows(lyrics?.synced.orEmpty(), offsetMs, durationMs)
    }
    val hasWordTiming = remember(lines) { lines.any { !it.words.isNullOrEmpty() } }
    val animate = ValueAnimator.areAnimatorsEnabled()
    val position = rememberInterpolatedPlaybackPosition(
        sampledPosition = playbackPosition.collectAsStateWithLifecycle(),
        isPlaying = animate && isPlaying && hasWordTiming,
        playbackSpeed = playbackSpeed,
        positionOverrideMs = null,
    )
    val positionProvider: () -> Long = remember(position, offsetMs) {
        { (position.value + offsetMs).coerceAtLeast(0L) }
    }
    val shiftedPlayback = remember(playbackPosition, offsetMs) {
        playbackPosition.map { (it + offsetMs).coerceAtLeast(0L) }
    }
    val lineIndex by remember(lines, positionProvider, offsetMs) {
        derivedStateOf {
            val index = lines.binarySearchBy(positionProvider()) { it.time.toLong() }
            if (index >= 0) index else -index - 2
        }
    }
    val line = lines.getOrNull(lineIndex)
    val fallback = lyrics?.plain?.firstOrNull(String::isNotBlank) ?: songTitle
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)
            .lineGlimmer(lineIndex, colors.primary, isPlaying && LocalLook.current.gleam && LocalLook.current.effect != 0),
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
    ) {
        Row(
            Modifier.padding(start = 4.dp, end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onOpenLyrics) {
                Icon(painterResource(R.drawable.rounded_lyrics_24), stringResource(R.string.presentation_batch_g_player_cd_lyrics))
            }
            Box(
                Modifier.weight(1f).height(48.dp).clipToBounds()
                    .combinedClickable(onClick = onOpenLyrics, onLongClick = { showHidePrompt = true }),
                contentAlignment = Alignment.CenterStart,
            ) {
                AnimatedContent(
                    targetState = line,
                    transitionSpec = {
                        (fadeIn() + slideInVertically { it / 3 }) togetherWith
                            (fadeOut() + slideOutVertically { -it / 3 })
                    },
                    label = "lyric_line",
                ) { active ->
                    val clusters = remember(active) { buildLyricClusters(active?.words) }
                    val end = remember(lines, active) {
                        active?.let { current -> lines.firstOrNull { it.time > current.time }?.time }
                    }
                    if (active != null && active.line.isBlank() && clusters.isNullOrEmpty() &&
                        active.background?.text.isNullOrBlank()
                    ) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            BubblesLine(
                                positionFlow = shiftedPlayback,
                                time = active.time,
                                nextTime = end ?: Int.MAX_VALUE,
                                color = LocalContentColor.current,
                                animate = animate && isPlaying,
                            )
                        }
                    } else if (clusters.isNullOrEmpty()) {
                        Text(active?.line?.takeIf(String::isNotBlank) ?: active?.background?.text ?: fallback,
                            style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    } else {
                        val pages = remember(clusters) {
                            val groups = mutableListOf(clusters.take(1))
                            for (word in clusters.drop(1)) {
                                val page = groups.last()
                                if (page.sumOf { it.text.length + 1 } + word.text.length > 23) groups.add(listOf(word))
                                else groups[groups.lastIndex] = page + word
                            }
                            groups
                        }
                        val page by remember(pages, positionProvider) {
                            derivedStateOf {
                                val time = positionProvider()
                                pages.indexOfLast { it.first().startTimeMs <= time }.coerceAtLeast(0)
                            }
                        }
                        AnimatedContent(
                            targetState = page,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "lyricPage",
                        ) { pageIndex ->
                            val words = pages[pageIndex]
                            SyncedWordFlow(
                                clusters = words, positionProvider = positionProvider,
                                rangeStartMs = words.first().startTimeMs,
                                rangeEndMs = pages.getOrNull(pageIndex + 1)?.first()?.startTimeMs ?: end?.toLong()
                                    ?: words.last().words.last().endTime?.toLong() ?: (words.last().startTimeMs + 1000),
                                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                                reserveBoldWidth = false, highlightedColor = LocalContentColor.current,
                                unhighlightedColor = LocalContentColor.current.copy(alpha = 0.45f),
                                highlightStyle = if (animate) LyricsWordHighlightStyle.WIPE else LyricsWordHighlightStyle.CLASSIC,
                                emphasisEnabled = false,
                                lyricsAlignment = "left"
                            )
                        }
                    }
                }
            }
            IconButton(onClick = onAudioOutput) {
                Icon(Icons.Rounded.Speaker, stringResource(R.string.player_audio_output_title))
            }
        }
    }
}
