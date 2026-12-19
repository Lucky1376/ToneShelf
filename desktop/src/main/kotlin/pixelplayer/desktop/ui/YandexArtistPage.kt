package pixelplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.online.YandexArtist
import pixelplayer.desktop.online.YandexArtistLink
import pixelplayer.desktop.online.YandexEdition
import pixelplayer.desktop.online.YandexMusicException
import pixelplayer.desktop.online.YandexRelease
import pixelplayer.desktop.online.YandexTrack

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
    val listState = LazyListState()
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
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalIconButton(onClick = back) { PixelIcon(Glyph.Back, tr("Назад")) }
            Text(tr("Яндекс Музыка"), style = MaterialTheme.typography.titleMedium)
        }

        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = memory.listState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item("hero") {
                YandexArtistHeader(details?.artist ?: entry, details, model) {
                    key(entry.id, playbackSelection) {
                        YandexPlaybackActions(model, canPlay) {
                            if (nextTrackPage == null) tracks else account.allArtistTracks(entry.id)
                        }
                    }
                }
            }
            if (busy) item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            error?.let { problem ->
                item("profile-error") {
                    Text(problem, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { request++ }) { Text(tr("Повторить")) }
                }
            }
            item("sections") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ArtistSection.entries.filter { option ->
                        when (option) {
                            ArtistSection.SIMILAR -> !details?.similar.isNullOrEmpty()
                            ArtistSection.ABOUT -> details != null &&
                                (details.description != null || details.links.isNotEmpty())
                            else -> true
                        }
                    }.forEach { option ->
                        Pill(tr(option.label), section == option, compact = true) { section = option }
                    }
                }
            }
            val visibleTracks = when (section) {
                ArtistSection.OVERVIEW -> details?.popular?.take(6).orEmpty()
                ArtistSection.TRACKS -> tracks
                else -> emptyList()
            }
            when (section) {
                ArtistSection.OVERVIEW -> {
                    releaseShelf("latest", "Свежие релизы", details?.latest.orEmpty(), model, open)
                    if (visibleTracks.isNotEmpty()) item("popular-title") { ArtistHeading(tr("Популярные треки")) }
                }
                ArtistSection.RELEASES -> {
                    val catalog = releases.ifEmpty { details?.releases.orEmpty() }
                    for (edition in YandexEdition.entries) {
                        val group = catalog.filter { it.edition == edition }
                        if (group.isEmpty()) continue
                        item("edition-$edition") { ArtistHeading(tr(edition.label)) }
                        items(group, key = { "release-" + it.id }) { release ->
                            YandexCatalogRow(release, model) { open(release) }
                        }
                    }
                    releaseShelf("appearances", "На других релизах", details?.appearances.orEmpty(), model, open)
                }
                ArtistSection.SIMILAR -> {
                    items(details?.similar.orEmpty(), key = { "similar-" + it.id }) { similar ->
                        YandexCatalogRow(similar, model) { open(similar) }
                    }
                }
                ArtistSection.ABOUT -> {
                    details?.description?.let { description ->
                        item("description") {
                            Text(description, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 8.dp))
                        }
                    }
                    linkRows("links", "Ссылки", details?.links.orEmpty())
                }
                ArtistSection.TRACKS -> Unit
            }
            items(visibleTracks, key = { "track-" + it.track.path }) { item ->
                val isCurrent = state.current?.path == item.track.path
                val context = if (section == ArtistSection.OVERVIEW) details?.popular.orEmpty() else visibleTracks
                YandexTrackRow(item, model, isCurrent, canPlay, !likeBusy, model.isYandexLiked(item.track.path, likedIds),
                    play = {
                        playbackSelection++
                        if (isCurrent) model.togglePlayback() else model.playYandexTrack(item, context)
                    },
                    queue = { model.enqueueYandexTrack(item) },
                    like = { scope.launch { model.toggleYandexFavorite(item.track) } },
                )
            }
            if (section == ArtistSection.OVERVIEW) {
                releaseShelf("albums", "Дискография", details?.releases.orEmpty(), model, open)
                if (!details?.releases.isNullOrEmpty()) item("full-discography") {
                    FilledTonalButton(onClick = { section = ArtistSection.RELEASES }) { Text(tr("Вся дискография")) }
                }
                releaseShelf("playlists", "Плейлисты", details?.playlists.orEmpty(), model, open)
                releaseShelf("similar", "Похожие артисты", details?.similar.orEmpty(), model, open)
                linkRows("videos", "Видео", details?.videos.orEmpty())
            }
            if (loadingPage) item("page-progress") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            pageError?.let { problem -> item("page-error") { Text(problem, color = MaterialTheme.colorScheme.error) } }
            val hasMore = (section == ArtistSection.TRACKS && nextTrackPage != null) ||
                (section == ArtistSection.RELEASES && nextReleasePage != null)
            if (hasMore && !loadingPage) item("more") {
                val selected = section
                TextButton(onClick = { scope.launch { loadPage(selected) } }) {
                    Text(tr(if (pageError == null) "Показать ещё" else "Повторить"))
                }
            }
        }
    }
}

@Composable
private fun YandexArtistHeader(
    entry: YandexRelease,
    details: YandexArtist?,
    model: PlayerModel,
    playback: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainer, shape = LargeCorner, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            YandexCatalogArtwork(entry, model, Modifier.size(112.dp), roundArtist = false, size = ArtworkSize.CARD)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(entry.title, style = MaterialTheme.typography.headlineMedium, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                details?.listeners?.let {
                    Text(tr("Слушателей за месяц: {0}", it), style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                }
                playback()
            }
        }
    }
}

private fun LazyListScope.releaseShelf(
    key: String, title: String, releases: List<YandexRelease>, model: PlayerModel,
    open: (YandexRelease) -> Unit,
) {
    if (releases.isEmpty()) return
    item("$key-heading") { ArtistHeading(tr(title)) }
    item("$key-cards") {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            releases.take(12).forEach { release ->
                Column(Modifier.width(134.dp).clip(SoftCorner).background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .clickable { open(release) }.padding(9.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    YandexCatalogArtwork(release, model, Modifier.fillMaxWidth().aspectRatio(1f), size = ArtworkSize.CARD)
                    Text(release.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall)
                    release.year?.let {
                        Text(it.toString(), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun LazyListScope.linkRows(key: String, title: String, links: List<YandexArtistLink>) {
    if (links.isEmpty()) return
    item("$key-heading") { ArtistHeading(tr(title)) }
    items(links, key = { key + it.url }) { link ->
        val browser = LocalUriHandler.current
        OutlinedButton(onClick = { runCatching { browser.openUri(link.url) } }) {
            Text(link.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.width(7.dp))
            PixelIcon(Glyph.Forward, null, Modifier.size(17.dp))
        }
    }
}

@Composable
private fun ArtistHeading(title: String) {
    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
}
