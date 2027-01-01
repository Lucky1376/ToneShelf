package org.toneshelf.presentation.components.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import kotlinx.collections.immutable.persistentListOf
import org.toneshelf.R
import org.toneshelf.data.model.Song
import org.toneshelf.library.OrderEditor
import org.toneshelf.presentation.components.LocalMaterialTheme
import org.toneshelf.presentation.components.PlaylistBottomSheet
import org.toneshelf.presentation.components.TimerOptionsBottomSheet
import org.toneshelf.presentation.components.ToggleSegmentButton
import org.toneshelf.presentation.viewmodel.PlayerViewModel
import org.toneshelf.presentation.viewmodel.PlaylistViewModel

private val labels = linkedMapOf(
    "shuffle" to R.string.cd_shuffle, "repeat" to R.string.cd_repeat, "liked" to R.string.cd_favorite,
    "queue" to R.string.shelf_queue, "lyrics" to R.string.shelf_lyrics, "eq" to R.string.shelf_equalizer,
    "playlist" to R.string.cd_add_to_playlist, "timer" to R.string.shelf_timer, "speed" to R.string.setcat_playback_speed,
    "bookmark" to R.string.audio_bookmarks_cd_add, "info" to R.string.shelf_info
)

@Composable
internal fun PlayerButtonsEditor(player: PlayerViewModel, dismiss: () -> Unit) {
    val shelf by player.shelfOptions.collectAsStateWithLifecycle()
    OrderEditor(stringResource(R.string.shelf_buttons), labels.mapValues { stringResource(it.value) },
        shelf.buttons, LocalConfiguration.current.locales[0].language == "ru", dismiss,
        note = stringResource(R.string.shelf_buttons_note)) { result ->
        player.updateShelf { it.copy(buttons = result) }
    }
}

@Composable
internal fun PlayerActions(
    modifier: Modifier, player: PlayerViewModel, song: Song,
    shuffle: Boolean, busy: Boolean, repeat: Int, liked: Boolean, showLiked: Boolean,
    onShuffle: () -> Unit, onRepeat: () -> Unit, onLiked: () -> Unit, onLyrics: () -> Unit,
    onQueue: () -> Unit, onEqualizer: () -> Unit, onBookmark: () -> Unit, onInfo: () -> Unit
) {
    val shelf by player.shelfOptions.collectAsStateWithLifecycle()
    val scheme = LocalMaterialTheme.current
    val linked = org.toneshelf.connect.linkActive(player.links)
    val available = remember(shelf.buttons, showLiked, linked) {
        shelf.buttons.arranged(labels.keys).filterNot {
            !showLiked && it in listOf("liked", "playlist") || linked && it == "speed"
        }
    }
    var menu by remember(song.id) { mutableStateOf("") }
    val dismiss = { menu = "" }
    val speed by player.playbackSpeed.collectAsStateWithLifecycle(initialValue = 1f)
    val sleep by player.activeTimerDurationMinutes.collectAsStateWithLifecycle()
    fun active(command: String) = when (command) {
        "shuffle" -> shuffle
        "repeat" -> repeat != Player.REPEAT_MODE_OFF
        "liked" -> liked
        "timer" -> sleep != null
        "speed" -> speed != 1f
        else -> command == menu
    }
    fun icon(command: String) = when (command) {
        "shuffle" -> Icons.Rounded.Shuffle
        "repeat" -> if (repeat == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat
        "liked" -> if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder
        "queue" -> Icons.AutoMirrored.Rounded.QueueMusic
        "lyrics" -> Icons.Rounded.Lyrics
        "eq" -> Icons.Rounded.Equalizer
        "playlist" -> Icons.AutoMirrored.Rounded.PlaylistAdd
        "timer" -> Icons.Rounded.Bedtime
        "speed" -> Icons.Rounded.Speed
        "bookmark" -> Icons.Rounded.Bookmark
        "info" -> Icons.Rounded.Info
        else -> Icons.Rounded.MoreHoriz
    }
    fun runAction(command: String) {
        dismiss()
        when (command) {
            "shuffle" -> onShuffle()
            "repeat" -> onRepeat()
            "liked" -> onLiked()
            "queue" -> onQueue()
            "lyrics" -> onLyrics()
            "eq" -> onEqualizer()
            "bookmark" -> onBookmark()
            "info" -> onInfo()
            else -> menu = command
        }
    }
    BoxWithConstraints(modifier.clip(CircleShape).background(scheme.surfaceContainerLowest.copy(alpha = .7f), CircleShape).padding(6.dp)) {
        val maxItems = ((maxWidth.value / 52f).toInt() - 1).coerceIn(1, 5)
        val bar = remember(available, shelf.buttons, maxItems) {
            available.filterNot { it in shelf.buttons.hidden }.take(maxItems) + "more"
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            for (command in bar) key(command) {
                val favorite = command == "liked"
                val secondary = command == "repeat"
                ToggleSegmentButton(
                    Modifier.weight(1f).fillMaxHeight(), active = active(command), enabled = !busy || command != "shuffle",
                    activeColor = if (favorite) scheme.tertiaryFixed else if (secondary) scheme.secondaryFixed else scheme.primaryFixed,
                    activeContentColor = if (favorite) scheme.onTertiaryFixed else if (secondary) scheme.onSecondaryFixed else scheme.onPrimaryFixed,
                    inactiveColor = scheme.onSurface.copy(alpha = .07f), inactiveContentColor = scheme.onSurface,
                    activeCornerRadius = 60.dp, onClick = { runAction(command) }, imageVector = icon(command),
                    contentDesc = stringResource(labels[command] ?: R.string.shelf_more),
                    inactiveCornerRadius = if (command == bar.first() || command == bar.last()) 60.dp else 8.dp
                )
            }
        }
        Box(Modifier.align(Alignment.BottomEnd)) {
            DropdownMenu(expanded = menu == "more", onDismissRequest = dismiss) {
                for (command in available) if (command !in bar) {
                    DropdownMenuItem(
                        text = { Text(stringResource(labels.getValue(command))) },
                        leadingIcon = { Icon(icon(command), null) },
                        trailingIcon = { if (active(command)) Icon(Icons.Rounded.Check, null) },
                        enabled = command != "shuffle" || !busy,
                        onClick = { runAction(command) }
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(text = { Text(stringResource(R.string.shelf_buttons)) },
                    leadingIcon = { Icon(Icons.Rounded.Tune, null) }, onClick = { menu = "edit" })
            }
        }
    }
    when (menu) {
        "edit" -> PlayerButtonsEditor(player, dismiss)
        "playlist" -> PlaylistBottomSheet(
            playlistUiState = hiltViewModel<PlaylistViewModel>().uiState.collectAsStateWithLifecycle().value,
            songs = persistentListOf(song), onDismiss = dismiss, bottomBarHeight = 0.dp, playerViewModel = player
        )
        "timer" -> TimerOptionsBottomSheet(
            activeTimerValueDisplay = player.activeTimerValueDisplay.collectAsStateWithLifecycle().value,
            activeTimerDurationMinutes = sleep, playCount = player.playCount.collectAsStateWithLifecycle().value,
            isEndOfTrackTimerActive = player.isEndOfTrackTimerActive.collectAsStateWithLifecycle().value,
            onDismiss = dismiss, onPlayCounter = player::playCounted, onCancelCountedPlay = { player.cancelCountedPlay() },
            onSetPredefinedTimer = player::setSleepTimer, onSetEndOfTrackTimer = player::setEndOfTrackTimer,
            onOpenCustomTimePicker = {}, onCancelTimer = { player.cancelSleepTimer() }
        )
        "speed" -> PlaybackSpeedBottomSheet(player, dismiss)
    }
}
