package pixelplayer.desktop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.online.YandexArtist
import pixelplayer.desktop.online.YandexTrack
import pixelplayer.desktop.online.YandexArtistLink
import pixelplayer.desktop.online.YandexEdition
import pixelplayer.desktop.online.YandexMusicException
import pixelplayer.desktop.online.YandexRelease

internal enum class ArtistSection(val label: String) {
    OVERVIEW("Обзор"), TRACKS("Треки"), RELEASES("Дискография"), SIMILAR("Похожие артисты"), ABOUT("Об исполнителе"),
}

internal class YandexArtistMemory {
    val section = mutableStateOf(ArtistSection.OVERVIEW)
    val artist = mutableStateOf<YandexArtist?>(null)
    val tracks = mutableStateOf<List<YandexTrack>>(emptyList())
    val releases = mutableStateOf<List<YandexRelease>>(emptyList())
    val nextTrackPage = mutableStateOf<Int?>(0)
    val nextReleasePage = mutableStateOf<Int?>(0)
    val gridState = LazyGridState()
    val disc = mutableIntStateOf(-1)
}

@Composable
internal fun YandexArtistPage(
    entry: YandexRelease,
    memory: YandexArtistMemory,
    model: PlayerModel,
    state: PlayerState,
    canPlay: Boolean,
    back: () -> Unit,
    open: (YandexRelease) -> Unit,
) {
    val account = model.yandexMusic
    val scope = rememberCoroutineScope()
    val likedIds by account.likedIds.collectAsState()
    val likeBusy by model.yandexLikeBusy.collectAsState()
    var section by memory.section
    var artist by memory.artist
    var tracks by memory.tracks
    var releases by memory.releases
    var nextTrackPage by memory.nextTrackPage
    var nextReleasePage by memory.nextReleasePage
    var request by remember(entry.id) { mutableIntStateOf(0) }
    var busy by remember(entry.id) { mutableStateOf(artist == null) }
    var loadingPage by remember(entry.id) { mutableStateOf(false) }
    var playbackSelection by remember(entry.id) { mutableIntStateOf(0) }
    var error by remember(entry.id) { mutableStateOf<String?>(null) }
    var pageError by remember(entry.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(entry.id, request) {
        if (artist != null && request == 0) return@LaunchedEffect
        busy = true
        error = null
        try {
            val result = account.artist(entry.id)
            model.rememberYandexTracks(result.popular)
            artist = result
        } catch (e: CancellationException) {
            throw e
        } catch (e: YandexMusicException) {
            error = e.reason.label()
        } finally {
            busy = false
        }
    }

    suspend fun loadPage(selected: ArtistSection) {
        if (loadingPage) return
        loadingPage = true
        pageError = null
        try {
            when (selected) {
                ArtistSection.TRACKS -> nextTrackPage?.let { page ->
                    val result = account.release(entry, page)
                    model.rememberYandexTracks(result.tracks)
                    tracks = (tracks + result.tracks).distinctBy { it.track.path }
                    nextTrackPage = result.nextPage
                }
                ArtistSection.RELEASES -> nextReleasePage?.let { page ->
                    val result = account.artistReleases(entry.id, page)
                    releases = (releases + result.entries).distinctBy(YandexRelease::id)
                    nextReleasePage = result.nextPage
                }
                else -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: YandexMusicException) {
            pageError = e.reason.label()
        } finally {
            loadingPage = false
        }
    }

    LaunchedEffect(entry.id, section) {
        pageError = null
        if ((section == ArtistSection.TRACKS && nextTrackPage == 0) ||
            (section == ArtistSection.RELEASES && nextReleasePage == 0)
        ) loadPage(section)
    }

    val details = artist
    val current = details?.artist ?: entry
    val cover = rememberYandexCover(current.copy(cover = current.cover ?: entry.cover), model, ArtworkSize.CARD)
    val motion = LocalPixelMotion.current
    val sections = ArtistSection.entries.filter { option ->
        when (option) {
            ArtistSection.SIMILAR -> !details?.similar.isNullOrEmpty()
            ArtistSection.ABOUT -> details != null && (details.description != null || details.links.isNotEmpty())
            else -> true
        }
    }
    val groups = remember(details, releases) {
        artistGroups(releases + details?.latest.orEmpty() + details?.releases.orEmpty(), details?.appearances.orEmpty())
    }
    val selected = memory.disc.value.takeIf { it in groups.indices } ?: groups.indexOfFirst { it.isNotEmpty() }.coerceAtLeast(0)
    val visible = when (section) {
        ArtistSection.OVERVIEW -> details?.popular?.take(10).orEmpty()
        ArtistSection.TRACKS -> tracks
        else -> emptyList()
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ServiceBack(MusicBrand.YANDEX, tr("Артист"), back)
        LazyVerticalGrid(GridCells.Adaptive(158.dp),
            Modifier.weight(1f).fillMaxWidth().then(searchArrival(section, motion)), state = memory.gridState,
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            item("hero", span = { GridItemSpan(maxLineSpan) }) {
                ServiceHero(MusicBrand.YANDEX, current.title, details?.listeners?.let {
                    tr("Слушателей за месяц: {0}", java.text.NumberFormat.getIntegerInstance(pixelplayer.desktop.i18n.currentLocale).format(it))
                } ?: tr("Артист"), cover, artist = true) {
                    key(entry.id, playbackSelection) {
                        YandexPlaybackActions(model, canPlay) {
                            if (nextTrackPage == null) tracks else account.allArtistTracks(entry.id)
                        }
                    }
                }
            }
            if (busy) item(span = { GridItemSpan(maxLineSpan) }) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            error?.let { problem ->
                item(span = { GridItemSpan(maxLineSpan) }) { ServiceNotice(problem) { request++ } }
            }
            item("sections", span = { GridItemSpan(maxLineSpan) }) {
                ConnectedChoices(sections.map { Choice(tr(it.label)) }, sections.indexOf(section)) { section = sections[it] }
            }
            if (section == ArtistSection.OVERVIEW && visible.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                ServiceHeading(tr("Популярные треки"))
            }
            items(visible.size, key = { "track-" + visible[it].track.path }, span = { GridItemSpan(maxLineSpan) }) { index ->
                val item = visible[index]
                val isCurrent = state.current?.path == item.track.path
                val context = if (section == ArtistSection.OVERVIEW) details?.popular.orEmpty() else visible
                Box(if (motion) Modifier.animateItem() else Modifier) {
                    YandexTrackRow(item, model, index + 1, isCurrent, state.audio.playing, canPlay, !likeBusy,
                        model.isYandexLiked(item.track.path, likedIds), open,
                        play = {
                            playbackSelection++
                            if (isCurrent) model.togglePlayback() else model.playYandexTrack(item, context)
                        },
                        like = { scope.launch { model.toggleYandexFavorite(item.track) } },
                    )
                }
            }
            if (section == ArtistSection.OVERVIEW && visible.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                ServiceMore { section = ArtistSection.TRACKS }
            }
            if (section == ArtistSection.RELEASES || section == ArtistSection.OVERVIEW && groups.any { it.isNotEmpty() }) {
                item("editions", span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (section == ArtistSection.OVERVIEW) ServiceHeading(tr("Дискография"))
                        val labels = listOf("Альбомы", "Релизы", "Участие")
                        ConnectedChoices(groups.mapIndexed { i, group -> Choice(tr(labels[i]), count = group.size) },
                            selected) { memory.disc.value = it }
                    }
                }
                val entries = groups[selected]
                if (entries.isEmpty() && !busy && !loadingPage && pageError == null && error == null) {
                    item(span = { GridItemSpan(maxLineSpan) }) { ServiceNotice(tr("Ничего не найдено")) }
                }
                catalogTiles("release", entries, model, motion, open)
                if (section == ArtistSection.OVERVIEW && nextReleasePage != null) item(span = { GridItemSpan(maxLineSpan) }) {
                    ServiceMore { section = ArtistSection.RELEASES }
                }
            }
            when (section) {
                ArtistSection.OVERVIEW -> {
                    if (!details?.playlists.isNullOrEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) { ServiceHeading(tr("Плейлисты")) }
                        catalogTiles("playlist", details.playlists, model, motion, open)
                    }
                    linkRows("videos", "Видео", details?.videos.orEmpty())
                }
                ArtistSection.SIMILAR -> catalogTiles("similar", details?.similar.orEmpty(), model, motion, open)
                ArtistSection.ABOUT -> {
                    details?.description?.let { description ->
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = LargeCorner) {
                                Text(description, Modifier.padding(20.dp), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                    linkRows("links", "Ссылки", details?.links.orEmpty())
                }
                ArtistSection.TRACKS -> if (tracks.isEmpty() && !loadingPage && pageError == null && nextTrackPage == null) {
                    item(span = { GridItemSpan(maxLineSpan) }) { ServiceNotice(tr("Ничего не найдено")) }
                }
                else -> Unit
            }
            if (loadingPage) item(span = { GridItemSpan(maxLineSpan) }) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            val hasMore = (section == ArtistSection.TRACKS && nextTrackPage != null) ||
                (section == ArtistSection.RELEASES && selected != 2 && nextReleasePage != null)
            if (hasMore && !loadingPage) item(span = { GridItemSpan(maxLineSpan) }) {
                val load: () -> Unit = { scope.launch { loadPage(section) } }
                val problem = pageError
                if (problem == null) ServiceMore(onClick = load) else ServiceNotice(problem, retry = load)
            }
        }
    }
}

internal fun artistGroups(releases: List<YandexRelease>, appearances: List<YandexRelease>): List<List<YandexRelease>> {
    val guests = appearances.distinctBy { it.id }
    val exclude = guests.mapTo(mutableSetOf()) { it.id }
    val (short, albums) = releases.distinctBy { it.id }.filterNot { it.id in exclude }.partition {
        it.trackCount?.let { count -> count in 1L..2L } ?: (it.edition == YandexEdition.SINGLE)
    }
    return listOf(albums, short, guests).take(if (guests.isEmpty()) 2 else 3)
}

private fun LazyGridScope.catalogTiles(
    key: String, releases: List<YandexRelease>, model: PlayerModel, motion: Boolean, open: (YandexRelease) -> Unit,
) {
    items(releases, key = { key + it.id + "-" + it.owner }) { release ->
        Box(if (motion) Modifier.animateItem() else Modifier) {
            YandexTile(release, model, artistPage = true) { open(release) }
        }
    }
}

private fun LazyGridScope.linkRows(key: String, title: String, links: List<YandexArtistLink>) {
    if (links.isEmpty()) return
    item("$key-heading", span = { GridItemSpan(maxLineSpan) }) { ServiceHeading(tr(title)) }
    items(links, key = { key + it.url }, span = { GridItemSpan(minOf(2, maxLineSpan)) }) { link ->
        val browser = LocalUriHandler.current
        val host = remember(link.url) { java.net.URI.create(link.url).host.removePrefix("www.") }
        Surface(onClick = { runCatching { browser.openUri(link.url) } }, color = MaterialTheme.colorScheme.surfaceContainer,
            shape = LargeCorner) {
            Row(Modifier.padding(13.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                    PixelIcon(Glyph.Forward, null, Modifier.padding(10.dp).size(20.dp).rotate(-45f))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(link.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text(host, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
