package org.toneshelf.presentation.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import org.toneshelf.presentation.viewmodel.ARTIST_PREVIEW_SIZE
import org.toneshelf.presentation.viewmodel.isFullAlbum
import org.toneshelf.presentation.viewmodel.discographyGroups
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.toneshelf.R
import org.toneshelf.data.vkmusic.*
import org.toneshelf.presentation.components.LocalBottomOverlayHeight
import org.toneshelf.presentation.viewmodel.PlayerViewModel
import org.toneshelf.data.offline.OnlineDownloadFolderAccessException
import org.toneshelf.presentation.viewmodel.VkMusicViewModel
import org.toneshelf.presentation.viewmodel.VkPage

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VkMusicScreen(
    viewModel: VkMusicViewModel,
    player: PlayerViewModel,
    track: String,
    artistId: Long,
    onBack: () -> Unit,
) {
    val uid by viewModel.vk.uid.collectAsStateWithLifecycle()
    val user = viewModel.user?.takeIf { it == uid } ?: return
    val state by viewModel.state.collectAsStateWithLifecycle()
    val preparingQueue by player.serviceQueueLoading.collectAsStateWithLifecycle()
    val page = state.page
    val data = state.data
    val detail = page is VkPage.Release || page is VkPage.Artist
    val title = when (page) {
        is VkPage.Release -> page.playlist.title
        is VkPage.Artist -> page.artist.name
        else -> stringResource(R.string.vk_music)
    }
    val tracks = remember(data.items, user) { data.items.map { it.song(user) } }
    val focus = LocalFocusManager.current
    var query by rememberSaveable(user) { mutableStateOf("") }
    val activeSearch = page as? VkPage.Search
    var pending by remember { mutableStateOf(false) }
    var menu by remember(page) { mutableStateOf<VkTrack?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    val list = key(page) { rememberLazyListState(state.index, state.offset) }

    fun show(page: VkPage) {
        pending = false
        focus.clearFocus()
        viewModel.show(page)
    }
    fun open(page: VkPage) {
        pending = false
        focus.clearFocus()
        viewModel.open(page, list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
    }
    fun search() {
        pending = false
        viewModel.show(if (query.isBlank()) VkPage.Library else activeSearch?.copy(text = query.trim()) ?: VkPage.Search(query.trim(), false))
    }
    fun back() {
        if (viewModel.canGoBack) viewModel.back() else onBack()
    }

    LaunchedEffect(user, track, artistId) { viewModel.start(track, artistId, player.stablePlayerState.value.currentSong) }
    LaunchedEffect(query, pending) {
        if (pending) {
            if (query.isNotBlank()) delay(400)
            search()
        }
    }
    BackHandler(enabled = viewModel.canGoBack, onBack = ::back)
    val bottom = (LocalBottomOverlayHeight.current - WindowInsets.ime.asPaddingValues().calculateBottomPadding())
        .coerceAtLeast(0.dp) + 16.dp
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (detail) IconButton(onClick = ::back) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.music_services_back))
            }
            if (!detail) Icon(painterResource(R.drawable.ic_vk_music), null,
                Modifier.padding(end = 8.dp).size(32.dp), tint = MaterialTheme.colorScheme.primary)
            val showArtistName by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 0 } }
            val heading = when {
                showArtistName -> title
                page is VkPage.Artist -> stringResource(R.string.service_artist)
                page is VkPage.Release -> stringResource(if (page.playlist.officialAlbum) R.string.song_field_album else R.string.service_playlist)
                else -> title
            }
            AnimatedContent(heading, Modifier.weight(1f), label = "VK title") {
                Text(it, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalIconButton(onClick = { viewModel.show(page, force = true) }, enabled = !state.busy) {
                Icon(Icons.Rounded.Refresh, stringResource(R.string.vk_refresh))
            }
        }
        if (!detail) {
            ServiceSearch(query, R.string.vk_search, { query = it; pending = true }, ::search) { searching ->
                if (!searching) {
                    ServiceChoices(listOf(
                        ServiceChoice(VkPage.Library, R.string.vk_library, Icons.Rounded.LibraryMusic),
                        ServiceChoice(VkPage.Playlists, R.string.yandex_music_playlists, Icons.AutoMirrored.Rounded.LibraryBooks),
                        ServiceChoice(VkPage.ForYou, R.string.vk_recommendations, Icons.Rounded.AutoAwesome),
                    ), page, onSelect = ::show)
                } else {
                    val all = VkPage.Search(query.trim(), false)
                    ServiceChoices(listOf(
                        ServiceChoice(all, R.string.service_all, Icons.Rounded.GridView),
                        ServiceChoice(all.copy(own = true), R.string.vk_own, Icons.Rounded.LibraryMusic),
                        ServiceChoice(all.copy(kind = VkSearchKind.Tracks), R.string.yandex_music_tracks, Icons.Rounded.MusicNote),
                        ServiceChoice(all.copy(kind = VkSearchKind.Albums), R.string.yandex_music_albums, Icons.Rounded.Album),
                        ServiceChoice(all.copy(kind = VkSearchKind.Artists), R.string.yandex_music_artists, Icons.Rounded.Person),
                        ServiceChoice(all.copy(kind = VkSearchKind.Playlists), R.string.yandex_music_playlists, Icons.AutoMirrored.Rounded.LibraryBooks),
                    ), activeSearch?.copy(text = all.text) ?: all, compact = true, onSelect = ::show)
                }
            }
        }
        val filter = activeSearch?.kind
        val artists = data.artists.takeIf { filter == null || filter == VkSearchKind.Artists }.orEmpty()
        val releases = data.releases.filter {
            filter == null || filter == if (it.officialAlbum) VkSearchKind.Albums else VkSearchKind.Playlists
        }
        val visibleTracks = when {
            page is VkPage.Artist -> tracks.take(state.artistLimit)
            filter == null || filter == VkSearchKind.Tracks -> tracks
            else -> emptyList()
        }
        val (records, playlists) = releases.partition { it.officialAlbum || page is VkPage.Artist }
        val (albums, singles) = if (page is VkPage.Artist) records.partition { isFullAlbum(it.count.toLong()) }
            else records to emptyList()
        val empty = artists.isEmpty() && releases.isEmpty() && visibleTracks.isEmpty()
        ServiceResults(page, list, bottom, loading = state.busy && !detail && empty, refreshing = state.busy || preparingQueue) {
            if (page is VkPage.Artist) {
                val profile = data.profile ?: page.artist
                val albumIndex = 1 + (if (tracks.isEmpty()) 0 else visibleTracks.size + 1) +
                    (if (tracks.size > ARTIST_PREVIEW_SIZE) 1 else 0)
                item("artist") {
                    ServiceArtistHeader(
                        name = profile.name,
                        cover = vkMediaUri(profile.cover.ifBlank { page.artist.cover })?.toString(),
                        subtitle = null,
                        canPlay = tracks.isNotEmpty(),
                        onPlay = { player.playSongs(tracks, tracks.first(), title) },
                        onShuffle = { viewModel.shuffle(player, title) },
                        albumsLabel = if (albums.isEmpty()) R.string.service_releases else R.string.yandex_music_albums,
                        onAlbums = if (releases.isEmpty()) null else {
                            { scope.launch { list.animateScrollToItem(albumIndex) } }
                        },
                    )
                }
            } else if (page is VkPage.Release || visibleTracks.isNotEmpty()) {
                item("playback") {
                    val actions: @Composable () -> Unit = {
                        if (visibleTracks.isNotEmpty()) ServicePlaybackActions(
                            onPlay = { player.playSongs(tracks, tracks.first(), title) },
                            onShuffle = { viewModel.shuffle(player, title) },
                        )
                    }
                    if (page is VkPage.Release) {
                        val album = page.playlist
                        val artist = album.artists.joinToString(", ") { it.name }
                            .ifBlank { album.author }
                            .ifBlank { page.artistName }
                            .ifBlank { if (album.officialAlbum) tracks.firstOrNull()?.artist.orEmpty() else "" }
                        ServiceAlbumHeader(
                            title = album.title, artist = artist,
                            cover = vkMediaUri(album.cover)?.toString() ?: tracks.firstOrNull()?.albumArtUriString,
                            year = album.year ?: data.items.firstNotNullOfOrNull { it.release?.takeIf { it.key == album.key }?.year },
                            count = album.count.takeIf { it > 0 } ?: tracks.size, actions = actions,
                        )
                    } else actions()
                }
            }
            if (artists.isNotEmpty()) item { ServiceSectionTitle(R.string.yandex_music_artists) }
            items(artists, key = { "artist:${it.key}" }) { artist ->
                ListItem(
                    headlineContent = { Text(artist.name) },
                    leadingContent = { MusicServiceArtwork(vkMediaUri(artist.cover)?.toString(), Modifier.size(52.dp).clip(CircleShape)) },
                    modifier = Modifier.clickable { open(VkPage.Artist(artist)) },
                )
            }
            if (visibleTracks.isNotEmpty()) item("tracks") {
                ServiceSectionTitle(if (page == VkPage.Library) R.string.service_library else R.string.yandex_music_tracks)
            }
            items(visibleTracks, key = { it.id }) { song ->
                LibraryPlaybackAwareSongItem(
                    song = song,
                    playerViewModel = player,
                    onMoreOptionsClick = { focus.clearFocus(); menu = viewModel.vk.track(song.path) },
                    onSwipeToQueue = { player.addSongToQueue(song) },
                    onClick = { focus.clearFocus(); player.playSongs(tracks, song, title) },
                )
            }
            if (page is VkPage.Artist) {
                artistMore(visibleTracks.size, tracks.size, viewModel::toggleArtistTracks)
            }
            val card: @Composable (VkPlaylist, Modifier) -> Unit = { album, modifier ->
                val count = if (album.count > 0) pluralStringResource(R.plurals.song_count, album.count, album.count) else ""
                ServiceReleaseCard(
                    album.title, listOf(count, album.author).filter(String::isNotBlank).joinToString(" · "),
                    vkMediaUri(album.cover)?.toString(), modifier,
                ) { open(VkPage.Release(album, (page as? VkPage.Artist)?.artist?.name.orEmpty())) }
            }
            if (page is VkPage.Artist) {
                discography(discographyGroups(albums, singles), state.discographyTab, viewModel::selectTab, card)
            } else {
                releaseGallery("albums", R.string.yandex_music_albums, albums, VkPlaylist::key, card)
                releaseGallery("playlists", R.string.yandex_music_playlists, playlists, VkPlaylist::key, card)
            }
            serviceFooter(state.error, state.busy, empty, data.cursor != null, activeSearch?.text,
                onRetry = { viewModel.show(page, more = data.cursor != null, force = true) },
                onMore = { viewModel.show(page, more = true) })
        }
    }
    menu?.let { selected ->
        val song = selected.song(user)
        val artistLabel = stringResource(R.string.song_field_artist)
        val albumLabel = stringResource(R.string.song_field_album)
        val download = stringResource(R.string.cloud_download_action)
        val external = stringResource(R.string.vk_open)
        ServiceTrackSheet(
            song = song,
            player = player,
            service = stringResource(R.string.vk_music),
            actions = buildList {
                selected.artists.forEach { artist ->
                    add(ServiceTrackAction(artist.name, Icons.Rounded.Person, artistLabel) { open(VkPage.Artist(artist)) })
                }
                selected.release?.let { album ->
                    add(ServiceTrackAction(album.title.ifBlank { song.album.ifBlank { albumLabel } },
                        Icons.Rounded.Album, albumLabel) { open(VkPage.Release(album, selected.artist)) })
                }
                add(ServiceTrackAction(download, Icons.Rounded.Download) {
                    scope.launch {
                        val message = try {
                            viewModel.vk.download(song)
                            R.string.vk_saved
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: OnlineDownloadFolderAccessException) {
                            R.string.vk_download_folder_unavailable
                        } catch (_: Exception) {
                            R.string.vk_save_error
                        }
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    }
                })
                add(ServiceTrackAction(external, Icons.Rounded.OpenInNew) {
                    runCatching { uriHandler.openUri("https://vk.ru/audio${selected.key}") }
                        .onFailure { Toast.makeText(context, R.string.vk_error, Toast.LENGTH_SHORT).show() }
                })
            },
            onDismiss = { menu = null },
        )
    }
}
