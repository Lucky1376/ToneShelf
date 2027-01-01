package org.toneshelf.presentation.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.toneshelf.R
import org.toneshelf.data.model.Song
import org.toneshelf.presentation.utils.getSegmentedItemShape
import org.toneshelf.presentation.viewmodel.PlayerViewModel
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
internal fun FavoriteOrderList(
    songs: List<Song>, listState: LazyListState, player: PlayerViewModel, bottomInset: Dp, move: (Int, Int) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val currentMove by rememberUpdatedState(move)
    val state = rememberReorderableLazyListState(listState) { from, to -> currentMove(from.index, to.index) }
    val up = stringResource(R.string.shelf_order_up)
    val down = stringResource(R.string.shelf_order_down)
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), state = listState,
        contentPadding = PaddingValues(bottom = bottomInset + 112.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(songs, key = { _, song -> song.id }, contentType = { _, _ -> "song" }) { index, song ->
            ReorderableItem(state, song.id) { dragging ->
                val shape = getSegmentedItemShape(index, songs.size)
                Surface(shape = shape, color = if (dragging) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(44.dp)
                            .draggableHandle(onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) })
                            .semantics {
                                customActions = listOfNotNull(
                                    if (index > 0) CustomAccessibilityAction(up) { currentMove(index, index - 1); true } else null,
                                    if (index < songs.lastIndex) CustomAccessibilityAction(down) { currentMove(index, index + 1); true } else null
                                )
                            }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.DragIndicator, song.title, Modifier.size(23.dp))
                        }
                        LibraryPlaybackAwareSongItem(song, player, Modifier.weight(1f), customShape = shape,
                            onMoreOptionsClick = {}, showMoreOptionsButton = false, onClick = {})
                    }
                }
            }
        }
    }
}
