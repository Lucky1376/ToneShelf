package org.toneshelf.presentation.screens

import org.toneshelf.library.isPinned
import androidx.compose.material3.Icon
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.toneshelf.R
import org.toneshelf.connect.isLinkSource
import org.toneshelf.data.model.Album
import org.toneshelf.data.model.Playlist
import org.toneshelf.data.model.Song
import org.toneshelf.library.*
import org.toneshelf.presentation.components.PlaylistCover
import org.toneshelf.presentation.components.SmartImage
import org.toneshelf.presentation.navigation.Screen
import org.toneshelf.presentation.navigation.navigateSafely
import org.toneshelf.presentation.viewmodel.PlayerViewModel
import org.toneshelf.presentation.viewmodel.PlaylistViewModel

internal fun Song.canPinOnHome() = isLinkSource() || contentUriString.startsWith("toneshelf-cue:")
internal fun Song.pinKey() = homeKey("song", title, displayArtist, duration)
internal fun Album.pinKey() = homeKey("album", title, albumArtist?.takeIf { it.isNotBlank() } ?: artist)
internal fun Playlist.pinKey() = homeKey("playlist", name)
internal fun PlayerViewModel.pin(kind: String, key: String) = updateShelf { it.copy(pins = it.pins.togglePin(kind, key)) }

internal fun homeLabels() = linkedMapOf(
    "mix" to R.string.shelf_mix, "pins" to R.string.shelf_pins, "recap" to R.string.shelf_recap,
    "daily" to R.string.shelf_daily, "recent" to R.string.shelf_recent,
    "added" to R.string.shelf_added, "stats" to R.string.shelf_stats
)

internal fun homeRows(
    sections: List<String>, wide: Boolean, defaultOrder: Boolean,
    pins: Boolean, recap: Boolean, daily: Boolean, recent: Boolean, added: Boolean
): List<String> {
    val rows = sections.filter {
        when (it) {
            "pins" -> pins
            "recap" -> recap
            "daily" -> daily
            "recent" -> recent
            "added" -> added
            else -> true
        }
    }.toMutableList()
    if (wide && "daily" in rows && "stats" in rows && (defaultOrder || rows.indexOf("stats") == rows.indexOf("daily") + 1)) {
        rows.remove("stats")
        rows[rows.indexOf("daily")] = "dashboard"
        if (defaultOrder && rows.remove("recent")) rows.add(rows.indexOf("dashboard"), "recent")
    }
    return rows
}

@Composable
internal fun HomeEditor(player: PlayerViewModel, dismiss: () -> Unit) {
    val shelf by player.shelfOptions.collectAsStateWithLifecycle()
    OrderEditor(stringResource(R.string.shelf_home), homeLabels().mapValues { stringResource(it.value) },
        shelf.home, LocalConfiguration.current.locales[0].language == "ru", dismiss) { order ->
        player.updateShelf { it.copy(home = order) }
    }
}

internal data class HomeEntry(val pin: HomePin, val title: String, val artist: String?, val art: String?,
    val song: Song? = null, val album: Album? = null, val playlist: Playlist? = null)

@Composable
internal fun rememberHomePins(player: PlayerViewModel, pins: List<HomePin>): List<HomeEntry> {
    if (pins.none { it.pinned }) return emptyList()
    val songs by player.allSongsFlow.collectAsStateWithLifecycle()
    val albums by player.albumsFlow.collectAsStateWithLifecycle()
    val lists = if (pins.any { it.pinned && it.kind == "playlist" }) {
        hiltViewModel<PlaylistViewModel>().uiState.collectAsStateWithLifecycle().value.playlists
    } else emptyList()
    val items by produceState(emptyList<HomeEntry>(), pins, songs, albums, lists) {
        value = withContext(Dispatchers.Default) {
            val singles = pins.matching("song", songs) { if (it.canPinOnHome()) it.pinKey() else "" }
            val records = pins.matching("album", albums, Album::pinKey)
            val playlists = pins.matching("playlist", lists, Playlist::pinKey)
            pins.mapNotNull { pin ->
                singles[pin.key]?.let { HomeEntry(pin, it.title, it.displayArtist, it.albumArtUriString, song = it) }
                    ?: records[pin.key]?.let { HomeEntry(pin, it.title, it.artist, it.albumArtUriString, album = it) }
                    ?: playlists[pin.key]?.let { HomeEntry(pin, it.name, null, null, playlist = it) }
            }
        }
    }
    return items
}

@Composable
internal fun PinnedRail(items: List<HomeEntry>, player: PlayerViewModel, nav: NavController) {
    val title = stringResource(R.string.shelf_pins)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.titleLarge)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            items(items, key = { it.pin.key }) { item ->
                ElevatedCard(onClick = {
                    when {
                        item.song != null -> player.showAndPlaySong(item.song, listOf(item.song), title)
                        item.album != null -> nav.navigateSafely(Screen.AlbumDetail.createRoute(item.album.id))
                        item.playlist != null -> nav.navigateSafely(Screen.PlaylistDetail.createRoute(item.playlist.id))
                    }
                }, modifier = Modifier.width(150.dp), shape = RoundedCornerShape(24.dp)) {
                    Box {
                        if (item.playlist != null) {
                            val songs by player.allSongsFlow.collectAsStateWithLifecycle()
                            val covers = remember(item.playlist, songs) {
                                val ids = item.playlist.songIds.take(4).toSet()
                                songs.asSequence().filter { it.id in ids }.take(4).toList().toImmutableList()
                            }
                            PlaylistCover(item.playlist, covers, Modifier.size(150.dp), size = 150.dp)
                        } else SmartImage(item.art, null, Modifier.size(150.dp), shape = RoundedCornerShape(20.dp))
                        FilledTonalIconButton({ player.pin(item.pin.kind, item.pin.key) }, Modifier.align(Alignment.TopEnd)) {
                            Icon(Icons.Rounded.PushPin, stringResource(R.string.shelf_unpin), Modifier.size(20.dp))
                        }
                    }
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(item.artist ?: stringResource(R.string.shelf_playlist), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
internal fun HomePinButton(player: PlayerViewModel, kind: String, pin: String, enabled: Boolean = true) {
    val shelf by player.shelfOptions.collectAsStateWithLifecycle()
    val pinned = shelf.pins.isPinned(pin)
    val label = stringResource(if (pinned) R.string.shelf_unpin else R.string.shelf_pin)
    FilledTonalIconToggleButton(checked = pinned, onCheckedChange = { player.pin(kind, pin) }, enabled = enabled) {
        Icon(if (pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin, label)
    }
}
