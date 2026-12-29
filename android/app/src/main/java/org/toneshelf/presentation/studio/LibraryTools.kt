@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.toneshelf.presentation.studio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.toneshelf.R
import org.toneshelf.data.model.Song
import org.toneshelf.data.model.Playlist
import android.widget.Toast
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.toneshelf.data.playlist.LibraryRule
import org.toneshelf.data.playlist.isServer
import org.toneshelf.presentation.viewmodel.PlayerViewModel
import org.toneshelf.presentation.viewmodel.PlaylistViewModel
import org.toneshelf.utils.GenreParser

@Composable
internal fun LibraryTools(player: PlayerViewModel, playlists: PlaylistViewModel) {
    var page by rememberSaveable { mutableIntStateOf(-1) }
    val close = { page = -1 }
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        listOf(stringResource(R.string.studio_rules_title), stringResource(R.string.studio_health)).forEachIndexed { index, title ->
            FilledTonalButton({ page = index }, Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp),
                contentPadding = PaddingValues(8.dp),
                shape = if (index == 0) RoundedCornerShape(28.dp, 10.dp, 10.dp, 28.dp)
                    else RoundedCornerShape(10.dp, 28.dp, 28.dp, 10.dp)) {
                Icon(if (index == 0) Icons.Rounded.AutoAwesome else Icons.Rounded.FactCheck, null, Modifier.size(19.dp))
                Spacer(Modifier.width(6.dp))
                Text(title, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    if (page >= 0) {
        val model: JournalViewModel = hiltViewModel()
        StudioDialog(if (page == 0) stringResource(R.string.studio_rules) else stringResource(R.string.studio_health), close) {
            StudioLoad(model::library) { library ->
                if (library.songs.isEmpty()) Text(stringResource(R.string.studio_library_empty))
                else if (page == 0) RuleEditor(library, player, playlists, close)
                else LibraryCheck(library.songs, model, player, close)
            }
        }
    }
}

@Composable
internal fun EditLibraryRule(
    playlist: Playlist, rule: LibraryRule, player: PlayerViewModel, playlists: PlaylistViewModel, close: () -> Unit
) {
    val model: JournalViewModel = hiltViewModel()
    StudioDialog(stringResource(R.string.studio_rules_title), close) {
        StudioLoad(model::library) { RuleEditor(it, player, playlists, close, playlist, rule) }
    }
}

@Composable
private fun RuleEditor(
    library: LibrarySnapshot, player: PlayerViewModel, playlists: PlaylistViewModel, close: () -> Unit,
    current: Playlist? = null, initialRule: LibraryRule = LibraryRule()
) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf(current?.name.orEmpty()) }
    var rule by remember { mutableStateOf(initialRule) }
    val colors = MaterialTheme.colorScheme
    val choices = listOf(0, 30, 60, 90)
    val intervals = listOf(stringResource(R.string.studio_no_limit), stringResource(R.string.studio_d30), stringResource(R.string.studio_d60), stringResource(R.string.studio_d90))
    val suggestions by produceState<List<String>>(emptyList(), library) {
        value = withContext(Dispatchers.Default) {
            library.songs.asSequence().flatMap { GenreParser.split(it.genre).asSequence() }
                .filterNot(GenreParser::isSourcePlaceholder).groupingBy { it }.eachCount().entries
                .sortedByDescending { it.value }.take(6).map { it.key }
        }
    }
    var creating by remember { mutableStateOf(false) }
    LaunchedEffect(playlists, current?.id) {
        if (current != null) return@LaunchedEffect
        playlists.playlistCreationEvent.collect { ok ->
            if (creating) {
                creating = false
                if (ok) { Toast.makeText(context, R.string.studio_created, Toast.LENGTH_SHORT).show(); close() }
                else Toast.makeText(context, R.string.studio_loading_error, Toast.LENGTH_SHORT).show()
            }
        }
    }
    val applied = rule
    // Retain the rows while a new filter is calculated so the viewport doesn't snap back.
    val preview by produceState<Pair<LibraryRule, List<Song>>?>(null, applied, library) {
        delay(140)
        value = applied to withContext(Dispatchers.Default) {
            applied.select(library.songs, library.favorites, library.plays)
        }
    }
    val pending = preview?.first != applied
    val list = preview?.second.orEmpty()
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.studio_playlist_note), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(name, { name = it.take(80) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.studio_name)) },
                    singleLine = true, shape = RoundedCornerShape(18.dp))
                StudioSegments(listOf(stringResource(R.string.studio_any), stringResource(R.string.studio_local), stringResource(R.string.studio_servers)), rule.source) { rule = rule.copy(source = it) }
                OutlinedTextField(rule.genre, { rule = rule.copy(genre = it.take(80)) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.studio_genre)) }, placeholder = { Text(stringResource(R.string.studio_genre_example)) }, singleLine = true,
                    shape = RoundedCornerShape(18.dp), trailingIcon = {
                        if (rule.genre.isNotBlank()) IconButton({ rule = rule.copy(genre = "") }) {
                            Icon(Icons.Rounded.Close, stringResource(R.string.studio_remove))
                        }
                    })
                if (suggestions.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (genre in suggestions) FilterChip(rule.genre == genre,
                        { rule = rule.copy(genre = if (rule.genre == genre) "" else genre.take(80)) }, { Text(genre) })
                }
                StudioToggle(stringResource(R.string.studio_fav_only), rule.favorites) { rule = rule.copy(favorites = it) }
                StudioToggle(stringResource(R.string.studio_never), rule.neverPlayed) { rule = rule.copy(neverPlayed = it, quietDays = 0) }
                if (!rule.neverPlayed) {
                    Text(stringResource(R.string.studio_not_recent), style = MaterialTheme.typography.titleSmall)
                    StudioSegments(intervals, choices.indexOf(rule.quietDays)) { rule = rule.copy(quietDays = choices[it]) }
                }
                Text(stringResource(R.string.studio_added_recent), style = MaterialTheme.typography.titleSmall)
                StudioSegments(intervals, choices.indexOf(rule.addedDays)) { rule = rule.copy(addedDays = choices[it]) }
                Button({
                    creating = true
                    val ids = list.map { it.id }
                    if (current == null) playlists.createPlaylist(name.trim(), songIds = ids, source = applied.encode())
                    else playlists.updateLibraryRule(current.id, name.trim(), ids, applied) { ok ->
                        creating = false
                        if (ok) close() else Toast.makeText(context, R.string.studio_loading_error, Toast.LENGTH_SHORT).show()
                    }
                }, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !creating && !pending && name.isNotBlank()) {
                    Icon(if (current == null) Icons.Rounded.Add else Icons.Rounded.Check, null)
                    Text(stringResource(if (current == null) R.string.studio_create else R.string.studio_save))
                }
                Box(Modifier.fillMaxWidth().heightIn(min = 28.dp), contentAlignment = Alignment.CenterStart) {
                    if (pending || creating) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if (list.isEmpty()) Text(stringResource(R.string.studio_preview_empty))
                    else Text(stringResource(R.string.studio_preview) + " · " + list.size, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
        itemsIndexed(list, key = { _, song -> song.id }) { _, song ->
            JournalRow(song, song.title, song.displayArtist, "") {
                if (pending || creating) return@JournalRow
                player.playSongs(list, song, name.ifBlank { context.getString(R.string.studio_rules) })
                close()
            }
        }
    }
}

@Composable
private fun LibraryCheck(songs: List<Song>, model: JournalViewModel, player: PlayerViewModel, close: () -> Unit) {
    var kind by rememberSaveable { mutableIntStateOf(0) }
    var iteration by remember { mutableIntStateOf(0) }
    val titles = listOf(stringResource(R.string.studio_duplicate), stringResource(R.string.studio_no_art), stringResource(R.string.studio_no_tags), stringResource(R.string.studio_no_file))
    Text(stringResource(R.string.studio_health_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    key(iteration) {
        StudioLoad({ model.diagnostics(songs) }) { groups ->
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 18.dp)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        repeat(2) { row ->
                            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                repeat(2) { col ->
                                    val index = row * 2 + col
                                    val selected = index == kind
                                    Surface({ kind = index }, Modifier.weight(1f).fillMaxHeight(),
                                        shape = RoundedCornerShape(if (selected) 28.dp else 15.dp),
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh) {
                                        Column(Modifier.padding(14.dp)) {
                                            Text(groups[index].size.toString(), style = MaterialTheme.typography.headlineMedium,
                                                fontWeight = FontWeight.Bold)
                                            Text(titles[index], style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(titles[kind], Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            IconButton({ iteration++ }) { Icon(Icons.Rounded.Refresh, stringResource(R.string.studio_reshuffle)) }
                        }
                        if (groups[kind].isEmpty()) Text(stringResource(R.string.studio_healthy))
                    }
                }
                itemsIndexed(groups[kind]) { _, song ->
                    val path = if (song.isServer) song.album else song.path
                    var expanded by remember(song.id, kind) { mutableStateOf(false) }
                    JournalRow(song, song.title, song.displayArtist, if (song.isServer) stringResource(R.string.studio_servers) else "") {
                        expanded = !expanded
                    }
                    if (expanded) {
                        Column(Modifier.padding(12.dp)) {
                            Text(path, style = MaterialTheme.typography.bodySmall)
                            if (kind != 3 && song !in groups[3]) TextButton({ player.playSong(song); close() }) {
                                Icon(Icons.Rounded.PlayArrow, null)
                                Text(stringResource(R.string.studio_play))
                            }
                        }
                    }
                }
            }
        }
    }
}
