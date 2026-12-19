package pixelplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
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

@Composable
internal fun YandexMusicSettings(
    model: PlayerModel,
    browser: VkMusicAccount,
    openMusic: () -> Unit,
    openChromium: () -> Unit,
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
            } catch (_: Exception) {
                error = fallback
            } finally {
                busy = false
            }
        }
    }

    SettingsCard(tr("Яндекс Музыка")) {
        val connected = profile
        if (connected != null) {
            if (connected.name.isNotBlank()) Text(connected.name, style = MaterialTheme.typography.titleMedium)
            if (!connected.hasPlus) Text(YandexFailure.SUBSCRIPTION.label())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = openMusic) { Text(tr("Открыть Яндекс Музыку")) }
                TextButton(enabled = !busy, onClick = {
                    runAccountAction(tr("Не удалось отключить Яндекс Музыку.")) { model.disconnectYandexMusic() }
                }) { Text(tr("Отключить")) }
            }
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
        if (busy) LinearProgressIndicator(Modifier.widthIn(max = 320.dp).fillMaxWidth())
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
    val albumGridState = key(connected.uid, submitted) { rememberLazyGridState() }
    val listState = key(connected.uid, section, catalog, submitted) { rememberLazyListState() }
    var revision by memory.revision
    var tracks by memory.tracks
    var nextPage by memory.nextPage
    var entries by memory.entries
    var resolvedRelease by memory.release
    var searchPending by remember { mutableStateOf(false) }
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
            catalog = type
            section = YandexSection.SEARCH
        } else if (section == YandexSection.SEARCH) {
            section = YandexSection.LIKES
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
        moreBusy = true
        scope.launch {
            try {
                if (detail == null && load == YandexSection.SEARCH && type != YandexCatalog.TRACK) {
                    val result = account.searchReleases(search, type, page)
                    if (stillCurrent()) assign(result)
                } else {
                    val result = when {
                        detail != null -> account.release(detail, page)
                        load == YandexSection.LIKES -> account.likes(page)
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
                section == YandexSection.LIKES -> assign(account.likes())
                section == YandexSection.PLAYLISTS -> entries = account.playlists().map { playlist ->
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

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (opened == null) {
            Text(tr("Яндекс Музыка"), style = MaterialTheme.typography.headlineSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                YandexSection.entries.forEach { tab ->
                    Pill(tr(tab.label), section == tab, compact = true) {
                        searchPending = false
                        section = tab
                    }
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalIconButton(onClick = back) { PixelIcon(Glyph.Back, tr("Назад")) }
                Text(tr("Яндекс Музыка"), style = MaterialTheme.typography.titleMedium)
            }
        }
        if (!connected.hasPlus) Text(YandexFailure.SUBSCRIPTION.label(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (opened == null) {
            val colors = MaterialTheme.colorScheme
            TextField(
                query, { query = it.take(200); searchPending = true }, Modifier.fillMaxWidth(), singleLine = true,
                shape = CircleShape,
                placeholder = { Text(tr("Поиск в Яндекс Музыке")) },
                leadingIcon = { PixelIcon(Glyph.Search, null) },
                trailingIcon = if (query.isEmpty()) null else {
                    { ToolIcon(Glyph.Close, tr("Очистить")) { query = ""; submit() } }
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = colors.surfaceContainerHighest,
                    unfocusedContainerColor = colors.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
            )
            if (query.isNotBlank()) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    YandexCatalog.entries.forEach { type ->
                        Pill(tr(type.label), section == YandexSection.SEARCH && catalog == type, compact = true) { submit(type) }
                    }
                }
            }
        }
        if (section == YandexSection.PLAYLISTS && opened == null) {
            FilledTonalButton(enabled = !mutationBusy, onClick = {
                playlistTitle = ""
                newPlaylist = true
            }) {
                PixelIcon(Glyph.PlaylistAdd, null, Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("Создать плейлист"))
            }
        }
        if (newPlaylist) {
            AlertDialog(
                onDismissRequest = { newPlaylist = false },
                title = { Text(tr("Создать плейлист")) },
                text = {
                    OutlinedTextField(
                        playlistTitle, { playlistTitle = it }, singleLine = true,
                        label = { Text(tr("Название")) },
                    )
                },
                confirmButton = {
                    TextButton(enabled = playlistTitle.isNotBlank() && !mutationBusy, onClick = {
                        val title = playlistTitle
                        newPlaylist = false
                        mutationBusy = true
                        scope.launch {
                            try {
                                account.createPlaylist(title)
                                revision++
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: YandexMusicException) {
                                error = e.reason.label()
                            } finally {
                                mutationBusy = false
                            }
                        }
                    }) { Text(tr("Создать")) }
                },
                dismissButton = { TextButton(onClick = { newPlaylist = false }) { Text(tr("Отмена")) } },
            )
        }
        if (section == YandexSection.WAVE && opened == null) {
            Button(enabled = connected.hasPlus && !wave.loading, onClick = model::startYandexWave) {
                Text(tr("Запустить Мою волну"))
            }
            wave.error?.let { Text(it.label(), color = MaterialTheme.colorScheme.error) }
        }
        if (busy || moreBusy || (opened == null && section == YandexSection.WAVE && wave.loading)) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { revision++ }) { Text(tr("Повторить")) }
        }
        val visibleTracks = when {
            opened != null -> tracks
            section == YandexSection.WAVE -> wave.tracks
            section == YandexSection.LIKES -> tracks.filter { likedIds == null || model.isYandexLiked(it.track.path, likedIds) }
            else -> tracks
        }
        val canStartCollection = opened != null || section == YandexSection.LIKES ||
            (section == YandexSection.SEARCH && catalog == YandexCatalog.TRACK && submitted.isNotBlank())
        if (opened == null && canStartCollection && !busy && (visibleTracks.isNotEmpty() || nextPage != null)) {
            key(connected, section, catalog, submitted, revision, opened, playbackSelection) {
                YandexPlaybackActions(model, connected.hasPlus) {
                    if (section == YandexSection.LIKES && nextPage != null) account.allLikedTracks()
                    else visibleTracks
                }
            }
        }
        val showEmpty = opened != null || section == YandexSection.LIKES || section == YandexSection.PLAYLISTS ||
            section == YandexSection.SEARCH && submitted.isNotBlank()
        if (!busy && error == null && showEmpty && entries.isEmpty() && visibleTracks.isEmpty()) {
            if (opened == null && section == YandexSection.LIKES) {
                Text(tr("В Яндекс Музыке пока нет понравившихся треков."))
                FilledTonalButton(onClick = { section = YandexSection.SEARCH }) { Text(tr("Найти треки")) }
            } else {
                Text(tr("Ничего не найдено"))
            }
        }

        if (section == YandexSection.SEARCH && catalog == YandexCatalog.ALBUM && opened == null) {
            if (entries.isNotEmpty()) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(150.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    state = albumGridState,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                    contentPadding = PaddingValues(bottom = 9.dp),
                ) {
                    gridItems(entries, key = YandexRelease::id) { entry ->
                        val subtitle = listOfNotNull(entry.attribution, entry.year?.toString()).joinToString(" · ")
                        BrowseTile(entry.title, subtitle, open = { openRelease(entry) }) { artwork ->
                            YandexCatalogArtwork(entry, model, artwork, size = ArtworkSize.CARD)
                        }
                    }
                    nextPage?.let { page ->
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box {
                                TextButton(enabled = !moreBusy, onClick = { loadMore(page) }) {
                                    Text(tr("Показать ещё"))
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(), state = listState,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (opened != null) {
                    item("release-header") {
                        val detail = resolvedRelease?.let { it.copy(cover = it.cover ?: opened.cover) } ?: opened
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            val artworkSize = if (detail.catalog == YandexCatalog.ALBUM) 140.dp else 104.dp
                            YandexCatalogArtwork(detail, model, Modifier.size(artworkSize), size = ArtworkSize.CARD)
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(detail.title, style = MaterialTheme.typography.headlineSmall,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                detail.attribution?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                val facts = listOfNotNull(detail.edition?.let { tr(it.label) }, detail.year?.toString())
                                if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (!busy && visibleTracks.isNotEmpty()) item("release-actions") {
                        key(connected.uid, opened, revision, playbackSelection) {
                            YandexPlaybackActions(model, connected.hasPlus) { visibleTracks }
                        }
                    }
                }
                items(entries) { entry ->
                    YandexCatalogRow(entry, model) { openRelease(entry) }
                }
                items(visibleTracks, key = { it.track.path }) { item ->
                    val playing = state.current?.path == item.track.path
                    val waveSection = opened == null && section == YandexSection.WAVE
                    val liked = model.isYandexLiked(item.track.path, likedIds)
                    YandexTrackRow(item, model, playing, connected.hasPlus, !likeBusy, liked,
                        play = {
                            playbackSelection++
                            if (playing) model.togglePlayback()
                            else if (waveSection) model.playFromYandexWave(item)
                            else model.playYandexTrack(item, visibleTracks)
                        },
                        queue = { model.enqueueYandexTrack(item) },
                        like = { scope.launch { model.toggleYandexFavorite(item.track) } },
                    )
                }
                nextPage?.let { page ->
                    item {
                        TextButton(enabled = !moreBusy, onClick = { loadMore(page) }) { Text(tr("Показать ещё")) }
                    }
                }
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
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(enabled = enabled && !preparing, onClick = { start(shuffle = false) }) {
                PixelIcon(Glyph.Play, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("Воспроизвести"), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(enabled = enabled && !preparing, onClick = { start(shuffle = true) }) {
                PixelIcon(Glyph.Shuffle, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("Перемешать"), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (preparing) Text(tr("Собираем очередь…"), style = MaterialTheme.typography.bodySmall)
        error?.let { Text(it.label(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
internal fun YandexCatalogRow(entry: YandexRelease, model: PlayerModel, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(64.dp).clip(SoftCorner).background(colors.surfaceContainerLow)
            .clickable(onClick = open).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        YandexCatalogArtwork(entry, model)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            val credits = listOfNotNull(entry.attribution, entry.year?.toString(),
                entry.trackCount?.let { tr("Треков: {0}", it) })
            if (credits.isNotEmpty()) {
                Text(credits.joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        PixelIcon(Glyph.Forward, null, Modifier.size(20.dp), colors.onSurfaceVariant)
    }
}

@Composable
internal fun YandexCatalogArtwork(
    entry: YandexRelease, model: PlayerModel, modifier: Modifier = Modifier.size(46.dp),
    roundArtist: Boolean = true, size: ArtworkSize = ArtworkSize.THUMBNAIL,
) {
    val colors = MaterialTheme.colorScheme
    val url = entry.cover
    val shape = if (entry.catalog == YandexCatalog.ARTIST && roundArtist) CircleShape else RoundedCornerShape(14.dp)
    val cover by produceState<CoverData?>(null, model, url, size) {
        value = null
        value = url?.let {
            val key = ArtworkKey(it, 0, null, size, ArtworkQuality.BALANCED)
            artworkLoader.load(key) { model.yandexCatalogArtwork(it) }
        }
    }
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
    item: YandexTrack,
    model: PlayerModel,
    current: Boolean,
    canPlay: Boolean,
    canLike: Boolean,
    removable: Boolean,
    play: () -> Unit,
    queue: () -> Unit,
    like: () -> Unit,
) {
    val track = item.track
    val colors = MaterialTheme.colorScheme
    val cover = rememberArtwork(model, track)
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(62.dp).clip(RoundedCornerShape(18.dp))
            .background(if (current) colors.primaryContainer else colors.surfaceContainerLow)
            .clickable(enabled = canPlay, onClickLabel = tr("Играть {0}", track.title), onClick = play)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Cover(cover, Modifier.size(44.dp), track = track)
        Column(Modifier.weight(1f)) {
            Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOf(track.artist, track.album).filter(String::isNotBlank).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (track.durationMs > 0) Text(formatClock(track.durationMs), style = MaterialTheme.typography.labelSmall)
        Box {
            ToolIcon(Glyph.More, tr("Действия с треком"), Modifier.size(40.dp)) { menu = true }
            PlayerMenu(expanded = menu, onDismissRequest = { menu = false }) {
                PlayerMenuItem(text = { Text(tr("Добавить в очередь")) }, enabled = canPlay,
                    leadingIcon = { PixelIcon(Glyph.PlaylistAdd, null, Modifier.size(20.dp)) },
                    onClick = { menu = false; queue() })
                PlayerMenuItem(text = {
                    Text(tr(if (removable) "Убрать из «Мне нравится»" else "Добавить в «Мне нравится»"))
                }, enabled = canLike, chosen = removable,
                    leadingIcon = { PixelIcon(if (removable) Glyph.Favorite else Glyph.FavoriteBorder, null, Modifier.size(20.dp)) },
                    onClick = { menu = false; like() })
            }
        }
    }
}
