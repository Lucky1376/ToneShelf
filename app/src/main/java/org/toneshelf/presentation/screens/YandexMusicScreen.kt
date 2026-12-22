package org.toneshelf.presentation.screens

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import org.toneshelf.R
import org.toneshelf.data.model.Song
import org.toneshelf.data.yandexmusic.YandexCatalog
import org.toneshelf.data.yandexmusic.YandexEdition
import org.toneshelf.data.yandexmusic.YandexRelease
import org.toneshelf.data.yandexmusic.yandexTrackId
import org.toneshelf.presentation.components.LocalBottomOverlayHeight
import org.toneshelf.presentation.viewmodel.PlayerViewModel
import org.toneshelf.presentation.viewmodel.YandexMusicViewModel
import org.toneshelf.presentation.viewmodel.YandexPage
import org.toneshelf.presentation.viewmodel.ARTIST_PREVIEW_SIZE
import org.toneshelf.presentation.viewmodel.isFullAlbum
import org.toneshelf.presentation.viewmodel.DiscographyTab
import org.toneshelf.presentation.viewmodel.discographyGroups
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material3.FilledTonalButton
import java.text.NumberFormat

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun YandexMusicScreen(
    viewModel: YandexMusicViewModel,
    player: PlayerViewModel,
    initialArtistId: Long = 0L,
    initialAlbumId: Long = 0L,
    onBackFromDetail: () -> Unit,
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
    val detailInfo = state.artist?.artist ?: state.release ?: detail
    val listState = key(page) { rememberLazyListState(state.scrollIndex, state.scrollOffset) }

    var returning by remember { mutableStateOf(false) }

    fun openPage(destination: YandexPage) {
        returning = false
        viewModel.open(destination, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
    }

    val screenName = stringResource(R.string.yandex_music)
    val waveName = stringResource(R.string.yandex_music_wave)
    val queueName = detailInfo?.title ?: if (page == YandexPage.Wave) waveName else screenName
    var searchText by rememberSaveable { mutableStateOf("") }
    var searchCategory by rememberSaveable { mutableStateOf(YandexCatalog.TRACK) }
    var searchPending by remember { mutableStateOf(false) }

    fun showPage(destination: YandexPage) {
        returning = false
        searchPending = false
        viewModel.show(destination)
    }
    var selectedSong by remember { mutableStateOf<Song?>(null) }
    var createPlaylist by rememberSaveable { mutableStateOf(false) }
    var songToAdd by remember { mutableStateOf<Song?>(null) }
    var chooseLikedSong by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val uriHandler = LocalUriHandler.current
    val plusAvailable = profile?.hasPlus == true
    LaunchedEffect(initialArtistId, initialAlbumId, profile?.uid) {
        if (profile != null) {
            when {
                initialArtistId > 0L -> {
                    val artistName = player.stablePlayerState.value.currentSong?.artists
                        ?.firstOrNull { it.id == initialArtistId }?.name
                    showPage(YandexPage.Detail(YandexRelease(initialArtistId, artistName ?: screenName, YandexCatalog.ARTIST)))
                }
                initialAlbumId > 0L -> {
                    val playingSong = player.stablePlayerState.value.currentSong
                        ?.takeIf { it.albumId == initialAlbumId }
                    showPage(YandexPage.Detail(YandexRelease(
                        id = initialAlbumId,
                        title = playingSong?.album?.takeIf(String::isNotBlank) ?: screenName,
                        catalog = YandexCatalog.ALBUM,
                        cover = playingSong?.albumArtUriString,
                    )))
                }
            }
        }
    }

    fun submitSearch(category: YandexCatalog = search?.category ?: searchCategory) {
        val query = searchText.trim()
        searchPending = false
        if (query.isNotEmpty()) {
            searchCategory = category
            showPage(YandexPage.Search(query, category))
        } else if (search != null) showPage(YandexPage.Collection)
    }

    LaunchedEffect(searchText, searchPending, detail) {
        if (searchPending && detail == null) {
            if (searchText.isNotBlank()) delay(400)
            submitSearch()
        }
    }

    val openedDirectly = initialArtistId > 0L || initialAlbumId > 0L
    fun goBack() {
        if (state.canGoBack) {
            returning = true
            viewModel.goBack()
        } else onBackFromDetail()
    }
    BackHandler(enabled = state.canGoBack, onBack = ::goBack)

    val overlayHeight = LocalBottomOverlayHeight.current
    val imeHeight = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val listBottomPadding = (overlayHeight - imeHeight).coerceAtLeast(0.dp) + 16.dp
    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.canGoBack || openedDirectly) {
                IconButton(onClick = ::goBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.music_services_back))
                }
            }
            if (detail == null) Icon(painterResource(R.drawable.ic_yandex_music), null,
                Modifier.padding(end = 8.dp).size(32.dp), tint = MaterialTheme.colorScheme.primary)
            val showArtistName by remember(listState) { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
            val heading = if (page is YandexPage.Detail && !showArtistName) {
                stringResource(when (page.release.catalog) {
                    YandexCatalog.ARTIST -> R.string.service_artist
                    YandexCatalog.PLAYLIST -> R.string.service_playlist
                    else -> R.string.song_field_album
                })
            } else detailInfo?.title ?: screenName
            Text(heading, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (page == YandexPage.Collection || page == YandexPage.Playlists) {
                FilledTonalIconButton(onClick = viewModel::refresh, enabled = !state.busy) {
                    Icon(Icons.Rounded.Refresh, stringResource(R.string.vk_refresh))
                }
            }
        }

        if (detail == null) {
            ServiceSearch(searchText, R.string.yandex_music_search, {
                searchText = it
                searchPending = true
            }, { submitSearch() }) { searching ->
                if (!searching) {
                    ServiceChoices(listOf(
                        ServiceChoice(YandexPage.Collection, R.string.yandex_music_likes, Icons.Rounded.Favorite),
                        ServiceChoice(YandexPage.Playlists, R.string.yandex_music_playlists, Icons.AutoMirrored.Rounded.LibraryBooks),
                        ServiceChoice(YandexPage.Wave, R.string.yandex_music_wave, Icons.Rounded.GraphicEq),
                    ), page, onSelect = ::showPage)
                } else {
                    ServiceChoices(listOf(
                        ServiceChoice(YandexCatalog.TRACK, R.string.yandex_music_tracks, Icons.Rounded.MusicNote),
                        ServiceChoice(YandexCatalog.ALBUM, R.string.yandex_music_albums, Icons.Rounded.Album),
                        ServiceChoice(YandexCatalog.ARTIST, R.string.service_artists_short, Icons.Rounded.Person),
                        ServiceChoice(YandexCatalog.PLAYLIST, R.string.yandex_music_playlists, Icons.AutoMirrored.Rounded.LibraryBooks),
                    ), search?.category ?: searchCategory, onSelect = ::submitSearch)
                }
            }
        }

        val empty = state.tracks.isEmpty() && state.releases.isEmpty() && state.artist == null &&
            (page !is YandexPage.ArtistReleases || page.appearances.isEmpty())
        ServiceResults(page, listState, listBottomPadding, loading = state.busy && empty && detail == null,
            refreshing = state.busy, returning = returning) {
            if (page == YandexPage.Playlists) item {
                YandexPlaylistButton(R.string.yandex_music_new_playlist) { createPlaylist = true }
            }

            val artist = state.artist
            val tracks = state.tracks
            val visible = if (artist != null) tracks.take(state.artistLimit) else tracks
            if (artist != null) {
                item("artist") {
                    ServiceArtistHeader(
                        name = artist.artist.title,
                        cover = artist.artist.cover ?: detail?.cover,
                        subtitle = artist.listeners?.let {
                            stringResource(R.string.yandex_music_listeners, NumberFormat.getInstance().format(it))
                        },
                        canPlay = tracks.isNotEmpty() && plusAvailable,
                        onPlay = { viewModel.queueFor(tracks, tracks.first().track, player, queueName) },
                        onShuffle = {
                            val shuffled = tracks.shuffled()
                            viewModel.queueFor(shuffled, shuffled.first().track, player, queueName)
                        },
                        onAlbums = if (artist.releases.isEmpty() && artist.latest.isEmpty() && artist.appearances.isEmpty()) null else {
                            { openPage(YandexPage.ArtistReleases(artist.artist, artist.appearances)) }
                        },
                    )
                    if (!plusAvailable) Text(stringResource(R.string.yandex_music_plus_required))
                }
            } else {
                val album = detailInfo?.takeIf { it.catalog != YandexCatalog.ARTIST }
                if (album != null || tracks.isNotEmpty()) item("playback") {
                    val actions: @Composable () -> Unit = {
                        if (tracks.isNotEmpty()) {
                            ServicePlaybackActions(
                                onPlay = { viewModel.queueFor(tracks, tracks.first().track, player, queueName) },
                                onShuffle = if (page == YandexPage.Wave) null else ({
                                    val shuffled = tracks.shuffled()
                                    viewModel.queueFor(shuffled, shuffled.first().track, player, queueName)
                                }),
                                enabled = plusAvailable,
                            )
                            if (!plusAvailable) Text(stringResource(R.string.yandex_music_plus_required))
                        }
                    }
                    if (album != null) ServiceAlbumHeader(
                        title = album.title, artist = album.attribution ?: detail?.attribution,
                        cover = album.cover ?: detail?.cover, year = album.year ?: detail?.year,
                        count = album.trackCount?.toInt()?.takeIf { it > 0 } ?: tracks.size,
                        edition = album.edition?.takeIf { it != YandexEdition.ALBUM }?.let { stringResource(it.labelResource()) },
                        actions = actions,
                    ) else actions()
                }
            }

            if (detail?.catalog == YandexCatalog.PLAYLIST && profile != null && detail.owner == profile?.uid) {
                item { YandexPlaylistButton(R.string.presentation_batch_b_add_songs) { chooseLikedSong = true } }
            }
            if (artist != null) {
                item("track-title") {
                    ServiceSectionTitle(R.string.yandex_music_top_tracks) {
                        openPage(YandexPage.ArtistTracks(artist.artist))
                    }
                }
            } else if (visible.isNotEmpty()) {
                item { ServiceSectionTitle(if (page == YandexPage.Collection) R.string.service_library else R.string.yandex_music_tracks) }
            }
            items(visible, key = { "track-" + it.track.id }) { item ->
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

            if (page is YandexPage.ArtistReleases) {
                yandexDiscography(state.releases, page.appearances, state.discographyTab, viewModel::selectTab) {
                    openPage(YandexPage.Detail(it))
                }
            } else if (state.releases.isNotEmpty()) {
                yandexGallery("results", state.releases.first().catalog.labelResource(), state.releases) {
                    openPage(YandexPage.Detail(it))
                }
            }

            if (artist != null) {
                if (tracks.size == ARTIST_PREVIEW_SIZE) {
                    // The brief profile can stop at ten even when the full catalog has more.
                    item("all-artist-tracks") {
                        FilledTonalButton(
                            onClick = { openPage(YandexPage.ArtistTracks(artist.artist)) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.yandex_music_load_more))
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.AutoMirrored.Rounded.ArrowForward, null)
                        }
                    }
                } else {
                    artistMore(visible.size, tracks.size, viewModel::toggleArtistTracks)
                }
                yandexDiscography((artist.releases + artist.latest).distinctBy { it.id },
                    artist.appearances, state.discographyTab, viewModel::selectTab) {
                    openPage(YandexPage.Detail(it))
                }
                yandexGallery("similar", R.string.yandex_music_similar_artists, artist.similar) {
                    openPage(YandexPage.Detail(it))
                }
                yandexGallery("artist-playlists", R.string.yandex_music_playlists, artist.playlists) {
                    openPage(YandexPage.Detail(it))
                }
                artist.description?.let { bio ->
                    item { ServiceSectionTitle(R.string.service_artist) }
                    item { Text(bio, style = MaterialTheme.typography.bodyMedium) }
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

            serviceFooter(state.error, state.busy, empty, state.nextPage != null || state.waveCursor != null,
                search?.query, viewModel::retry, viewModel::more)
        }
    }

    selectedSong?.let { song ->
        val artists = state.tracks.firstOrNull { it.track.id == song.id }?.artists.orEmpty()
        val liked = yandexTrackId(song.path)?.substringBefore(':') in likedIds.orEmpty()
        val artistLabel = stringResource(R.string.song_field_artist)
        val playlistLabel = stringResource(R.string.cd_add_to_playlist)
        val likeLabel = stringResource(if (liked) R.string.yandex_music_unlike else R.string.yandex_music_like)
        ServiceTrackSheet(
            song = song,
            player = player,
            service = stringResource(R.string.yandex_music),
            queueRestriction = if (plusAvailable) null else stringResource(R.string.yandex_music_plus_required),
            actions = buildList {
                add(ServiceTrackAction(likeLabel, if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder) {
                    viewModel.toggleLiked(song)
                })
                add(ServiceTrackAction(playlistLabel, Icons.AutoMirrored.Rounded.PlaylistAdd) {
                    songToAdd = song
                })
                artists.forEach { artist ->
                    add(ServiceTrackAction(artist.title, Icons.Rounded.Person, artistLabel) {
                        openPage(YandexPage.Detail(artist))
                    })
                }
            },
            onDismiss = { selectedSong = null },
        )
    }

    if (createPlaylist || songToAdd != null || chooseLikedSong) {
        YandexPlaylistSheet(viewModel, songToAdd, detail?.takeIf { chooseLikedSong }) {
            createPlaylist = false
            songToAdd = null
            chooseLikedSong = false
        }
    }
}

private fun LazyListScope.yandexDiscography(
    entries: List<YandexRelease>, appearances: List<YandexRelease>, selected: DiscographyTab,
    onSelect: (DiscographyTab) -> Unit, onOpen: (YandexRelease) -> Unit,
) {
    val guestIds = appearances.mapTo(hashSetOf()) { it.id }
    val (albums, singles) = entries.filterNot { it.id in guestIds }.partition { isFullAlbum(it.trackCount) }
    discography(discographyGroups(albums, singles, appearances), selected, onSelect) { release, modifier ->
        YandexReleaseCard(release, modifier, onOpen)
    }
}

private fun LazyListScope.yandexGallery(
    section: String, title: Int, entries: List<YandexRelease>, onOpen: (YandexRelease) -> Unit,
) {
    releaseGallery(section, title, entries, key = { "${it.catalog}-${it.owner}-${it.id}" }) { release, modifier ->
        YandexReleaseCard(release, modifier, onOpen)
    }
}

@Composable
private fun YandexReleaseCard(release: YandexRelease, modifier: Modifier, onOpen: (YandexRelease) -> Unit) {
    val count = release.trackCount?.takeIf { it in 1..Int.MAX_VALUE.toLong() }?.toInt()
    val facts = listOfNotNull(
        release.year?.toString(),
        release.edition?.takeIf { it != YandexEdition.ALBUM }?.let { stringResource(it.labelResource()) },
        count?.let { pluralStringResource(R.plurals.song_count, it, it) },
    ).joinToString(" · ")
    ServiceReleaseCard(
        release.title, facts.ifEmpty { release.attribution.orEmpty() }, release.cover, modifier,
        artist = release.catalog == YandexCatalog.ARTIST,
    ) { onOpen(release) }
}

@Composable
internal fun MusicServiceArtwork(url: String?, modifier: Modifier) {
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
