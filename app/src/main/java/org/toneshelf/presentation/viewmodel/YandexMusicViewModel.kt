package org.toneshelf.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import org.toneshelf.R
import org.toneshelf.data.model.Song
import org.toneshelf.data.yandexmusic.YandexArtist
import org.toneshelf.data.yandexmusic.YandexCatalog
import org.toneshelf.data.yandexmusic.YandexMusic
import org.toneshelf.data.yandexmusic.YandexMusicException
import org.toneshelf.data.yandexmusic.YandexRelease
import org.toneshelf.data.yandexmusic.YandexReleasePage
import org.toneshelf.data.yandexmusic.YandexTrack
import org.toneshelf.data.yandexmusic.YandexTrackPage
import org.toneshelf.data.yandexmusic.YandexWaveCursor
import org.toneshelf.presentation.screens.messageResource
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal sealed interface YandexPage {
    data object Collection : YandexPage
    data object Playlists : YandexPage
    data object Wave : YandexPage
    data class Search(val query: String, val category: YandexCatalog) : YandexPage
    data class Detail(val release: YandexRelease) : YandexPage
    data class ArtistTracks(val artist: YandexRelease) : YandexPage
    data class ArtistReleases(val artist: YandexRelease, val appearances: List<YandexRelease>) : YandexPage
}

internal data class YandexBrowseState(
    val page: YandexPage = YandexPage.Collection,
    val tracks: List<YandexTrack> = emptyList(),
    val releases: List<YandexRelease> = emptyList(),
    val artist: YandexArtist? = null,
    val release: YandexRelease? = null,
    val nextPage: Int? = null,
    val waveCursor: YandexWaveCursor? = null,
    val artistLimit: Int = ARTIST_PREVIEW_SIZE,
    val discographyTab: DiscographyTab = DiscographyTab.Albums,
    val busy: Boolean = false,
    val failedPage: Int? = null,
    val error: Int? = null,
    val canGoBack: Boolean = false,
    val scrollIndex: Int = 0,
    val scrollOffset: Int = 0,
)

@HiltViewModel
class YandexMusicViewModel @Inject constructor(private val music: YandexMusic) : ViewModel() {
    val profile = music.profile
    val likedIds = music.likedIds
    private val current = MutableStateFlow(YandexBrowseState())
    internal val state = current.asStateFlow()
    private val history = ArrayDeque<YandexBrowseState>()
    private var loadJob: Job? = null
    private var actionJob: Job? = null
    private var requestId = 0

    init {
        viewModelScope.launch {
            music.restore()
            if (profile.value != null && requestId == 0) load(0)
        }
    }

    internal fun show(page: YandexPage) {
        if (page == state.value.page && history.isEmpty()) {
            if (!state.value.busy && (page == YandexPage.Collection || page == YandexPage.Playlists)) load(0)
            return
        }
        history.clear()
        changePage(page)
    }

    internal fun selectTab(selected: DiscographyTab) {
        current.value = current.value.copy(discographyTab = selected)
    }

    internal fun toggleArtistTracks() {
        val page = current.value
        current.value = page.copy(artistLimit = nextArtistLimit(page.artistLimit, page.tracks.size))
    }

    internal fun open(page: YandexPage, scrollIndex: Int, scrollOffset: Int) {
        if (page == state.value.page) return
        history.addLast(state.value.copy(busy = false, scrollIndex = scrollIndex, scrollOffset = scrollOffset))
        changePage(page)
    }

    fun goBack() {
        val previous = history.removeLastOrNull() ?: return
        loadJob?.cancel()
        requestId++
        current.value = previous.copy(canGoBack = history.isNotEmpty())
        if (previous.page == YandexPage.Playlists ||
            previous.tracks.isEmpty() && previous.releases.isEmpty() && previous.artist == null && previous.error == null) {
            load(0)
        }
    }

    fun more() {
        val page = state.value
        if (page.busy) return
        val next = page.nextPage ?: if (page.waveCursor != null) 1 else return
        load(next)
    }

    fun retry() = load(state.value.failedPage ?: 0, force = true)

    fun refresh() = load(0, force = true)

    fun toggleLiked(song: Song) = perform {
        music.toggleLiked(song)
        if (state.value.page == YandexPage.Collection) load(0)
    }

    internal suspend fun createPlaylist(title: String) {
        require(title.trim().length in 1..150)
        music.createPlaylist(title.trim())
        if (state.value.page == YandexPage.Playlists) refresh()
    }

    internal suspend fun playlistChoices() = music.playlists()
    internal suspend fun likedTracks(page: Int) = music.likes(page)

    internal suspend fun addToPlaylist(kind: Long, song: Song): Boolean {
        val added = music.addToPlaylist(kind, song)
        val page = state.value.page as? YandexPage.Detail
        if (page?.release?.catalog == YandexCatalog.PLAYLIST && page.release.id == kind) refresh()
        return added
    }

    internal fun shuffle(player: PlayerViewModel, title: String) {
        val snapshot = state.value
        val page = snapshot.page
        val artist = snapshot.artist?.artist ?: (page as? YandexPage.ArtistTracks)?.artist
        player.shuffleServiceQueue(title, R.string.yandex_music_request_failed) {
            val tracks = when {
                page == YandexPage.Collection && snapshot.nextPage != null -> music.allLikedTracks()
                artist != null -> music.allArtistTracks(artist.id)
                else -> snapshot.tracks
            }
            tracks.map(YandexTrack::track)
        }
    }

    internal fun queueFor(tracks: List<YandexTrack>, chosen: Song, player: PlayerViewModel, title: String) {
        val queue = tracks.map(YandexTrack::track)
        if (queue.none { it.id == chosen.id }) return
        if (state.value.page == YandexPage.Wave) {
            player.playYandexWave(queue, chosen, state.value.waveCursor, title)
        } else {
            player.playSongs(queue, chosen, title)
        }
    }

    private fun perform(action: suspend () -> Unit) {
        if (actionJob?.isActive == true) return
        actionJob = viewModelScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                current.update { it.copy(error = errorMessage(e)) }
            }
        }
    }

    private fun changePage(page: YandexPage) {
        current.value = YandexBrowseState(page, canGoBack = history.isNotEmpty())
        load(0)
    }

    private fun load(number: Int, force: Boolean = false) {
        loadJob?.cancel()
        val previous = state.value
        val id = ++requestId
        current.value = previous.copy(busy = true, error = null, failedPage = null)
        loadJob = viewModelScope.launch {
            try {
                val chunk = fetch(previous, number, force)
                if (requestId != id) return@launch
                val tracks = if (number == 0) chunk.tracks else previous.tracks + chunk.tracks
                val releases = if (number == 0) chunk.releases else previous.releases + chunk.releases
                current.value = current.value.copy(
                    tracks = tracks.distinctBy { it.track.id },
                    releases = releases.distinctBy { Triple(it.id, it.catalog, it.owner) },
                    artist = chunk.artist ?: previous.artist,
                    release = chunk.release ?: previous.release,
                    nextPage = chunk.nextPage,
                    waveCursor = chunk.waveCursor,
                    busy = false,
                    failedPage = null,
                    error = null,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (requestId == id) current.update {
                    it.copy(busy = false, failedPage = number, error = errorMessage(e))
                }
            }
        }
    }

    private suspend fun fetch(state: YandexBrowseState, number: Int, force: Boolean): YandexBrowseChunk {
        fun tracks(page: YandexTrackPage) =
            YandexBrowseChunk(tracks = page.tracks, nextPage = page.nextPage, release = page.release)
        fun releases(page: YandexReleasePage) = YandexBrowseChunk(releases = page.entries, nextPage = page.nextPage)

        return when (val page = state.page) {
            YandexPage.Collection -> tracks(music.likes(number, force))
            YandexPage.Playlists -> {
                val uid = profile.value?.uid ?: return YandexBrowseChunk()
                YandexBrowseChunk(releases = music.playlists(force).map {
                    YandexRelease(it.kind, it.title, YandexCatalog.PLAYLIST, uid, it.cover, trackCount = it.trackCount)
                })
            }
            YandexPage.Wave -> {
                val wave = music.wave(if (number == 0) null else state.waveCursor)
                YandexBrowseChunk(tracks = wave.tracks, waveCursor = wave.cursor)
            }
            is YandexPage.Search -> if (page.category == YandexCatalog.TRACK) {
                tracks(music.search(page.query, number))
            } else {
                releases(music.searchReleases(page.query, page.category, number))
            }
            is YandexPage.Detail -> if (page.release.catalog == YandexCatalog.ARTIST) {
                val artist = music.artist(page.release.id)
                YandexBrowseChunk(tracks = artist.popular, artist = artist)
            } else {
                tracks(music.release(page.release, number))
            }
            is YandexPage.ArtistTracks -> tracks(music.release(page.artist, number))
            is YandexPage.ArtistReleases -> releases(music.artistReleases(page.artist.id, number))
        }
    }

    private fun errorMessage(e: Exception) =
        (e as? YandexMusicException)?.reason?.messageResource() ?: R.string.yandex_music_request_failed
}

private data class YandexBrowseChunk(
    val tracks: List<YandexTrack> = emptyList(),
    val releases: List<YandexRelease> = emptyList(),
    val artist: YandexArtist? = null,
    val release: YandexRelease? = null,
    val nextPage: Int? = null,
    val waveCursor: YandexWaveCursor? = null,
)
