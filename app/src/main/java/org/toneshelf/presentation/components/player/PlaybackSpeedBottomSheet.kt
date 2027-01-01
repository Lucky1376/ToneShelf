package org.toneshelf.presentation.components.player

import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.toneshelf.presentation.viewmodel.PlayerViewModel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.toneshelf.R
import org.toneshelf.presentation.components.PlaybackSpeedControls
import org.toneshelf.presentation.components.rememberModalSheetState
import org.toneshelf.ui.theme.RoundedSans
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybackSpeedBottomSheet(
    player: PlayerViewModel,
    onDismiss: () -> Unit,
) {
    val speed by player.playbackSpeed.collectAsStateWithLifecycle(initialValue = 1f)
    val linked = org.toneshelf.connect.linkActive(player.links)
    var onlyHere by remember { mutableStateOf(true) }
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val colorScheme = MaterialTheme.colorScheme

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                color = colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
            )
        },
        containerColor = colorScheme.surfaceContainerHigh,
        tonalElevation = 8.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (linked) Text(stringResource(R.string.shelf_linked_speed))
            else {
                androidx.compose.material3.FilterChip(
                    selected = onlyHere, onClick = { onlyHere = !onlyHere },
                    label = { Text(stringResource(if (onlyHere) R.string.shelf_speed_track else R.string.shelf_speed_global)) }
                )
                PlaybackSpeedControls(
                    speed = speed,
                    onSpeedChange = if (onlyHere) player::setTrackSpeed else player::setDefaultSpeed,
                    titleStyle = MaterialTheme.typography.headlineSmall.copy(
                        fontFamily = RoundedSans,
                        fontWeight = FontWeight.Bold
                    )
                )
            }

            Button(
                onClick = {
                    scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.action_done))
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}
