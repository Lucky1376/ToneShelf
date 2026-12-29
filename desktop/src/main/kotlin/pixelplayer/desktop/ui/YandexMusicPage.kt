package pixelplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import pixelplayer.desktop.ArtworkQuality
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.online.VkBrowserInstallation
import pixelplayer.desktop.online.VkMusicAccount
import pixelplayer.desktop.online.YandexCatalog
import pixelplayer.desktop.online.YandexFailure
import pixelplayer.desktop.online.YandexMusicException
import pixelplayer.desktop.online.YandexRelease
import pixelplayer.desktop.online.YandexReleasePage
import pixelplayer.desktop.online.YandexTrack
import pixelplayer.desktop.online.YandexTrackPage
import pixelplayer.desktop.platform.SecretStorageUnavailable

@Composable
internal fun YandexMusicSettings(
    model: PlayerModel,
    browser: VkMusicAccount,
    openMusic: () -> Unit,
    openChromium: () -> Unit,
    seconds: Int,
) {
    val profile by model.yandexMusic.profile.collectAsState()
    val installation by browser.browserInstallation.collectAsState()
    val restoreError by model.yandexMusicRestoreError.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun runAccountAction(fallback: String, action: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: YandexMusicException) {
                error = e.reason.label()
            } catch (e: SecretStorageUnavailable) {
                error = e.message ?: fallback
            } catch (_: Exception) {
                error = fallback
            } finally {
                busy = false
            }
        }
    }

    val connected = profile
    AccountPanel(MusicBrand.YANDEX, connected != null, busy, seconds, model::setYandexRefreshSeconds, openMusic, disconnect = {
        runAccountAction(tr("Не удалось отключить Яндекс Музыку.")) { model.disconnectYandexMusic() }
    }) {
        if (connected != null) {
            Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(connected.name.ifBlank { tr("Яндекс Музыка") }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (connected.hasPlus) Surface(shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer) {
                    Text(tr("Яндекс Плюс"), Modifier.padding(horizontal = 10.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
                }
            }
            if (!connected.hasPlus) Text(YandexFailure.SUBSCRIPTION.label())
        } else {
            Text(YandexFailure.SUBSCRIPTION.label(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (installation == VkBrowserInstallation.Installed) {
                Button(enabled = !busy, onClick = {
                    runAccountAction(tr("Не удалось войти в Яндекс Музыку.")) {
                        val token = browser.yandexLogin()
                        runInterruptible(Dispatchers.IO) { model.yandexMusic.connect(token) }
                    }
                }) { Text(tr("Войти через браузер")) }
            } else {
                MusicChromiumLink(openChromium)
            }
        }
        (error ?: restoreError?.label()?.takeIf { connected == null })?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
        }
    }
}

internal enum class YandexSection(val label: String) {
    LIKES("Мне нравится"), SEARCH("Поиск"), PLAYLISTS("Плейлисты"), WAVE("Моя волна"),
}

internal data class YandexPageRequest(
    val uid: Long,
    val section: YandexSection,
    val catalog: YandexCatalog,
    val query: String,
    val revision: Int,
)

internal class YandexPageMemory {
    val previous = mutableStateOf(YandexSection.LIKES)
    val section = mutableStateOf(YandexSection.LIKES)
    val catalog = mutableStateOf(YandexCatalog.TRACK)
    val query = mutableStateOf("")
    val submitted = mutableStateOf("")
    val revision = mutableIntStateOf(0)
    val tracks = mutableStateOf<List<YandexTrack>>(emptyList())
    val entries = mutableStateOf<List<YandexRelease>>(emptyList())
    val nextPage = mutableStateOf<Int?>(null)
    val release = mutableStateOf<YandexRelease?>(null)
    val artist = YandexArtistMemory()
    var loaded: YandexPageRequest? = null
}

@Composable
internal fun YandexMusicPage(
    model: PlayerModel,
    state: PlayerState,
    memory: YandexPageMemory,
    opened: YandexRelease?,
    back: () -> Unit,
    openRelease: (YandexRelease) -> Unit,
) {
    val account = model.yandexMusic
    val profile by account.profile.collectAsState()
    val connected = profile ?: return
    val scope = rememberCoroutineScope()
    var section by memory.section
    var catalog by memory.catalog
    var query by memory.query
    var submitted by memory.submitted
    val gridState = key(connected.uid, section, catalog, submitted) { rememberLazyGridState() }
    var manual by remember { mutableStateOf(false) }
    var createError by remember { mutableStateOf<String?>(null) }
    var revision by memory.revision
    var tracks by memory.tracks
    var nextPage by memory.nextPage
    var entries by memory.entries
    var resolvedRelease by memory.release
    var searchPending by remember { mutableStateOf(query.trim() != submitted) }
    var newPlaylist by remember(connected) { mutableStateOf(false) }
    var playlistTitle by remember(connected) { mutableStateOf("") }
    var busy by remember(connected) { mutableStateOf(memory.loaded == null) }
    var moreBusy by remember(connected) { mutableStateOf(false) }
    var mutationBusy by remember(connected) { mutableStateOf(false) }
    var playbackSelection by remember(connected) { mutableIntStateOf(0) }
    var error by remember(connected) { mutableStateOf<String?>(null) }
    val wave by model.yandexWave.collectAsState()
    val likedIds by account.likedIds.collectAsState()
    val likeBusy by model.yandexLikeBusy.collectAsState()
    LaunchedEffect(connected.uid, section, opened) {
        if ((section != YandexSection.LIKES || opened != null) && account.likedIds.value == null) {
            try {
                account.refreshLikedIds()
            } catch (_: YandexMusicException) {
                // The selected section handles its own loading errors and retries.
            }
        }
    }

    val artist = opened?.takeIf { it.catalog == YandexCatalog.ARTIST }
    if (artist != null) {
        YandexArtistPage(artist, memory.artist, model, state, connected.hasPlus, back, openRelease)
        return
    }

    fun submit(type: YandexCatalog = catalog) {
        searchPending = false
        submitted = query.trim()
        if (submitted.isNotEmpty()) {
            if (section != YandexSection.SEARCH) memory.previous.value = section
            catalog = type
            section = YandexSection.SEARCH
        } else if (section == YandexSection.SEARCH) {
            section = memory.previous.value
        }
    }

    LaunchedEffect(query, searchPending) {
        if (searchPending) {
            if (query.isNotBlank()) delay(400)
            submit()
        }
    }

    fun assign(result: YandexTrackPage) {
        model.rememberYandexTracks(result.tracks)
        tracks = (tracks + result.tracks).distinctBy { it.track.path }
        nextPage = result.nextPage
        resolvedRelease = result.release ?: resolvedRelease
    }

    fun assign(result: YandexReleasePage) {
        entries = (entries + result.entries).distinctBy { it.id to it.owner }
        nextPage = result.nextPage
    }

    fun loadMore(page: Int) {
        val load = section
        val search = submitted
        val type = catalog
        val detail = opened
        val requestRevision = revision
        fun stillCurrent() = section == load && submitted == search &&
            catalog == type && opened == detail && revision == requestRevision
        error = null
        moreBusy = true
        scope.launch {
            try {
                if (detail == null && load == YandexSection.SEARCH && type != YandexCatalog.TRACK) {
                    val result = account.searchReleases(search, type, page)
                    if (stillCurrent()) assign(result)
                } else {
                    val result = when {
                        detail != null -> account.release(detail, page)
                        load == YandexSection.LIKES -> account.libraryLikes(page, state.yandexRefreshSeconds)
                        else -> account.search(search, page)
                    }
                    if (stillCurrent()) assign(result)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: YandexMusicException) {
                if (stillCurrent()) error = e.reason.label()
            } finally {
                moreBusy = false
            }
        }
    }

    val request = YandexPageRequest(connected.uid, section, catalog, submitted, revision)
    LaunchedEffect(request) {
        if (memory.loaded == request) return@LaunchedEffect
        val refresh = if (manual) 0 else state.yandexRefreshSeconds
        manual = false
        memory.loaded = null
        busy = true
        error = null
        tracks = emptyList()
        entries = emptyList()
        nextPage = null
        try {
            val detail = opened
            when {
                detail != null -> assign(account.release(detail))
                section == YandexSection.LIKES -> assign(account.libraryLikes(seconds = refresh))
                section == YandexSection.PLAYLISTS -> entries = account.libraryPlaylists(refresh).map { playlist ->
                    YandexRelease(playlist.kind, playlist.title, YandexCatalog.PLAYLIST,
                        cover = playlist.cover, trackCount = playlist.trackCount)
                }
                section == YandexSection.SEARCH && submitted.isNotBlank() -> {
                    if (catalog == YandexCatalog.TRACK) assign(account.search(submitted))
                    else assign(account.searchReleases(submitted, catalog))
                }
            }
            memory.loaded = request
        } catch (e: CancellationException) {
            throw e
        } catch (e: YandexMusicException) {
            error = e.reason.label()
        } finally {
            busy = false
        }
    }

    val motion = LocalPixelMotion.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (opened == null) {
            ServiceHeader(MusicBrand.YANDEX, query, {
                query = it.take(200)
                searchPending = true
            }, { submit() }, if (query.isBlank() && section == YandexSection.WAVE) null else ({
                submit()
                manual = true
                revision++
            }))
            if (query.isBlank()) {
                val tabs = listOf(YandexSection.LIKES, YandexSection.PLAYLISTS, YandexSection.WAVE)
                ConnectedChoices(listOf(
                    Choice(tr("Мне нравится"), Glyph.Favorite),
                    Choice(tr("Плейлисты"), Glyph.Playlist),
                    Choice(tr("Моя волна"), Glyph.Stats),
                ), tabs.indexOf(section)) {
                    searchPending = false
                    section = tabs[it]
                }
            } else {
                val icons = listOf(Glyph.Music, Glyph.Library, Glyph.Headphones, Glyph.Playlist)
                ConnectedChoices(YandexCatalog.entries.map { Choice(tr(it.label), icons[it.ordinal]) },
                    catalog.ordinal) { submit(YandexCatalog.entries[it]) }
            }
        } else ServiceBack(MusicBrand.YANDEX, tr(if (opened.catalog == YandexCatalog.ALBUM) "Альбом" else "Плейлист"), back)
        if (!connected.hasPlus) Text(YandexFailure.SUBSCRIPTION.label(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (newPlaylist) {
            AlertDialog(
                onDismissRequest = { if (!mutationBusy) newPlaylist = false },
                icon = { BrandMark(MusicBrand.YANDEX, 50.dp) },
                title = { Text(tr("Создать плейлист")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(tr("Плейлист будет виден только вам."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(playlistTitle, { playlistTitle = it }, Modifier.fillMaxWidth(),
                            enabled = !mutationBusy, singleLine = true, shape = RoundedCornerShape(18.dp),
                            leadingIcon = { PixelIcon(Glyph.Playlist, null) }, label = { Text(tr("Название")) })
                        if (mutationBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        createError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                },
                confirmButton = {
                    Button(enabled = playlistTitle.isNotBlank() && !mutationBusy, onClick = {
                        mutationBusy = true
                        createError = null
                        scope.launch {
                            try {
                                account.createPlaylist(playlistTitle)
                                newPlaylist = false
                                revision++
                            } catch (e: YandexMusicException) {
                                createError = e.reason.label()
                            } finally {
                                mutationBusy = false
                            }
                        }
                    }) { Text(tr("Создать")) }
                },
                dismissButton = { OutlinedButton({ newPlaylist = false }, enabled = !mutationBusy) { Text(tr("Отмена")) } },
            )
        }
        val visibleTracks = when {
            opened != null -> tracks
            section == YandexSection.WAVE -> wave.tracks
            section == YandexSection.LIKES -> tracks.filter { likedIds == null || model.isYandexLiked(it.track.path, likedIds) }
            else -> tracks
        }
        if (searchPending || busy || moreBusy || (opened == null && section == YandexSection.WAVE && wave.loading)) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (searchPending) return@Column
        val waveSection = opened == null && section == YandexSection.WAVE
        val library = opened == null && section == YandexSection.LIKES
        val playlistSection = opened == null && section == YandexSection.PLAYLISTS
        val playback: @Composable () -> Unit = {
            key(request, playbackSelection) {
                YandexPlaybackActions(model, connected.hasPlus && visibleTracks.isNotEmpty()) {
                    if (library && nextPage != null) account.allLikedTracks() else visibleTracks
                }
            }
        }
        val detail = opened?.let { source ->
            resolvedRelease?.let { it.copy(cover = it.cover ?: source.cover, attribution = it.attribution ?: source.attribution) } ?: source
        }
        var addTrack by remember { mutableStateOf(false) }
        if (addTrack && detail != null) {
            YandexPlaylistPicker(model, playlist = detail, dismiss = { addTrack = false }) { revision++ }
        }
        val artwork = detail?.let { rememberYandexCover(it, model, ArtworkSize.CARD) }
        LazyVerticalGrid(GridCells.Adaptive(158.dp),
            Modifier.weight(1f).fillMaxWidth().then(searchArrival(request, motion)), state = gridState,
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(bottom = 12.dp)) {
            item("heading", span = { GridItemSpan(maxLineSpan) }) {
                when {
                    detail != null -> {
                        val count = if (busy || error != null) detail.trackCount else visibleTracks.size.toLong()
                        val facts = listOfNotNull(detail.year?.toString(), count?.let { tr("Треков · {0}", it) }).joinToString(" · ")
                        val artist = visibleTracks.firstOrNull()?.artists?.singleOrNull()
                            ?.takeIf { it.title.equals(detail.attribution, true) }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ServiceHero(MusicBrand.YANDEX, detail.title, facts, artwork, credit = detail.attribution,
                                onCredit = artist?.let { { openRelease(it) } }, actions = playback)
                            if (detail.catalog == YandexCatalog.PLAYLIST && (detail.owner == null || detail.owner == connected.uid)) {
                                ServiceHeading(tr("Треки")) {
                                    FilledTonalButton({ addTrack = true }, enabled = !busy) {
                                        PixelIcon(Glyph.PlaylistAdd, null, Modifier.size(19.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(tr("Добавить трек"))
                                    }
                                }
                            }
                        }
                    }
                    playlistSection -> ServiceHeading(tr("Плейлисты")) {
                        FilledTonalButton({
                            playlistTitle = ""
                            createError = null
                            newPlaylist = true
                        }) {
                            PixelIcon(Glyph.PlaylistAdd, null, Modifier.size(19.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(tr("Создать плейлист"))
                        }
                    }
                    waveSection -> ServicePanel(MusicBrand.YANDEX.accent, wave = true) {
                        Text(tr("Моя волна"), style = MaterialTheme.typography.headlineMedium)
                        Button(onClick = model::startYandexWave, enabled = connected.hasPlus && !wave.loading) {
                            PixelIcon(Glyph.Play, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(tr("Запустить Мою волну"))
                        }
                        wave.error?.let { Text(it.label(), color = MaterialTheme.colorScheme.error) }
                    }
                    library || catalog == YandexCatalog.TRACK ->
                        ServiceHeading(tr(if (library) "Медиатека" else "Треки"), playback)
                    else -> ServiceHeading(tr(catalog.label))
                }
            }
            if (!busy && error == null && !waveSection && entries.isEmpty() && visibleTracks.isEmpty()) {
                item("empty", span = { GridItemSpan(maxLineSpan) }) {
                    ServiceNotice(tr(when {
                        library -> "В Яндекс Музыке пока нет понравившихся треков."
                        playlistSection -> "Здесь появятся ваши плейлисты"
                        detail?.catalog == YandexCatalog.PLAYLIST -> "В плейлисте нет треков"
                        else -> "Ничего не найдено"
                    }))
                }
            }
            gridItems(entries, key = { it.catalog.name + it.id + "-" + it.owner }) { entry ->
                Box(if (motion) Modifier.animateItem() else Modifier) { YandexTile(entry, model) { openRelease(entry) } }
            }
            items(visibleTracks.size, key = { visibleTracks[it].track.path }, span = { GridItemSpan(maxLineSpan) }) { index ->
                val item = visibleTracks[index]
                val playing = state.current?.path == item.track.path
                val liked = model.isYandexLiked(item.track.path, likedIds)
                Box(if (motion) Modifier.animateItem() else Modifier) {
                    YandexTrackRow(item, model, index + 1, playing, state.audio.playing, connected.hasPlus, !likeBusy, liked,
                        openRelease, play = {
                            playbackSelection++
                            if (playing) model.togglePlayback()
                            else if (waveSection) model.playFromYandexWave(item)
                            else model.playYandexTrack(item, visibleTracks)
                        }, like = { scope.launch { model.toggleYandexFavorite(item.track) } })
                }
            }
            val problem = error
            if (problem != null) item("error", span = { GridItemSpan(maxLineSpan) }) {
                ServiceNotice(problem) { nextPage?.let(::loadMore) ?: run { revision++ } }
            } else nextPage?.let { page ->
                item("more", span = { GridItemSpan(maxLineSpan) }) { ServiceMore(!moreBusy) { loadMore(page) } }
            }
        }
    }
}

@Composable
internal fun YandexPlaybackActions(
    model: PlayerModel,
    enabled: Boolean,
    load: suspend () -> List<YandexTrack>,
) {
    val scope = rememberCoroutineScope()
    var preparing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<YandexFailure?>(null) }

    fun start(shuffle: Boolean) {
        preparing = true
        error = null
        scope.launch {
            try {
                val tracks = load().distinctBy { it.track.path }
                if (tracks.isEmpty()) error = YandexFailure.EMPTY_QUEUE
                else model.playYandexCollection(tracks, shuffle)
            } catch (e: YandexMusicException) {
                error = e.reason
            } finally {
                preparing = false
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PlayActions(enabled && !preparing, ::start)
        if (preparing) Text(tr("Собираем очередь…"), style = MaterialTheme.typography.bodySmall)
        error?.let { Text(it.label(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
internal fun YandexTile(entry: YandexRelease, model: PlayerModel, artistPage: Boolean = false, open: () -> Unit) {
    val subtitle = listOfNotNull(entry.attribution.takeUnless { artistPage && entry.catalog == YandexCatalog.ALBUM }, entry.year?.toString(),
        entry.trackCount?.let { tr("Треков · {0}", it) }).joinToString(" · ")
    BrowseTile(entry.title, subtitle.ifBlank { tr(if (entry.catalog == YandexCatalog.ARTIST) "Артист" else entry.catalog.label) }, open = open) {
        YandexCatalogArtwork(entry, model, it, size = ArtworkSize.CARD)
    }
}

@Composable
internal fun rememberYandexCover(entry: YandexRelease, model: PlayerModel, size: ArtworkSize): CoverData? {
    val url = entry.cover ?: return null
    val cover by produceState<CoverData?>(null, model, url, size) {
        value = null
        val key = ArtworkKey(url, 0, null, size, ArtworkQuality.BALANCED)
        value = artworkLoader.load(key) { model.yandexCatalogArtwork(url) }
    }
    return cover
}

@Composable
internal fun YandexCatalogArtwork(
    entry: YandexRelease, model: PlayerModel, modifier: Modifier = Modifier.size(46.dp),
    roundArtist: Boolean = true, size: ArtworkSize = ArtworkSize.THUMBNAIL,
) {
    val colors = MaterialTheme.colorScheme
    val shape = if (entry.catalog == YandexCatalog.ARTIST && roundArtist) CircleShape else RoundedCornerShape(14.dp)
    val cover = rememberYandexCover(entry, model, size)
    if (cover != null) {
        Cover(cover, modifier, shape = shape)
    } else {
        val icon = when (entry.catalog) {
            YandexCatalog.PLAYLIST -> Glyph.Playlist
            else -> Glyph.Music
        }
        Box(modifier.clip(shape).background(colors.secondaryContainer), contentAlignment = Alignment.Center) {
            PixelIcon(icon, null, Modifier.size(22.dp), colors.onSecondaryContainer)
        }
    }
}

@Composable
internal fun YandexArtistMenuArtwork(entry: YandexRelease, model: PlayerModel) {
    val cover by produceState(entry.cover, entry.id, entry.cover, model) {
        value = entry.cover ?: try {
            model.yandexMusic.artistCover(entry.id)
        } catch (_: YandexMusicException) {
            null
        }
    }
    YandexCatalogArtwork(entry.copy(cover = cover), model, Modifier.size(30.dp))
}

@Composable
internal fun YandexTrackRow(
    item: YandexTrack, model: PlayerModel, position: Int, current: Boolean, playing: Boolean, canPlay: Boolean,
    canLike: Boolean, liked: Boolean, open: (YandexRelease) -> Unit, play: () -> Unit, like: () -> Unit,
) {
    val track = item.track
    val colors = MaterialTheme.colorScheme
    val cover = rememberArtwork(model, track)
    var adding by remember { mutableStateOf(false) }
    val favorite = if (liked) Glyph.Favorite else Glyph.FavoriteBorder
    val favoriteLabel = tr(if (liked) "Убрать из «Мне нравится»" else "Добавить в «Мне нравится»")
    MusicTrackRow(track.title, listOf(track.artist, track.album).filter(String::isNotBlank).joinToString(" · "),
        if (track.durationMs > 0) formatClock(track.durationMs) else "", position, current, playing, canPlay,
        play, artwork = { Cover(cover, it, track = track) }, quick = {
            ToolIcon(favorite, favoriteLabel, tint = if (liked) colors.primary else colors.onSurfaceVariant, enabled = canLike, onClick = like)
        }) { close ->
        TrackAction(tr("Играть следующим"), Glyph.Next, canPlay) {
            close()
            model.rememberYandexTracks(listOf(item))
            model.queueNext(track)
        }
        TrackAction(tr("Добавить в очередь"), Glyph.Queue, canPlay) { close(); model.enqueueYandexTrack(item) }
        if (item.album != null) TrackAction(tr("Добавить в плейлист"), Glyph.PlaylistAdd) { close(); adding = true }
        TrackAction(favoriteLabel, favorite, canLike) { close(); like() }
        if (item.album != null || item.artists.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = colors.outlineVariant)
        }
        item.album?.let { TrackAction(tr("Открыть альбом"), Glyph.Library) { close(); open(it) } }
        item.artists.distinctBy { it.id }.forEach { artist ->
            TrackAction(artist.title, Glyph.Headphones, image = { YandexArtistMenuArtwork(artist, model) }) {
                close()
                open(artist)
            }
        }
    }
    if (adding) YandexPlaylistPicker(model, track = item, dismiss = { adding = false }) {}
}

@Composable
private fun YandexPlaylistPicker(
    model: PlayerModel, track: YandexTrack? = null, playlist: YandexRelease? = null,
    dismiss: () -> Unit, changed: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val account = model.yandexMusic
    var revision by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var tracks by remember { mutableStateOf(emptyList<YandexTrack>()) }
    var playlists by remember { mutableStateOf(emptyList<YandexRelease>()) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(revision) {
        loading = true
        problem = null
        try {
            if (track != null) {
                playlists = account.playlists().map {
                    YandexRelease(it.kind, it.title, YandexCatalog.PLAYLIST, cover = it.cover, trackCount = it.trackCount)
                }
            } else tracks = account.allLikedTracks().distinctBy { it.track.path }.filter { it.album != null }
        } catch (e: YandexMusicException) {
            problem = e.reason.label()
        } finally {
            loading = false
        }
    }
    fun add(item: YandexTrack, target: YandexRelease) {
        if (saving) return
        saving = true
        problem = null
        scope.launch {
            try {
                val added = account.addToPlaylist(target.id, item)
                result = tr(if (added) "Трек добавлен" else "Трек уже в плейлисте")
                if (added) changed()
            } catch (e: YandexMusicException) {
                problem = e.reason.label()
            } finally {
                saving = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) dismiss() },
        icon = { BrandMark(MusicBrand.YANDEX, 44.dp) },
        title = { Text(tr(if (track != null) "Добавить в плейлист" else "Добавить трек")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(track?.track?.title ?: playlist?.title.orEmpty(), style = MaterialTheme.typography.titleMedium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (loading || saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                problem?.let { ServiceNotice(it) { revision++ } }
                result?.let { ServiceNotice(it) }
                if (!loading && result == null && problem == null) {
                    if (track == null) {
                        Text(tr("Мне нравится"), style = MaterialTheme.typography.labelLarge)
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                            shape = CircleShape, leadingIcon = { PixelIcon(Glyph.Search, null) }, placeholder = { Text(tr("Поиск")) })
                    }
                    val options = remember(tracks, query) {
                        tracks.filter { it.track.title.contains(query, true) || it.track.artist.contains(query, true) }
                    }
                    if (playlists.isEmpty() && options.isEmpty()) {
                        ServiceNotice(tr(if (track == null) "Ничего не найдено" else "Сначала создайте плейлист"))
                    }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 285.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(playlists) { target ->
                            PlaylistOption(target.title, target.trackCount?.let { tr("Треков · {0}", it) }.orEmpty(), !saving,
                                { YandexCatalogArtwork(target, model) }) { add(requireNotNull(track), target) }
                        }
                        items(options) { item ->
                            PlaylistOption(item.track.title, item.track.artist, !saving,
                                { Cover(rememberArtwork(model, item.track), Modifier.size(46.dp), track = item.track) }) {
                                add(item, requireNotNull(playlist))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { FilledTonalButton(dismiss, enabled = !saving) { Text(tr(if (result != null) "Готово" else "Отмена")) } },
    )
}

@Composable
private fun PlaylistOption(title: String, subtitle: String, enabled: Boolean, artwork: @Composable () -> Unit, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
        .clickable(enabled = enabled, onClick = action).padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        artwork()
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PixelIcon(Glyph.PlaylistAdd, null, Modifier.size(22.dp))
    }
}
