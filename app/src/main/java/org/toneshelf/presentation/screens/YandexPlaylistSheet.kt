@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package org.toneshelf.presentation.screens

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.toneshelf.R
import org.toneshelf.data.model.Song
import org.toneshelf.data.yandexmusic.YandexMusicException
import org.toneshelf.data.yandexmusic.YandexPlaylist
import org.toneshelf.data.yandexmusic.YandexRelease
import org.toneshelf.presentation.components.rememberModalSheetState
import org.toneshelf.presentation.viewmodel.YandexMusicViewModel

@Composable
internal fun YandexPlaylistButton(label: Int, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.fillMaxWidth(), shapes = ButtonDefaults.shapes()) {
        Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(label))
    }
}

@Composable
internal fun YandexPlaylistSheet(
    viewModel: YandexMusicViewModel, song: Song?, destination: YandexRelease?, onDismiss: () -> Unit,
) {
    val creating = song == null && destination == null
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var writing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var playlists by remember { mutableStateOf(emptyList<YandexPlaylist>()) }
    var likes by remember { mutableStateOf(emptyList<Song>()) }
    var next by remember { mutableStateOf<Int?>(0) }
    var loading by remember { mutableStateOf(!creating) }
    val sheet = rememberModalSheetState(skipPartiallyExpanded = true, confirmValueChange = { !writing || it != SheetValue.Hidden })

    fun loadChoices() {
        loading = true
        error = null
        scope.launch {
            try {
                if (song != null) {
                    playlists = viewModel.playlistChoices()
                    next = null
                } else {
                    val results = viewModel.likedTracks(next ?: return@launch)
                    likes = (likes + results.tracks.map { it.track }).distinctBy { it.id }
                    next = results.nextPage
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = (e as? YandexMusicException)?.reason?.messageResource() ?: R.string.yandex_music_request_failed
            } finally {
                loading = false
            }
        }
    }

    fun save(title: String, kind: Long? = null, track: Song? = null) {
        if (writing || title.isBlank()) return
        writing = true
        error = null
        scope.launch {
            try {
                val message = if (creating) {
                    viewModel.createPlaylist(title)
                    R.string.service_playlist_created
                } else if (viewModel.addToPlaylist(requireNotNull(kind), requireNotNull(track))) {
                    R.string.service_track_added
                } else R.string.service_track_duplicate
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                Toast.makeText(context, context.getString(message, title), Toast.LENGTH_SHORT).show()
                writing = false
                sheet.hide()
                onDismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = (e as? YandexMusicException)?.reason?.messageResource() ?: R.string.yandex_music_request_failed
            } finally {
                writing = false
            }
        }
    }

    LaunchedEffect(Unit) { if (!creating) loadChoices() }
    val colors = MaterialTheme.colorScheme
    val title = when {
        creating -> R.string.yandex_music_new_playlist
        destination != null -> R.string.service_from_likes
        else -> R.string.cd_add_to_playlist
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = colors.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 18.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = RoundedCornerShape(18.dp), color = colors.primaryContainer) {
                    Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, Modifier.padding(12.dp).size(28.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
                    Text(song?.title ?: destination?.title ?: stringResource(R.string.service_private_playlist),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalIconButton(onClick = onDismiss, enabled = !writing) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.cd_close))
                }
            }
            if (writing) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(stringResource(it), color = colors.error) }
            if (creating) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(focus) { focus.requestFocus() }
                TextField(
                    value = name, onValueChange = { name = it.take(150); error = null },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                    readOnly = writing, shape = RoundedCornerShape(20.dp),
                    colors = TextFieldDefaults.colors(focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent),
                    label = { Text(stringResource(R.string.yandex_music_playlist_name)) },
                    leadingIcon = { Icon(Icons.Rounded.MusicNote, null) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save(name.trim()) }),
                )
                Button(onClick = { save(name.trim()) }, enabled = name.isNotBlank() && !writing,
                    modifier = Modifier.fillMaxWidth(), shapes = ButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.Add, null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.yandex_music_create))
                }
            } else {
                val empty = likes.isEmpty() && playlists.isEmpty()
                if (loading && empty) ContainedLoadingIndicator(Modifier.align(Alignment.CenterHorizontally))
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (song != null) itemsIndexed(playlists, key = { _, it -> it.kind }) { index, item ->
                        val count = item.trackCount?.toInt()
                        PlaylistChoice(index, playlists.size, item.title, item.cover,
                            count?.let { pluralStringResource(R.plurals.song_count, it, it) }) {
                            save(item.title, item.kind, song)
                        }
                    }
                    if (destination != null) itemsIndexed(likes, key = { _, it -> it.id }) { index, item ->
                        PlaylistChoice(index, likes.size, item.title, item.albumArtUriString, item.artist) {
                            save(destination.title, destination.id, item)
                        }
                    }
                    if (error != null && !writing && (empty || next != null)) item {
                        FilledTonalButton(onClick = ::loadChoices) { Text(stringResource(R.string.yandex_music_retry)) }
                    } else if (!loading && empty) item { Text(stringResource(R.string.yandex_music_empty)) }
                    else if (!empty && next != null) item { ServiceMore(loading, ::loadChoices) }
                }
            }
        }
    }
}

@Composable
private fun PlaylistChoice(index: Int, size: Int, title: String, cover: String?, subtitle: String?, onClick: () -> Unit) {
    SegmentedListItem(
        onClick = onClick, shapes = ListItemDefaults.segmentedShapes(index, size),
        leadingContent = { MusicServiceArtwork(cover, Modifier.size(46.dp)) },
        supportingContent = subtitle?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        trailingContent = { Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.primary) },
        content = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
    )
}
