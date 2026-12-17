package pixelplayer.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import me.friwi.jcefmaven.EnumProgress
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.online.VkApiException
import pixelplayer.desktop.online.VkAudioClient
import pixelplayer.desktop.online.VkBrowserInstallation
import pixelplayer.desktop.online.VkMusicAccount
import pixelplayer.desktop.online.VkMusicProfile
import pixelplayer.desktop.online.VkPlaylist
import pixelplayer.desktop.online.VkTrack
import pixelplayer.desktop.online.MAX_VK_REFRESH_SECONDS
import pixelplayer.desktop.online.downloadId
import pixelplayer.desktop.online.vkAvatarUri
import pixelplayer.desktop.online.vkImageUri
import java.io.IOException
import java.net.HttpURLConnection
import kotlin.math.roundToInt

@Composable
internal fun VkMusicSettings(
    account: VkMusicAccount,
    openChromium: () -> Unit,
    openMusic: () -> Unit,
) {
    val profile by account.profile.collectAsState()
    val installation by account.browserInstallation.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    SettingsCard("VK Music") {
        val connected = profile
        if (connected != null) {
            VkProfileRow(connected)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = openMusic) { Text("VK Music") }
                TextButton(onClick = {
                    scope.launch {
                        try {
                            runInterruptible(Dispatchers.IO) { account.disconnect() }
                            error = null
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = tr("Не удалось удалить локальный профиль VK.")
                        }
                    }
                }) { Text(tr("Отключить")) }
            }
        }
        if (connected == null) {
            if (installation == VkBrowserInstallation.Installed) {
                Button(enabled = !busy, onClick = {
                    error = null
                    busy = true
                    scope.launch {
                        try {
                            account.webLogin()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = e.message ?: tr("Не удалось войти через браузер.")
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(tr("Войти через браузер (QR)")) }
                if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Text(tr("Входим…"))
                }
            } else {
                MusicChromiumLink(openChromium)
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
internal fun MusicChromiumLink(openChromium: () -> Unit) {
    Text(tr("Для входа нужен встроенный Chromium."), color = MaterialTheme.colorScheme.onSurfaceVariant)
    FilledTonalButton(onClick = openChromium) { Text(tr("Открыть настройки Chromium")) }
}

@Composable
internal fun MusicChromiumSettings(account: VkMusicAccount, install: () -> Unit, remove: () -> Unit) {
    val installation by account.browserInstallation.collectAsState()
    SettingsCard("Chromium") {
        Text(tr("Встроенный браузер для входа в VK Music и Яндекс Музыку."),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        when (val browser = installation) {
            VkBrowserInstallation.Checking -> Text(tr("Проверяем Chromium…"))
            VkBrowserInstallation.Required, VkBrowserInstallation.Failed -> {
                if (browser == VkBrowserInstallation.Failed) {
                    Text(tr("Не удалось установить Chromium."), color = MaterialTheme.colorScheme.error)
                }
                Button(onClick = install) {
                    Text(tr(if (browser == VkBrowserInstallation.Failed) "Повторить установку" else "Установить Chromium"))
                }
            }
            is VkBrowserInstallation.Installing -> {
                val percent = browser.percent.takeIf { it in 0f..100f }
                Text(when (browser.step) {
                    EnumProgress.DOWNLOADING -> if (percent == null) tr("Скачиваем Chromium…")
                        else tr("Скачиваем Chromium… {0}%", percent.toInt())
                    EnumProgress.EXTRACTING -> tr("Распаковываем Chromium…")
                    else -> tr("Устанавливаем Chromium…")
                })
                val progressBar = Modifier.widthIn(max = 320.dp).fillMaxWidth()
                if (percent != null) LinearProgressIndicator({ percent / 100f }, progressBar)
                else LinearProgressIndicator(progressBar)
            }
            VkBrowserInstallation.Installed -> {
                Text(tr("Chromium установлен"))
                TextButton(onClick = remove) { Text(tr("Удалить Chromium")) }
            }
            VkBrowserInstallation.Removing -> Text(tr("Удаляем Chromium…"))
            VkBrowserInstallation.RemovalPending -> Text(tr("Chromium будет удалён при следующем запуске ToneShelf."))
            VkBrowserInstallation.RemovalFailed -> {
                Text(tr("Не удалось удалить Chromium."), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = remove) { Text(tr("Повторить удаление")) }
            }
        }
    }
}

@Composable
internal fun VkMusicLibrarySettings(state: PlayerState, model: PlayerModel) {
    val transfer by model.vkDownload.collectAsState()
    SettingsCard(tr("Медиатека VK Music")) {
        var refreshSeconds by remember(state.vkRefreshSeconds) { mutableIntStateOf(state.vkRefreshSeconds) }
        Text(tr("Интервал обновления медиатеки"), style = MaterialTheme.typography.titleSmall)
        Text(
            if (refreshSeconds == 0) tr("При каждом открытии раздела") else tr("{0} сек.", refreshSeconds),
            style = MaterialTheme.typography.bodyMedium,
        )
        Slider(
            value = refreshSeconds.toFloat(),
            onValueChange = { refreshSeconds = it.roundToInt() },
            onValueChangeFinished = { model.setVkRefreshSeconds(refreshSeconds) },
            valueRange = 0f..MAX_VK_REFRESH_SECONDS.toFloat(),
            steps = MAX_VK_REFRESH_SECONDS / 5 - 1,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        DownloadLocationRow(tr("Папка загрузок"), tr("Треки, скачанные из VK Music."),
            state.vkDownloadFolder, transfer == null, change = model::setVkDownloadFolder)
    }
}

private enum class VkTab(private val sourceLabel: String) {
    Music("Музыка"), Playlists("Плейлисты"), Search("Поиск");

    val label: String get() = tr(sourceLabel)
}

@Composable
internal fun VkMusicPage(account: VkMusicAccount, model: PlayerModel, state: PlayerState, openSettings: () -> Unit) {
    LaunchedEffect(model) { model.refreshVkDownloads() }
    val profile by account.profile.collectAsState()
    var tab by rememberSaveable { mutableStateOf(VkTab.Music.name) }
    var playlistKey by rememberSaveable { mutableStateOf<String?>(null) }
    val client = account.catalogClient
    var playlists by remember(client) { mutableStateOf(client.cachedPlaylists()) }
    val paneState = rememberSaveableStateHolder()
    val motion = LocalPixelMotion.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ScreenTitle("VK Music")
        if (profile == null) {
            FilledTonalButton(onClick = openSettings) { Text(tr("Настройки")) }
            return@Column
        }
        VkProfileRow(checkNotNull(profile))
        val selected = playlistKey?.let { key -> playlists?.firstOrNull { it.key == key } }
        AnimatedVisibility(selected == null, enter = routeEnter(motion), exit = routeExit(motion)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VkTab.entries.forEach { option ->
                    Pill(option.label, tab == option.name, compact = true) { tab = option.name }
                }
            }
        }
        AnimatedContent(
            targetState = tab to selected,
            modifier = Modifier.fillMaxWidth().weight(1f).clipToBounds(),
            transitionSpec = { (routeEnter(motion) togetherWith routeExit(motion)).using(null) },
            contentKey = { (name, playlist) -> playlist?.let { "playlist:${it.key}" } ?: name },
            label = "VK Music section",
        ) { (section, playlist) ->
            when {
                playlist != null -> VkPlaylistDetail(playlist, client, model, state) { playlistKey = null }
                else -> paneState.SaveableStateProvider(section) {
                    when (section) {
                        VkTab.Music.name -> VkLibraryTab(client, model, state)
                        VkTab.Playlists.name -> Box(Modifier.fillMaxSize()) {
                            VkPlaylistsTab(client, state.vkRefreshSeconds, playlists, { playlists = it }) { playlistKey = it }
                        }
                        VkTab.Search.name -> VkSearchTab(client, model, state)
                    }
                }
            }
        }
    }
}

// ---------------------------------- library ----------------------------------

@Composable
private fun VkLibraryTab(client: VkAudioClient, model: PlayerModel, state: PlayerState) {
    val cached = remember(client) { client.cachedLibrary() }
    var tracks by remember(client) { mutableStateOf(cached?.items) }
    var cursor by remember(client) { mutableStateOf(cached?.cursor) }
    var error by remember { mutableStateOf<String?>(null) }
    var moreError by remember { mutableStateOf<String?>(null) }
    var refreshing by remember(client) { mutableStateOf(true) }
    var retry by remember { mutableIntStateOf(0) }
    var loadingMore by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(client, retry) {
        refreshing = true
        error = null
        moreError = null
        try {
            val page = client.libraryPage(null, state.vkRefreshSeconds)
            if (page != cached || tracks == null) {
                tracks = page.items
                cursor = page.cursor
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (tracks == null) error = vkErrorMessage(e) else moreError = vkErrorMessage(e)
        } finally {
            refreshing = false
        }
    }
    suspend fun loadMore(loaded: List<VkTrack>, pageCursor: String?) {
        if (refreshing || loadingMore || pageCursor == null) return
        loadingMore = true
        try {
            val page = client.libraryPage(pageCursor, state.vkRefreshSeconds)
            tracks = loaded + page.items.filter { fresh -> loaded.none { it.key == fresh.key } }
            cursor = page.cursor
            moreError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            moreError = vkErrorMessage(e)
        } finally {
            loadingMore = false
        }
    }
    val listState = rememberLazyListState()
    LaunchedEffect(listState, client) {
        snapshotFlow { if (refreshing) -1 else listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.collect { last ->
            if (last < 0 || moreError != null || error != null || cursor == null) return@collect
            val loaded = tracks ?: return@collect
            if (loadingMore || loaded.isEmpty() || last < loaded.size - 15) return@collect
            loadMore(loaded, cursor)
        }
    }
    val loaded = tracks
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            error != null -> VkStatusRow(error!!, retryable = true) { retry++ }
            loaded == null -> VkStatusRow(tr("Загружаем медиатеку VK…"))
            loaded.isEmpty() -> VkStatusRow(tr("В медиатеке VK пока нет треков"))
            else -> LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState,
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(loaded, key = { _, track -> "vk:${track.key}" }) { index, track ->
                    VkTrackRow(track, index + 1, loaded, state, model)
                }
                if (loadingMore) item("vk:loading") { VkStatusRow(tr("Загружаем ещё…")) }
                moreError?.let { message ->
                    item("vk:more-error") { VkStatusRow(message, retryable = true) {
                        if (cursor == null) retry++ else scope.launch { loadMore(loaded, cursor) }
                    } }
                }
            }
        }
    }
}

// ---------------------------------- playlists ----------------------------------

@Composable
private fun VkPlaylistsTab(
    client: VkAudioClient,
    refreshSeconds: Int,
    playlists: List<VkPlaylist>?,
    setPlaylists: (List<VkPlaylist>?) -> Unit,
    open: (String) -> Unit,
) {
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var loadingMore by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }
    var refreshing by remember(client) { mutableStateOf(true) }
    var pagingFailed by remember { mutableStateOf(false) }
    val current by rememberUpdatedState(playlists)
    val scope = rememberCoroutineScope()

    LaunchedEffect(client, retry) {
        refreshing = true
        error = null
        finished = false
        pagingFailed = false
        try {
            val cached = client.cachedPlaylists()
            val loaded = client.playlistPage(0, refreshSeconds)
            if (cached != loaded || current == null) setPlaylists(loaded)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = vkErrorMessage(e)
        } finally {
            refreshing = false
        }
    }
    suspend fun loadMore(loaded: List<VkPlaylist>) {
        if (refreshing || loadingMore || finished) return
        loadingMore = true
        error = null
        pagingFailed = false
        try {
            val next = client.playlistPage(loaded.size, refreshSeconds).filter { fresh -> loaded.none { it.key == fresh.key } }
            if (next.isEmpty()) finished = true
            setPlaylists(loaded + next)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = vkErrorMessage(e)
            pagingFailed = true
        } finally {
            loadingMore = false
        }
    }
    val loaded = playlists
    when {
        error != null && loaded == null -> VkStatusRow(error!!, retryable = true) { retry++ }
        loaded == null -> VkStatusRow(tr("Загружаем плейлисты VK…"))
        loaded.isEmpty() -> VkStatusRow(tr("Плейлистов в VK пока нет"))
        else -> {
            val gridState = rememberLazyGridState()
            LaunchedEffect(gridState) {
                snapshotFlow { if (refreshing) -1 else gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.collect { last ->
                    if (error != null || finished || last < 0) return@collect
                    val value = current ?: return@collect
                    if (loadingMore || value.isEmpty() || last < value.size - 6) return@collect
                    loadMore(value)
                }
            }
            LazyVerticalGrid(columns = GridCells.Adaptive(220.dp), state = gridState,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 8.dp)) {
                items(loaded, key = { it.key }) { playlist ->
                    VkPlaylistCard(playlist) { open(playlist.key) }
                }
                if (loadingMore) item("vk:loading") { VkStatusRow(tr("Загружаем ещё…")) }
                error?.let { message ->
                    item("vk:error") {
                        VkStatusRow(message, retryable = true) {
                            if (pagingFailed) scope.launch { loadMore(loaded) } else retry++
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VkPlaylistCard(playlist: VkPlaylist, open: () -> Unit) {
    Surface(Modifier.fillMaxWidth().clip(SoftCorner).clickable(onClick = open), shape = SoftCorner,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column {
            VkCover(playlist.cover, Modifier.fillMaxWidth())
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(playlist.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(
                    tr("Треков · {0}", playlist.count),
                    playlist.plays.takeIf { it > 0 }?.let { tr("Прослушиваний · {0}", it) },
                ).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun VkPlaylistDetail(
    playlist: VkPlaylist,
    client: VkAudioClient,
    model: PlayerModel,
    state: PlayerState,
    back: () -> Unit,
) {
    var tracks by remember(client, playlist.key) { mutableStateOf(client.cachedPlaylist(playlist)) }
    var error by remember(playlist.key) { mutableStateOf<String?>(null) }
    var retry by remember(playlist.key) { mutableIntStateOf(0) }

    LaunchedEffect(client, playlist.key, retry) {
        error = null
        try {
            tracks = client.playlistContents(playlist, state.vkRefreshSeconds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = vkErrorMessage(e)
        }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Pill(tr("Назад"), selected = false, icon = Glyph.Back) { back() }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            VkCover(playlist.cover, Modifier.size(96.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(playlist.title, style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(tr("Треков · {0}", playlist.count), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val loaded = tracks
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(enabled = !loaded.isNullOrEmpty(),
                        onClick = { if (!loaded.isNullOrEmpty()) model.playVk(loaded.first(), loaded) }) {
                        Text(tr("Играть"))
                    }
                    OutlinedIconButton(enabled = !loaded.isNullOrEmpty(),
                        onClick = { if (!loaded.isNullOrEmpty()) model.playVk(loaded.random(), loaded, shuffle = true) }) {
                        PixelIcon(Glyph.Shuffle, tr("Перемешать"))
                    }
                }
            }
        }
        when {
            error != null && tracks.isNullOrEmpty() -> VkStatusRow(error!!, retryable = true) { retry++ }
            tracks == null -> VkStatusRow(tr("Загружаем треки плейлиста…"))
            tracks!!.isEmpty() -> VkStatusRow(tr("В плейлисте нет треков"))
            else -> LazyColumn(Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(tracks!!, key = { _, track -> "vk:${track.key}" }) { index, track ->
                    VkTrackRow(track, index + 1, tracks!!, state, model)
                }
                error?.let { message -> item("vk:error") { VkStatusRow(message, retryable = true) { retry++ } } }
            }
        }
    }
}

// ---------------------------------- search ----------------------------------

@Composable
private fun VkSearchTab(client: VkAudioClient, model: PlayerModel, state: PlayerState) {
    var query by rememberSaveable { mutableStateOf("") }
    var ownMode by rememberSaveable { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var cursor by remember { mutableStateOf<String?>(null) }
    var loadingMore by remember { mutableStateOf(false) }
    val searchQuery = query.trim().take(512).takeIf { it.length >= 2 }
    var results by remember(searchQuery, ownMode, retry) { mutableStateOf<List<VkTrack>?>(null) }
    var error by remember(searchQuery, ownMode, retry) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(searchQuery, ownMode, retry) {
        if (searchQuery == null) return@LaunchedEffect
        delay(400)
        try {
            val page = client.search(searchQuery, ownMode)
            results = page.items
            cursor = page.cursor
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = vkErrorMessage(e)
        }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, shape = CircleShape,
            placeholder = { Text(tr("Что искать в VK?")) }, leadingIcon = { PixelIcon(Glyph.Search, null) },
            trailingIcon = if (query.isBlank()) null else {
                { ToolIcon(Glyph.Close, tr("Очистить")) { query = "" } }
            },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill(tr("Вся VK"), !ownMode, compact = true) { ownMode = false }
            Pill(tr("Моя медиатека"), ownMode, compact = true) { ownMode = true }
        }
        val loaded = results
        when {
            searchQuery == null -> if (query.isBlank()) VkStatusRow(tr("Введи запрос, чтобы искать в VK"))
            error != null -> VkStatusRow(error!!, retryable = true) { retry++ }
            loaded == null -> VkStatusRow(tr("Ищем в VK…"))
            loaded.isEmpty() -> VkStatusRow(tr("В VK совпадений нет"))
            else -> LazyColumn(Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(loaded, key = { _, track -> "vksearch:${track.key}" }) { index, track ->
                    VkTrackRow(track, index + 1, loaded, state, model)
                }
                item("vksearch:more") {
                    if (loadingMore) VkStatusRow(tr("Загружаем ещё…"))
                    else if (cursor != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        TextButton(enabled = !loadingMore, onClick = {
                            val pageCursor = cursor ?: return@TextButton
                            val alreadyLoaded = results.orEmpty()
                            loadingMore = true
                            scope.launch {
                                try {
                                    val page = client.search(searchQuery, ownMode, pageCursor)
                                    results = alreadyLoaded + page.items.filter { fresh ->
                                        alreadyLoaded.none { it.key == fresh.key }
                                    }
                                    cursor = page.cursor
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    error = vkErrorMessage(e)
                                } finally {
                                    loadingMore = false
                                }
                            }
                        }) { Text(tr("Показать ещё")) }
                    }
                }
            }
        }
    }
}

// ---------------------------------- shared pieces ----------------------------------

private fun vkErrorMessage(e: Exception): String = when {
    e is VkApiException && e.accessDenied -> tr("VK закрыл доступ к музыке для этой сессии. Попробуй войти заново.")
    e.message.isNullOrBlank() -> tr("Не удалось связаться с VK.")
    else -> e.message!!
}

@Composable
private fun VkStatusRow(message: String, retryable: Boolean = false, retry: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(message, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium)
        if (retryable) TextButton(onClick = retry) { Text(tr("Повторить")) }
    }
}

@Composable
private fun VkTrackRow(track: VkTrack, position: Int, list: List<VkTrack>, state: PlayerState, model: PlayerModel) {
    var menu by remember { mutableStateOf(false) }
    var removeDownload by remember(track.downloadId) { mutableStateOf(false) }
    val downloaded = track.downloadId in state.vkDownloaded
    val current = model.vkTrack(state.current?.path)?.downloadId == track.downloadId
    Surface(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
        .clickable { model.playVk(track, list) },
        shape = RoundedCornerShape(18.dp),
        color = if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.heightIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (current && state.audio.playing) PixelIcon(Glyph.Stats, tr("Играет"), Modifier.size(22.dp))
            else Text(position.toString(), Modifier.width(22.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            VkCover(track.thumb, Modifier.size(44.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOf(track.artist, track.album).filter(String::isNotBlank).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (track.explicit) Surface(shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer) {
                Text("E", Modifier.padding(horizontal = 7.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
            }
            Text(formatClock(track.durationMs), color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium)
            VkTrackDownloadButton(track, state, model)
            Box {
                ToolIcon(Glyph.More, tr("Действия с треком"), Modifier.size(40.dp)) { menu = true }
                PlayerMenu(menu, { menu = false }) {
                    PlayerMenuItem(text = { Text(tr("Играть следующим")) }, onClick = {
                        menu = false
                        model.rememberVkTrack(track)?.let(model::queueNext)
                    })
                    PlayerMenuItem(text = { Text(tr("Добавить в очередь")) }, onClick = {
                        menu = false
                        model.rememberVkTrack(track)?.let(model::enqueue)
                    })
                    if (downloaded) PlayerMenuItem(text = { Text(tr("Удалить загрузку")) }, onClick = {
                        menu = false
                        removeDownload = true
                    })
                }
            }
        }
    }
    if (removeDownload && downloaded) {
        RemoveDownloadDialog(track.title, dismiss = { removeDownload = false }) { model.removeVkDownload(track) }
    }
}

@Composable
private fun VkTrackDownloadButton(track: VkTrack, state: PlayerState, model: PlayerModel) {
    if (track.downloadId in state.vkDownloaded) return
    val transfer by model.vkDownload.collectAsState()
    val active = transfer
    if (active?.id == track.downloadId) {
        val progress = active.progress
        if (progress == null) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        else Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
    } else {
        TextButton(enabled = active == null, onClick = { model.downloadVk(track) }) { Text(tr("Скачать")) }
    }
}

@Composable
private fun VkCover(url: String, modifier: Modifier) {
    val cover by produceState<CoverData?>(null, url) {
        value = null
        val uri = vkImageUri(url) ?: return@produceState
        value = runInterruptible(Dispatchers.IO) {
            runCatching {
                val connection = uri.toURL().openConnection() as HttpURLConnection
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 5_000
                    connection.readTimeout = 5_000
                    if (connection.responseCode != 200) return@runCatching null
                    val bytes = connection.inputStream.use { it.readNBytes(524_289) }
                    if (bytes.size > 524_288) null else decodeCover(bytes, ArtworkSize.CARD)
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()
        }
    }
    Cover(cover, modifier.aspectRatio(1f))
}

@Composable
private fun VkProfileRow(profile: VkMusicProfile) {
    val cover by produceState<CoverData?>(null, profile.avatar) {
        value = null
        val uri = vkAvatarUri(profile.avatar) ?: return@produceState
        value = runInterruptible(Dispatchers.IO) {
            runCatching {
                val connection = uri.toURL().openConnection() as HttpURLConnection
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 5_000
                    connection.readTimeout = 5_000
                    if (connection.responseCode != 200) return@runCatching null
                    val bytes = connection.inputStream.use { it.readNBytes(524_289) }
                    if (bytes.size > 524_288) null else decodeCover(bytes, ArtworkSize.CARD)
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            val artwork = cover
            if (artwork == null) PixelIcon(Glyph.Music, null, Modifier.size(24.dp))
            else Image(artwork.image, contentDescription = null, modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop)
        }
        Column {
            Text(profile.name.ifBlank { "@${profile.handle}" }, style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (profile.name.isNotBlank()) {
                Text("@${profile.handle}", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
