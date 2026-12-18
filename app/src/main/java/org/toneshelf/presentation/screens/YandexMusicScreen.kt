package org.toneshelf.presentation.screens

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import coil.compose.AsyncImage
import org.toneshelf.R
import org.toneshelf.data.model.Song
import org.toneshelf.data.yandexmusic.YandexCatalog
import org.toneshelf.data.yandexmusic.YandexEdition
import org.toneshelf.data.yandexmusic.YandexRelease
import org.toneshelf.data.yandexmusic.yandexTrackId
import org.toneshelf.presentation.viewmodel.PlayerViewModel
import org.toneshelf.presentation.viewmodel.YandexMusicViewModel
import org.toneshelf.presentation.viewmodel.YandexPage
import java.text.NumberFormat

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun YandexMusicScreen(
    viewModel: YandexMusicViewModel,
    player: PlayerViewModel,
    parentPadding: PaddingValues,
    initialArtistId: Long = 0L,
    initialAlbumId: Long = 0L,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val likedIds by viewModel.likedIds.collectAsStateWithLifecycle()
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val page = state.page
    val search = page as? YandexPage.Search
    val detail = when (page) {
        is YandexPage.Detail -> page.release
        is YandexPage.ArtistTracks -> page.artist
        is YandexPage.ArtistReleases -> page.artist
        else -> null
    }
    val screenName = stringResource(R.string.yandex_music)
    val waveName = stringResource(R.string.yandex_music_wave)
    val queueName = detail?.title ?: if (page == YandexPage.Wave) waveName else screenName
    var searchText by rememberSaveable { mutableStateOf("") }
    var selectedSong by remember { mutableStateOf<Song?>(null) }
    var createPlaylist by rememberSaveable { mutableStateOf(false) }
    var playlistName by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val uriHandler = LocalUriHandler.current
    val plusAvailable = profile?.hasPlus == true
    LaunchedEffect(initialArtistId, initialAlbumId, profile?.uid) {
        if (profile != null) {
            when {
                initialArtistId > 0L -> viewModel.show(YandexPage.Detail(YandexRelease(initialArtistId, screenName, YandexCatalog.ARTIST)))
                initialAlbumId > 0L -> {
                    val playingAlbum = player.stablePlayerState.value.currentSong?.album.orEmpty()
                    viewModel.show(YandexPage.Detail(YandexRelease(initialAlbumId, playingAlbum.ifBlank { screenName }, YandexCatalog.ALBUM)))
                }
            }
        }
    }

    fun submitSearch(category: YandexCatalog = YandexCatalog.TRACK) {
        val query = searchText.trim()
        if (query.isNotBlank()) {
            focus.clearFocus()
            viewModel.show(YandexPage.Search(query, category))
        }
    }

    BackHandler(enabled = state.canGoBack, onBack = viewModel::goBack)

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.canGoBack) {
                IconButton(onClick = viewModel::goBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.music_services_back))
                }
            }
            Text(state.artist?.artist?.title ?: detail?.title ?: screenName, style = MaterialTheme.typography.headlineSmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }

        if (detail == null) {
            OutlinedTextField(
                value = searchText,
                onValueChange = { searchText = it.take(200) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                label = { Text(stringResource(R.string.yandex_music_search)) },
                singleLine = true,
                trailingIcon = {
                    IconButton(onClick = { submitSearch() }, enabled = searchText.isNotBlank()) {
                        Icon(Icons.Rounded.Search, stringResource(R.string.yandex_music_search))
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
            )
            YandexFilterRow {
                FilterChip(page == YandexPage.Collection, { viewModel.show(YandexPage.Collection) },
                    label = { Text(stringResource(R.string.yandex_music_likes)) })
                FilterChip(page == YandexPage.Playlists, { viewModel.show(YandexPage.Playlists) },
                    label = { Text(stringResource(R.string.yandex_music_playlists)) })
                FilterChip(page == YandexPage.Wave, { viewModel.show(YandexPage.Wave) },
                    label = { Text(waveName) })
            }
        }

        if (search != null) {
            YandexFilterRow {
                YandexCatalog.entries.forEach { category ->
                    FilterChip(search.category == category, {
                        viewModel.show(YandexPage.Search(search.query, category))
                    }, label = { Text(stringResource(category.labelResource())) })
                }
            }
        }

        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        key(page) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    horizontal = 16.dp,
                    vertical = 6.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (page == YandexPage.Playlists) {
                    item {
                        TextButton(onClick = { createPlaylist = true }) {
                            Text(stringResource(R.string.yandex_music_new_playlist))
                        }
                    }
                }

                val artist = state.artist
                if (detail != null) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            YandexArtwork(detail.cover, Modifier.size(112.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                detail.attribution?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                                val facts = listOfNotNull(
                                    detail.year?.toString(),
                                    detail.edition?.let { stringResource(it.labelResource()) },
                                ).joinToString(" · ")
                                if (facts.isNotEmpty()) Text(facts, style = MaterialTheme.typography.bodyMedium)
                                artist?.listeners?.let {
                                    Text(stringResource(R.string.yandex_music_listeners, NumberFormat.getInstance().format(it)))
                                }
                                artist?.description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                }

                if (state.tracks.isNotEmpty()) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = plusAvailable, onClick = {
                                viewModel.queueFor(state.tracks, state.tracks.first().track, player, queueName)
                            }) { Text(stringResource(R.string.yandex_music_play)) }
                            if (page != YandexPage.Wave) {
                                TextButton(enabled = plusAvailable, onClick = {
                                    val tracks = state.tracks.shuffled()
                                    viewModel.queueFor(tracks, tracks.first().track, player, queueName)
                                }) { Text(stringResource(R.string.yandex_music_shuffle)) }
                            }
                        }
                        if (!plusAvailable) Text(stringResource(R.string.yandex_music_plus_required))
                    }
                }

                if (artist != null) {
                    item {
                        ArtistSectionHeader(R.string.yandex_music_top_tracks) {
                            viewModel.open(YandexPage.ArtistTracks(artist.artist))
                        }
                    }
                }
                items(state.tracks, key = { "track-" + it.track.id }) { item ->
                    val liked = yandexTrackId(item.track.path)?.substringBefore(':') in likedIds.orEmpty()
                    LibraryPlaybackAwareSongItem(
                        song = item.track.copy(isFavorite = liked),
                        playerViewModel = player,
                        onSwipeToQueue = if (plusAvailable) ({ player.addSongToQueue(item.track) }) else null,
                        onMoreOptionsClick = { selectedSong = item.track },
                        onClick = {
                            if (plusAvailable) viewModel.queueFor(state.tracks, item.track, player, queueName)
                            else selectedSong = item.track
                        },
                    )
                }

                if (state.releases.isNotEmpty()) {
                    releaseRows("results", state.releases, state.releases.first().catalog == YandexCatalog.ALBUM) {
                        viewModel.open(YandexPage.Detail(it))
                    }
                }

                if (artist != null) {
                    artistSection("recent", R.string.yandex_music_latest_releases, artist.latest, true) {
                        viewModel.open(YandexPage.Detail(it))
                    }
                    if (artist.releases.isNotEmpty()) {
                        item {
                            ArtistSectionHeader(R.string.yandex_music_albums) {
                                viewModel.open(YandexPage.ArtistReleases(artist.artist))
                            }
                        }
                        releaseRows("artist-albums", artist.releases, true) { viewModel.open(YandexPage.Detail(it)) }
                    }
                    artistSection("appearances", R.string.yandex_music_feat, artist.appearances, true) {
                        viewModel.open(YandexPage.Detail(it))
                    }
                    artistSection("similar", R.string.yandex_music_similar_artists, artist.similar) {
                        viewModel.open(YandexPage.Detail(it))
                    }
                    artistSection("artist-playlists", R.string.yandex_music_playlists, artist.playlists) {
                        viewModel.open(YandexPage.Detail(it))
                    }
                    for ((title, links) in listOf(R.string.yandex_music_links to artist.links, R.string.yandex_music_videos to artist.videos)) {
                        if (links.isNotEmpty()) {
                            item { Text(stringResource(title), style = MaterialTheme.typography.titleMedium) }
                            items(links, key = { title.toString() + "-" + it.url }) { link ->
                                TextButton(onClick = { runCatching { uriHandler.openUri(link.url) } }) { Text(link.title) }
                            }
                        }
                    }
                }

                state.error?.let { error ->
                    item {
                        Text(stringResource(error), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = viewModel::retry) { Text(stringResource(R.string.yandex_music_retry)) }
                    }
                }

                if (!state.busy && state.error == null && state.tracks.isEmpty() && state.releases.isEmpty() && artist == null) {
                    item { Text(stringResource(R.string.yandex_music_empty), Modifier.padding(vertical = 18.dp)) }
                }

                if (state.nextPage != null || state.waveCursor != null) {
                    item {
                        TextButton(enabled = !state.busy, onClick = viewModel::more) {
                            Text(stringResource(R.string.yandex_music_load_more))
                        }
                    }
                }
                item { Spacer(Modifier.height(parentPadding.calculateBottomPadding() + 16.dp)) }
            }
        }
    }

    selectedSong?.let { song ->
        val artists = state.tracks.firstOrNull { it.track.id == song.id }?.artists.orEmpty()
        val liked = yandexTrackId(song.path)?.substringBefore(':') in likedIds.orEmpty()
        ModalBottomSheet(onDismissRequest = { selectedSong = null }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                Text(song.title, style = MaterialTheme.typography.titleLarge)
                if (!plusAvailable) Text(stringResource(R.string.yandex_music_plus_required))
                TextButton(enabled = plusAvailable, onClick = {
                    selectedSong = null
                    player.addSongNextToQueue(song)
                }) { Text(stringResource(R.string.yandex_music_play_next)) }
                TextButton(enabled = plusAvailable, onClick = {
                    selectedSong = null
                    player.addSongToQueue(song)
                }) { Text(stringResource(R.string.yandex_music_queue)) }
                TextButton(onClick = {
                    selectedSong = null
                    viewModel.toggleLiked(song)
                }) { Text(stringResource(if (liked) R.string.yandex_music_unlike else R.string.yandex_music_like)) }
                artists.forEach { artist ->
                    TextButton(onClick = {
                        selectedSong = null
                        viewModel.open(YandexPage.Detail(artist))
                    }) { Text(artist.title) }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (createPlaylist) {
        AlertDialog(
            onDismissRequest = { createPlaylist = false },
            title = { Text(stringResource(R.string.yandex_music_new_playlist)) },
            text = {
                OutlinedTextField(
                    value = playlistName, onValueChange = { playlistName = it.take(150) },
                    label = { Text(stringResource(R.string.yandex_music_playlist_name)) }, singleLine = true,
                )
            },
            confirmButton = {
                TextButton(enabled = playlistName.isNotBlank(), onClick = {
                    viewModel.createPlaylist(playlistName)
                    playlistName = ""
                    createPlaylist = false
                }) { Text(stringResource(R.string.yandex_music_create)) }
            },
            dismissButton = {
                TextButton(onClick = { createPlaylist = false }) {
                    Text(stringResource(R.string.yandex_music_cancel))
                }
            },
        )
    }
}

@Composable
private fun YandexFilterRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun ArtistSectionHeader(title: Int, onExpand: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = onExpand) { Text(stringResource(R.string.yandex_music_show_all)) }
    }
}

private fun LazyListScope.artistSection(
    key: String, title: Int, entries: List<YandexRelease>, grid: Boolean = false,
    onOpen: (YandexRelease) -> Unit,
) {
    if (entries.isEmpty()) return
    item("$key-heading") {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 4.dp))
    }
    releaseRows(key, entries, grid, onOpen)
}

private fun LazyListScope.releaseRows(
    prefix: String, entries: List<YandexRelease>, showGrid: Boolean, onOpen: (YandexRelease) -> Unit,
) {
    val unique = entries.distinctBy { Triple(it.id, it.catalog, it.owner) }
    if (showGrid) {
        items(unique.chunked(2), key = { row -> prefix + row.joinToString(":") { it.id.toString() } }) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { item ->
                    Card(onClick = { onOpen(item) }, modifier = Modifier.weight(1f)) {
                        YandexArtwork(item.cover, Modifier.fillMaxWidth().aspectRatio(1f))
                        Text(item.title, Modifier.padding(start = 10.dp, top = 8.dp, end = 10.dp),
                            style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(item.attribution.orEmpty(), Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                            style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    } else {
        items(unique, key = { listOf(prefix, it.catalog, it.owner, it.id).joinToString("-") }) { entry ->
            ListItem(
                modifier = Modifier.clip(RoundedCornerShape(14.dp)).clickable { onOpen(entry) },
                headlineContent = { Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = entry.attribution?.let { title -> { Text(title, maxLines = 1) } },
                leadingContent = { YandexArtwork(entry.cover, Modifier.size(52.dp)) },
            )
        }
    }
}

@Composable
private fun YandexArtwork(url: String?, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (url != null) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

private fun YandexCatalog.labelResource(): Int = when (this) {
    YandexCatalog.TRACK -> R.string.yandex_music_tracks
    YandexCatalog.ALBUM -> R.string.yandex_music_albums
    YandexCatalog.ARTIST -> R.string.yandex_music_artists
    YandexCatalog.PLAYLIST -> R.string.yandex_music_playlists
}

private fun YandexEdition.labelResource(): Int = when (this) {
    YandexEdition.ALBUM -> R.string.yandex_music_albums
    YandexEdition.SINGLE -> R.string.yandex_music_single
    YandexEdition.EP -> R.string.yandex_music_ep
    YandexEdition.COMPILATION -> R.string.yandex_music_compilation
}
