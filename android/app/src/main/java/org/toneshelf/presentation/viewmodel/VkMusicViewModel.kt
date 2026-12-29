package org.toneshelf.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.toneshelf.R
import org.toneshelf.data.vkmusic.*
import javax.inject.Inject

internal sealed interface VkPage {
    data object Library : VkPage
    data object Playlists : VkPage
    data object ForYou : VkPage
    data class Search(val text: String, val own: Boolean, val kind: VkSearchKind? = null) : VkPage
    data class Release(val playlist: VkPlaylist, val artistName: String = "") : VkPage
    data class Artist(val artist: VkArtist) : VkPage
}

internal data class VkPageState(
    val page: VkPage,
    val data: VkSearchPage = VkSearchPage(),
    val artistLimit: Int = ARTIST_PREVIEW_SIZE,
    val discographyTab: DiscographyTab = DiscographyTab.Albums,
    val busy: Boolean = false,
    val error: Int? = null,
    val index: Int = 0,
    val offset: Int = 0,
)

@HiltViewModel
class VkMusicViewModel @Inject constructor(internal val vk: VkMusic) : ViewModel() {
    internal val user = vk.uid.value
    private val current = MutableStateFlow(VkPageState(VkPage.Library))
    internal val state = current.asStateFlow()
    private val history = ArrayDeque<VkPageState>()
    internal val canGoBack get() = history.isNotEmpty()
    private var loading: Job? = null
    private var started = false

    internal fun start(path: String, artistId: Long, playing: org.toneshelf.data.model.Song?) {
        if (started) return
        started = true
        val track = vk.track(path)
        val artist = track?.artists?.find { it.localId() == artistId }
            ?: playing?.takeIf { it.contentUriString == path && user != null && vkTrackKey(path, user) != null }
                ?.let { VkArtist(it.artist) }?.takeIf { it.name.isNotBlank() && it.localId() == artistId }
        show(when {
            artist != null -> VkPage.Artist(artist)
            artistId == 0L && track?.release != null -> VkPage.Release(track.release, track.artist)
            else -> VkPage.Library
        })
    }

    internal fun selectTab(selected: DiscographyTab) {
        current.value = current.value.copy(discographyTab = selected)
    }

    internal fun toggleArtistTracks() {
        val page = current.value
        current.value = page.copy(artistLimit = nextArtistLimit(page.artistLimit, page.data.items.size))
    }

    internal fun open(page: VkPage, index: Int, offset: Int) {
        history.addLast(current.value.copy(index = index, offset = offset))
        show(page)
    }

    internal fun back() {
        loading?.cancel()
        val previous = history.removeLastOrNull() ?: return
        current.value = previous.copy(busy = false)
        if (previous.busy && previous.page is VkPage.Artist) show(previous.page, resume = true)
    }

    internal fun shuffle(player: PlayerViewModel, title: String) {
        val uid = user ?: return
        val snapshot = current.value
        val artistLoad = loading?.takeIf { snapshot.page is VkPage.Artist && snapshot.busy }
        player.shuffleServiceQueue(title, R.string.vk_error) {
            val page = snapshot.page
            suspend fun library(cursor: String?) = vk.browsePages.load("$uid/library/$cursor", vk.refresh.seconds) {
                vk.library(uid, cursor)
            }
            val items = when {
                artistLoad != null -> {
                    artistLoad.join()
                    val ready = current.value
                    if (artistLoad.isCancelled || ready.page != page) throw CancellationException("Artist changed")
                    check(ready.error == null)
                    ready.data.items
                }
                page == VkPage.Library -> collectVkTracks(snapshot.data, ::library)
                page is VkPage.Search && page.own -> collectVkTracks(snapshot.data) {
                    searchVkLibrary(page.text, it, ::library)
                }
                else -> snapshot.data.items
            }
            if (vk.uid.value != uid) throw VkSignInRequired()
            vk.rememberTracks(uid, items)
            items.map { it.song(uid) }
        }
    }

    internal fun show(page: VkPage, more: Boolean = false, force: Boolean = false, resume: Boolean = false) {
        val uid = user ?: return
        loading?.cancel()
        val previous = current.value
        val base = when {
            more -> previous
            resume -> previous.copy(data = VkSearchPage())
            page is VkPage.Artist -> VkPageState(page, VkSearchPage(profile = vk.cachedArtist(uid, page.artist)))
            else -> VkPageState(page)
        }
        current.value = (if (resume) previous else base).copy(busy = true, error = null)
        loading = viewModelScope.launch {
            try {
                val data = withContext(Dispatchers.IO) {
                    val cursor = base.data.cursor
                    suspend fun cached(section: String, offset: String? = cursor, load: suspend () -> VkSearchPage) =
                        vk.browsePages.load("$uid/$section/$offset", if (force) 0 else vk.refresh.seconds, load)
                    suspend fun library(offset: String?) = cached("library", offset) { vk.library(uid, offset) }
                    when (page) {
                        VkPage.Library -> library(cursor)
                        VkPage.Playlists -> cached("playlists") { vk.playlists(uid, cursor?.toIntOrNull() ?: 0) }
                        VkPage.ForYou -> cached("recommendations") { vk.recommendations(uid) }
                        is VkPage.Release -> cached("album/" + page.playlist.key) {
                            VkSearchPage(items = vk.playlistTracks(uid, page.playlist))
                        }
                        is VkPage.Artist -> cached("artist/" + page.artist.key) {
                            vk.artist(uid, page.artist, force) { preview ->
                                withContext(Dispatchers.Main.immediate) {
                                    if (vk.uid.value == uid) {
                                        vk.rememberTracks(uid, preview.items)
                                        current.value = base.copy(data = preview, busy = true)
                                    }
                                }
                            }
                        }
                        is VkPage.Search -> {
                            val blocks = previous.data.blocks.takeIf { (previous.page as? VkPage.Search)?.text == page.text }.orEmpty()
                            val found = if (page.own) {
                                searchVkLibrary(page.text, cursor, ::library)
                            } else {
                                val block = blocks[page.kind]
                                vk.search(uid, page.text, cursor ?: block?.let { "$it|0" })
                            }
                            found.copy(blocks = blocks + found.blocks)
                        }
                    }
                }
                if (vk.uid.value != uid) return@launch
                val result = base.data.merge(data)
                vk.rememberTracks(uid, result.items)
                current.value = current.value.copy(data = result, busy = false, error = null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = if (e is VkSignInRequired) R.string.vk_access else R.string.vk_error
                current.value = current.value.copy(busy = false, error = error)
            }
        }
    }
}

internal suspend fun collectVkTracks(first: VkSearchPage, load: suspend (String) -> VkSearchPage): List<VkTrack> {
    val tracks = linkedMapOf<String, VkTrack>()
    val visited = mutableSetOf<String>()
    var page = first
    while (true) {
        currentCoroutineContext().ensureActive()
        page.items.forEach { tracks.putIfAbsent(it.key, it) }
        val cursor = page.cursor ?: break
        if (!visited.add(cursor)) break
        page = load(cursor)
    }
    return tracks.values.toList()
}

// A saved song may belong to another account. Only the library establishes membership.
internal suspend fun searchVkLibrary(
    query: String, start: String?, load: suspend (String?) -> VkSearchPage,
): VkSearchPage {
    fun normalize(text: String) = text.lowercase().replace('ё', 'е')
    val words = normalize(query.trim()).split(Regex("\\s+"))
    val visited = mutableSetOf<String?>()
    var cursor = start
    while (visited.add(cursor)) {
        currentCoroutineContext().ensureActive()
        val page = load(cursor)
        val matches = page.items.filter { song ->
            val names = song.credits.joinToString(" ") { it.name }
            val text = normalize("${song.artist} $names ${song.title} ${song.album}")
            words.all { it in text }
        }
        cursor = page.cursor?.takeUnless { it in visited }
        if (matches.isNotEmpty() || cursor == null) return VkSearchPage(items = matches, cursor = cursor)
    }
    return VkSearchPage()
}

internal fun VkSearchPage.merge(next: VkSearchPage): VkSearchPage {
    val songs = (items + next.items).distinctBy(VkTrack::key)
    val albums = (releases + next.releases).distinctBy(VkPlaylist::key)
    val performers = (artists + next.artists).distinctBy(VkArtist::key)
    val added = songs.size > items.size || albums.size > releases.size || performers.size > artists.size
    return VkSearchPage(songs, next.cursor?.takeIf { it != cursor && (added || next.items.isEmpty()) },
        performers, albums, blocks + next.blocks, next.profile ?: profile)
}
