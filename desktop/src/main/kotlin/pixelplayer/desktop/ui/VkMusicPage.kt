package pixelplayer.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import me.friwi.jcefmaven.EnumProgress
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.currentLocale
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.online.VkApiException
import pixelplayer.desktop.online.VkAudioClient
import pixelplayer.desktop.online.VkArtist
import pixelplayer.desktop.online.VkArtistPage
import pixelplayer.desktop.online.VkSearchKind
import pixelplayer.desktop.online.VkSearchPage
import pixelplayer.desktop.online.VkBrowserInstallation
import pixelplayer.desktop.online.VkMusicAccount
import pixelplayer.desktop.online.VkMusicProfile
import pixelplayer.desktop.online.VkPlaylist
import pixelplayer.desktop.online.VkTrack
import pixelplayer.desktop.online.MAX_VK_REFRESH_SECONDS
import pixelplayer.desktop.online.downloadId
import pixelplayer.desktop.online.ChromiumPackage
import pixelplayer.desktop.online.chromiumSources
import pixelplayer.desktop.online.chromiumPackage
import pixelplayer.desktop.online.vkAvatarUri
import pixelplayer.desktop.online.vkImageUri
import java.io.IOException
import java.net.HttpURLConnection
import java.text.NumberFormat
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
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
    var pendingAccount by remember { mutableStateOf<Pair<VkMusicProfile, CompletableDeferred<Boolean>>?>(null) }

    pendingAccount?.let { (candidate, decision) ->
        AlertDialog(
            onDismissRequest = { decision.complete(false) },
            title = { Text(tr("Подключить аккаунт VK")) },
            text = { VkProfileRow(candidate) },
            confirmButton = {
                TextButton(onClick = { decision.complete(true) }) { Text(tr("Подключить")) }
            },
            dismissButton = {
                TextButton(onClick = { decision.complete(false) }) { Text(tr("Отмена")) }
            },
        )
    }

    fun signIn() {
        if (installation != VkBrowserInstallation.Installed) {
            openChromium()
            return
        }
        error = null
        busy = true
        scope.launch {
            try {
                account.webLogin { candidate ->
                    val decision = CompletableDeferred<Boolean>()
                    pendingAccount = candidate to decision
                    try {
                        decision.await()
                    } finally {
                        pendingAccount = null
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: tr("Не удалось войти через браузер.")
            } finally {
                busy = false
            }
        }
    }

    SettingsCard("VK Music") {
        val connected = profile
        if (connected != null) {
            VkProfileRow(connected)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = openMusic) { Text(tr("Открыть VK Music")) }
                TextButton(enabled = !busy, onClick = ::signIn) { Text(tr("Сменить аккаунт")) }
                TextButton(enabled = !busy, onClick = {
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
        } else if (installation == VkBrowserInstallation.Installed) {
            Button(enabled = !busy, onClick = ::signIn) { Text(tr("Войти через браузер (QR)")) }
        } else {
            MusicChromiumLink(openChromium)
        }
        if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text(tr("Входим…"))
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
        ChromiumDownloadInfo()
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
private fun ChromiumDownloadInfo() {
    val sources = remember { runCatching(::chromiumSources).getOrDefault(emptyList()) }
    if (sources.isEmpty()) return
    val uriHandler = LocalUriHandler.current
    val download by produceState<ChromiumPackage?>(null, sources) { value = chromiumPackage(sources) }
    val source = download?.source ?: sources.first()
    val sourceName = when (source.host) {
        "github.com" -> "GitHub Releases"
        "repo.maven.apache.org" -> "Maven Central"
        else -> source.host
    }
    val size = download?.size?.let { bytes ->
        NumberFormat.getNumberInstance(currentLocale).apply { maximumFractionDigits = 1 }
            .format(bytes / 1048576.0)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(size?.let { tr("Размер архива · {0} МиБ", it) }
            ?: tr(if (download == null) "Уточняем размер архива…" else "Размер архива недоступен"),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick = { uriHandler.openUri(source.toString()) }) {
            Text(tr("Источник · {0}", sourceName))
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
    Music("Музыка"), Recommendations("Рекомендации"), Playlists("Плейлисты"), Search("Поиск");

    val label: String get() = tr(sourceLabel)
}

internal sealed interface VkDestination {
    data class Artist(val artist: VkArtist) : VkDestination
    data class Release(val release: VkPlaylist) : VkDestination
}

@Composable
internal fun VkMusicPage(
    account: VkMusicAccount,
    model: PlayerModel,
    state: PlayerState,
    destination: VkDestination?,
    openDestination: (VkDestination) -> Unit,
    back: () -> Unit,
    openSettings: () -> Unit,
) {
    val profile by account.profile.collectAsState()
    val client by account.catalogClient.collectAsState()
    key(client) {
        VkMusicContent(profile, client, model, state, destination, openDestination, back, openSettings)
    }
}

@Composable
private fun VkMusicContent(
    profile: VkMusicProfile?,
    client: VkAudioClient,
    model: PlayerModel,
    state: PlayerState,
    destination: VkDestination?,
    openDestination: (VkDestination) -> Unit,
    back: () -> Unit,
    openSettings: () -> Unit,
) {
    LaunchedEffect(model) { model.refreshVkDownloads() }
    var tab by rememberSaveable { mutableStateOf(VkTab.Music.name) }
    var playlists by remember(client) { mutableStateOf(client.cachedPlaylists()) }
    val paneState = rememberSaveableStateHolder()
    val motion = LocalPixelMotion.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ScreenTitle("VK Music")
        if (profile == null) {
            FilledTonalButton(onClick = openSettings) { Text(tr("Настройки")) }
            return@Column
        }
        when (destination) {
            is VkDestination.Artist -> {
                VkArtistDetail(destination.artist, client, model, state, back, openDestination)
                return@Column
            }
            is VkDestination.Release -> {
                VkPlaylistDetail(destination.release, client, model, state, back, openDestination)
                return@Column
            }
            null -> Unit
        }
        VkProfileRow(checkNotNull(profile))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            VkTab.entries.forEach { option ->
                Pill(option.label, tab == option.name, compact = true) { tab = option.name }
            }
        }
        AnimatedContent(
            targetState = tab,
            modifier = Modifier.fillMaxWidth().weight(1f).clipToBounds(),
            transitionSpec = { (routeEnter(motion) togetherWith routeExit(motion)).using(null) },
            label = "VK Music section",
        ) { section ->
            paneState.SaveableStateProvider(section) {
                when (section) {
                    VkTab.Music.name -> VkLibraryTab(client, model, state)
                    VkTab.Recommendations.name -> VkRecommendationsTab(client, model, state, openDestination)
                    VkTab.Playlists.name -> Box(Modifier.fillMaxSize()) {
                        VkPlaylistsTab(client, state.vkRefreshSeconds, playlists, { playlists = it }) {
                            openDestination(VkDestination.Release(it))
                        }
                    }
                    VkTab.Search.name -> VkSearchTab(client, model, state, openDestination)
                }
            }
        }
    }
}

@Composable
private fun VkRecommendationsTab(
    client: VkAudioClient,
    model: PlayerModel,
    state: PlayerState,
    open: (VkDestination) -> Unit,
) {
    var playlist by remember(client) { mutableStateOf(client.cachedRecommendations()) }
    var error by remember(client) { mutableStateOf<String?>(null) }
    var retry by remember(client) { mutableIntStateOf(0) }
    LaunchedEffect(client, retry) {
        error = null
        try {
            playlist = client.recommendationPlaylist(state.vkRefreshSeconds)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = vkErrorMessage(e)
        }
    }

    val found = playlist
    val message = error
    when {
        message != null -> VkStatusRow(message, retryable = true) { retry++ }
        found != null -> VkPlaylistDetail(found, client, model, state, back = null, open = open, section = "general")
        else -> VkStatusRow(tr("Загружаем рекомендации VK…"))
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
    open: (VkPlaylist) -> Unit,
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
                    VkPlaylistCard(playlist) { open(playlist) }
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
    BrowseTile(
        title = playlist.title,
        subtitle = listOfNotNull(
            playlist.author.takeIf(String::isNotBlank),
            playlist.edition.takeIf(String::isNotBlank),
            playlist.count.takeIf { it > 0 }?.let { tr("Треков · {0}", it) },
        ).joinToString(" · "),
        open = open,
    ) { VkCover(playlist.cover, it) }
}

@Composable
private fun VkPlaylistDetail(
    playlist: VkPlaylist,
    client: VkAudioClient,
    model: PlayerModel,
    state: PlayerState,
    back: (() -> Unit)?,
    open: (VkDestination) -> Unit,
    section: String? = null,
) {
    var tracks by remember(client, playlist.key, section) { mutableStateOf(client.cachedPlaylist(playlist, section)) }
    var error by remember(playlist.key) { mutableStateOf<String?>(null) }
    var retry by remember(playlist.key) { mutableIntStateOf(0) }

    LaunchedEffect(client, playlist.key, section, retry) {
        error = null
        try {
            tracks = client.playlistContents(playlist, state.vkRefreshSeconds, section)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = vkErrorMessage(e)
        }
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        back?.let { Pill(tr("Назад"), selected = false, icon = Glyph.Back, onClick = it) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            VkCover(playlist.cover, Modifier.size(96.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(playlist.title, style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val loaded = tracks
                val count = loaded?.size?.takeIf { it > 0 } ?: playlist.count.takeIf { it > 0 }
                if (playlist.officialAlbum && playlist.author.isNotBlank()) {
                    val soloArtist = loaded.orEmpty().flatMap(VkTrack::credits)
                        .filter { it.name.equals(playlist.author, ignoreCase = true) }.distinctBy(VkArtist::key)
                        .singleOrNull() ?: playlist.artists.singleOrNull() ?: VkArtist(playlist.author)
                    TextButton(onClick = { open(VkDestination.Artist(soloArtist)) },
                        contentPadding = PaddingValues(horizontal = 8.dp)) { Text(playlist.author) }
                }
                Text(listOfNotNull(
                    playlist.author.takeIf { it.isNotBlank() && !playlist.officialAlbum },
                    playlist.edition.takeIf(String::isNotBlank),
                    count?.let { tr("Треков · {0}", it) },
                ).joinToString(" · "), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(enabled = !loaded.isNullOrEmpty(),
                        onClick = {
                            if (!loaded.isNullOrEmpty()) model.playVk(loaded.first(), loaded, restartQueue = section != null)
                        }) {
                        Text(tr("Играть"))
                    }
                    OutlinedIconButton(enabled = !loaded.isNullOrEmpty(),
                        onClick = {
                            if (!loaded.isNullOrEmpty()) model.playVk(loaded.random(), loaded, shuffle = true, restartQueue = section != null)
                        }) {
                        PixelIcon(Glyph.Shuffle, tr("Перемешать"))
                    }
                }
            }
        }
        when {
            error != null && tracks.isNullOrEmpty() -> VkStatusRow(error!!, retryable = true) { retry++ }
            tracks == null -> VkStatusRow(tr(if (playlist.officialAlbum) "Загружаем треки альбома…" else "Загружаем треки плейлиста…"))
            tracks!!.isEmpty() -> VkStatusRow(tr(if (playlist.officialAlbum) "В альбоме нет треков" else "В плейлисте нет треков"))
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
private fun VkSearchTab(
    client: VkAudioClient,
    model: PlayerModel,
    state: PlayerState,
    open: (VkDestination) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var ownMode by rememberSaveable { mutableStateOf(false) }
    var kind by rememberSaveable { mutableStateOf(VkSearchKind.Tracks.name) }
    val searchQuery = query.trim().take(512).takeIf { it.length >= 2 }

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
        if (!ownMode) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VkSearchKind.entries.forEach { option ->
                    val label = when (option) {
                        VkSearchKind.Tracks -> tr("Треки")
                        VkSearchKind.Albums -> tr("Альбомы")
                        VkSearchKind.Artists -> tr("Артисты")
                        VkSearchKind.Playlists -> tr("Плейлисты")
                    }
                    Pill(label, kind == option.name, compact = true) { kind = option.name }
                }
            }
        }
        if (searchQuery == null) {
            VkStatusRow(tr("Введи запрос, чтобы искать в VK"))
        } else {
            key(searchQuery, ownMode) {
                VkSearchResults(client, model, state, searchQuery, ownMode,
                    if (ownMode) VkSearchKind.Tracks else VkSearchKind.valueOf(kind), open)
            }
        }
    }
}

@Composable
private fun VkSearchResults(
    client: VkAudioClient,
    model: PlayerModel,
    state: PlayerState,
    query: String,
    ownMode: Boolean,
    kind: VkSearchKind,
    open: (VkDestination) -> Unit,
) {
    var overview by remember(client) { mutableStateOf(client.cachedSearch(query, ownMode)) }
    var error by remember(client) { mutableStateOf<String?>(null) }
    var retry by remember(client) { mutableIntStateOf(0) }
    LaunchedEffect(client, retry) {
        if (overview == null) delay(350)
        error = null
        try {
            overview = client.searchOverview(query, ownMode)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = vkErrorMessage(e)
        }
    }
    val loaded = overview
    when {
        loaded != null -> {
            val resultState = rememberSaveableStateHolder()
            resultState.SaveableStateProvider(kind.name) {
                VkSearchCategory(client, model, state, ownMode, kind, loaded, open)
            }
        }
        error != null -> VkStatusRow(error!!, retryable = true) { retry++ }
        else -> VkStatusRow(tr("Ищем в VK…"))
    }
}

@Composable
private fun VkSearchCategory(
    client: VkAudioClient,
    model: PlayerModel,
    state: PlayerState,
    ownMode: Boolean,
    kind: VkSearchKind,
    overview: VkSearchPage,
    open: (VkDestination) -> Unit,
) {
    var loadedCursors by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val pages = loadedCursors.mapNotNull { client.cachedSearchContinuation(ownMode, it) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val block = overview.blocks[kind].takeUnless { ownMode || pages.isNotEmpty() }
    val cursor = if (pages.isNotEmpty()) pages.last().cursor else overview.cursor.takeIf { kind == VkSearchKind.Tracks }
    val allPages = listOf(overview) + pages
    val nextRequest = (block?.let { "$it|0" } ?: cursor)?.takeUnless { it in loadedCursors && pages.size == loadedCursors.size }
    val hasMore = nextRequest != null
    val loadMore: () -> Unit = {
        if (!loading && nextRequest != null) {
            loading = true
            error = null
            scope.launch {
                try {
                    client.searchContinuation(ownMode, nextRequest)
                    loadedCursors = (loadedCursors + nextRequest).distinct()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = vkErrorMessage(e)
                } finally {
                    loading = false
                }
            }
        }
    }
    val footer: @Composable () -> Unit = {
        when {
            error != null -> VkStatusRow(error!!, retryable = true, retry = loadMore)
            loading -> VkStatusRow(tr("Загружаем ещё…"))
            hasMore -> TextButton(onClick = loadMore) { Text(tr("Показать ещё")) }
        }
    }
    when (kind) {
        VkSearchKind.Tracks -> {
            val tracks = allPages.flatMap(VkSearchPage::items).distinctBy(VkTrack::key)
            if (tracks.isEmpty() && !hasMore) VkStatusRow(tr("В VK совпадений нет"))
            else LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(tracks, key = { _, track -> track.key }) { index, track ->
                    VkTrackRow(track, index + 1, tracks, state, model)
                }
                item("more") { footer() }
            }
        }
        VkSearchKind.Artists -> {
            val artists = allPages.flatMap(VkSearchPage::artists).distinctBy(VkArtist::key)
            if (artists.isEmpty()) VkStatusRow(tr("В VK совпадений нет"))
            else LazyVerticalGrid(GridCells.Adaptive(144.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(artists, key = VkArtist::key) { artist ->
                    BrowseTile(artist.name, tr("Артист"), open = { open(VkDestination.Artist(artist)) }) {
                        VkCover(artist.cover, it, artist = true)
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) { footer() }
            }
        }
        VkSearchKind.Albums, VkSearchKind.Playlists -> {
            val albums = kind == VkSearchKind.Albums
            val releases = allPages.flatMap(VkSearchPage::releases)
                .filter { it.officialAlbum == albums }.distinctBy(VkPlaylist::key)
            if (releases.isEmpty() && !hasMore) VkStatusRow(tr("В VK совпадений нет"))
            else LazyVerticalGrid(GridCells.Adaptive(154.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(releases, key = VkPlaylist::key) { release ->
                    VkPlaylistCard(release) { open(VkDestination.Release(release)) }
                }
                item(span = { GridItemSpan(maxLineSpan) }) { footer() }
            }
        }
    }
}

@Composable
private fun VkArtistDetail(
    artist: VkArtist,
    client: VkAudioClient,
    model: PlayerModel,
    state: PlayerState,
    back: () -> Unit,
    open: (VkDestination) -> Unit,
) {
    var result by remember(client, artist) { mutableStateOf(client.cachedArtistPage(artist)) }
    var loading by remember(client, artist) { mutableStateOf(true) }
    var error by remember(client, artist) { mutableStateOf<String?>(null) }
    var retry by remember(client, artist) { mutableIntStateOf(0) }
    LaunchedEffect(client, artist, retry) {
        error = null
        loading = true
        try {
            val refresh = if (retry == 0) state.vkRefreshSeconds else 0
            result = client.artistPage(artist, refresh) { preview ->
                if (result == null) result = preview
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = vkErrorMessage(e)
        } finally {
            loading = false
        }
    }

    val loaded = result
    LazyVerticalGrid(GridCells.Adaptive(154.dp), Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Pill(tr("Назад"), selected = false, icon = Glyph.Back, onClick = back)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    VkCover(loaded?.artist?.cover ?: artist.cover, Modifier.size(110.dp), artist = true)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(artist.name, style = MaterialTheme.typography.headlineMedium)
                        val tracks = loaded?.tracks.orEmpty()
                        if (tracks.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { model.playVk(tracks.first(), tracks) }) { Text(tr("Играть")) }
                            OutlinedIconButton(onClick = { model.playVk(tracks.random(), tracks, shuffle = true) }) {
                                PixelIcon(Glyph.Shuffle, tr("Перемешать"))
                            }
                        }
                    }
                }
            }
        }
        if (loading) item(span = { GridItemSpan(maxLineSpan) }) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        error?.let { message ->
            item(span = { GridItemSpan(maxLineSpan) }) { VkStatusRow(message, retryable = true) { retry++ } }
        }
        if (loaded != null) {
            if (!loading && error == null && loaded.albums.isEmpty() && loaded.tracks.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { VkStatusRow(tr("В VK совпадений нет")) }
            }
            if (loaded.albums.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(tr("Альбомы"), style = MaterialTheme.typography.titleLarge)
                }
                items(loaded.albums, key = { "album:${it.key}" }) { release ->
                    VkPlaylistCard(release) { open(VkDestination.Release(release)) }
                }
            }
            if (loaded.tracks.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    val title = if (loaded.tracksFromAlbums) tr("Треки из альбомов") else tr("Треки")
                    Text(title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleLarge)
                }
                items(loaded.tracks.size, key = { "track:${loaded.tracks[it].key}" },
                    span = { GridItemSpan(maxLineSpan) }) { index ->
                    VkTrackRow(loaded.tracks[index], index + 1, loaded.tracks, state, model)
                }
            } else if (!loading && error == null && loaded.albums.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    VkStatusRow(tr("Не удалось загрузить треки исполнителя."), retryable = true) { retry++ }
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

private val vkArtistCovers = object : LinkedHashMap<String, CoverData>(32, .75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CoverData>?): Boolean = size > 32
}

@Composable
private fun VkCover(url: String, modifier: Modifier, artist: Boolean = false) {
    val cached = if (artist) vkArtistCovers[url] else null
    val cover by produceState<CoverData?>(cached, url, artist) {
        value = if (artist) vkArtistCovers[url] else null
        if (value != null) return@produceState
        val uri = vkImageUri(url) ?: return@produceState
        val loaded = runInterruptible(Dispatchers.IO) {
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
        if (artist && loaded != null) vkArtistCovers[url] = loaded
        value = loaded
    }
    if (artist) ArtistPicture(cover, modifier.aspectRatio(1f))
    else Cover(cover, modifier.aspectRatio(1f))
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
