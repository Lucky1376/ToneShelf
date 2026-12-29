package org.toneshelf.presentation.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.launch
import org.toneshelf.R
import org.toneshelf.data.model.Song
import org.toneshelf.presentation.components.rememberModalSheetState
import org.toneshelf.presentation.viewmodel.PlayerViewModel
import org.toneshelf.utils.formatDuration

internal class ServiceTrackAction(
    val label: String,
    val icon: ImageVector,
    val category: String? = null,
    val onClick: () -> Unit,
)

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun ServiceTrackSheet(
    song: Song,
    player: PlayerViewModel,
    service: String,
    actions: List<ServiceTrackAction>,
    queueRestriction: String? = null,
    onDismiss: () -> Unit,
) {
    val sheet = rememberModalSheetState(skipPartiallyExpanded = true)
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(song.id) { haptics.performHapticFeedback(HapticFeedbackType.ContextClick) }
    fun select(action: () -> Unit) {
        if (closing) return
        closing = true
        haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
        scope.launch {
            try {
                sheet.hide()
                onDismiss()
                action()
            } finally {
                closing = false
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = colors.surfaceContainerLow) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MusicServiceArtwork(song.albumArtUriString, Modifier.size(72.dp).clip(RoundedCornerShape(18.dp)))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(listOfNotNull(service, song.duration.takeIf { it > 0 }?.let(::formatDuration)).joinToString("  ·  "),
                        color = colors.primary, style = type.labelMedium)
                    Text(song.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = type.titleLarge)
                    Text(song.artist, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        color = colors.onSurfaceVariant, style = type.bodyMedium)
                }
                FilledTonalIconButton(onClick = { select {} }) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.cd_close))
                }
            }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (next in listOf(true, false)) {
                    Button(
                        onClick = {
                            select { if (next) player.addSongNextToQueue(song) else player.addSongToQueue(song) }
                        },
                        enabled = queueRestriction == null,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        shapes = ButtonDefaults.shapes(
                            getQueueButtonShape(next), RoundedCornerShape(30.dp),
                        ),
                        colors = if (next) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 13.dp),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(if (next) Icons.Rounded.SkipNext else Icons.AutoMirrored.Rounded.QueueMusic, null)
                            Text(stringResource(if (next) R.string.yandex_music_play_next else R.string.yandex_music_queue),
                                textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            queueRestriction?.let { Text(it, color = colors.onSurfaceVariant, style = type.bodyMedium) }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                actions.forEachIndexed { index, item ->
                    SegmentedListItem(
                        onClick = { select(item.onClick) },
                        shapes = ListItemDefaults.segmentedShapes(index, actions.size),
                        leadingContent = { Icon(item.icon, null, tint = colors.primary) },
                        overlineContent = item.category?.let { category -> { Text(category) } },
                        trailingContent = if (item.category == null) null else {
                            { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.onSurfaceVariant) }
                        },
                        content = { Text(item.label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

private fun getQueueButtonShape(next: Boolean) = if (next) {
    RoundedCornerShape(24.dp, 8.dp, 8.dp, 24.dp)
} else {
    RoundedCornerShape(8.dp, 24.dp, 24.dp, 8.dp)
}
