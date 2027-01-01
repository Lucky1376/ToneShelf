package pixelplayer.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import pixelplayer.desktop.ArtworkQuality
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.currentLocale
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.online.VkApiException
import pixelplayer.desktop.online.VkAudioClient
import pixelplayer.desktop.online.VkArtist
import pixelplayer.desktop.online.VkLibraryPage
import pixelplayer.desktop.online.VkSearchKind
import pixelplayer.desktop.online.VkSearchPage
import pixelplayer.desktop.online.VkBrowserInstallation
import pixelplayer.desktop.online.VkMusicAccount
import pixelplayer.desktop.online.VkMusicProfile
import pixelplayer.desktop.online.VkPlaylist
import pixelplayer.desktop.online.VkTrack
import pixelplayer.desktop.online.downloadId
import pixelplayer.desktop.online.ChromiumPackage
import pixelplayer.desktop.online.chromiumSources
import pixelplayer.desktop.online.chromiumPackage
import pixelplayer.desktop.online.vkAvatarUri
import pixelplayer.desktop.online.vkImageUri
import pixelplayer.desktop.ArtworkFetch
import java.text.NumberFormat

private enum class AccountChoice { Connect, Retry, Cancel }

private data class VkAccountCheck(
    val candidate: VkMusicProfile,
    val preview: List<String>,
    val choice: CompletableDeferred<AccountChoice> = CompletableDeferred(),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VkMusicSettings(
    account: VkMusicAccount,
    openChromium: () -> Unit,
    openMusic: () -> Unit,
    seconds: Int,
    save: (Int) -> Unit,
) {
    val profile by account.profile.collectAsState()
    val installation by account.browserInstallation.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingAccount by remember { mutableStateOf<VkAccountCheck?>(null) }

    pendingAccount?.let { (candidate, preview, decision) ->
        val same = profile?.handle == candidate.handle
        AlertDialog(
            onDismissRequest = { decision.complete(AccountChoice.Cancel) },
            title = {
                pixelplayer.desktop.ui.MenuPresence()
                 Text(if (same) tr("Этот аккаунт уже подключён") else tr("Подключить аккаунт VK")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    VkProfileRow(candidate)
                    if (preview.isNotEmpty()) {
                        Text(tr("Моя музыка"), color = MaterialTheme.colorScheme.primary)
                        preview.forEach { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                    }
                    Text(tr("Если QR открывает другой аккаунт, войди по номеру телефона."))
                }
            },
            confirmButton = {
                if (!same) Button(onClick = { decision.complete(AccountChoice.Connect) }) { Text(tr("Подключить")) }
                else Button(onClick = { decision.complete(AccountChoice.Retry) }) { Text(tr("Выбрать другой")) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { decision.complete(AccountChoice.Cancel) }) { Text(tr("Отмена")) }
                    if (!same) TextButton(onClick = { decision.complete(AccountChoice.Retry) }) {
                        Text(tr("Выбрать другой"))
                    }
                }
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
                do {
                    var retry = false
                    account.webLogin { candidate, preview ->
                        val check = VkAccountCheck(candidate, preview)
                        pendingAccount = check
                        try {
                            val choice = check.choice.await()
                            retry = choice == AccountChoice.Retry
                            choice == AccountChoice.Connect
                        } finally {
                            pendingAccount = null
                        }
                    }
                } while (retry)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: tr("Не удалось войти через браузер.")
            } finally {
                busy = false
            }
        }
    }

    val connected = profile
    AccountPanel(MusicBrand.VK, connected != null, busy, seconds, save, openMusic, change = ::signIn, disconnect = {
        busy = true
        scope.launch {
            try {
                runInterruptible(Dispatchers.IO) { account.disconnect() }
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = tr("Не удалось удалить локальный профиль VK.")
            } finally {
                busy = false
            }
        }
    }) {
        if (connected != null) VkProfileRow(connected)
        else if (installation == VkBrowserInstallation.Installed) {
            Button(enabled = !busy, onClick = ::signIn) { Text(tr("Войти по QR или номеру")) }
        } else MusicChromiumLink(openChromium)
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
    var confirm by remember { mutableStateOf(false) }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = {
            pixelplayer.desktop.ui.MenuPresence()
             Text(tr("Удалить Chromium?")) },
        text = { Text(tr("Для входа нужен встроенный Chromium.")) },
        confirmButton = { Button({ confirm = false; remove() }) { Text(tr("Удалить Chromium")) } },
        dismissButton = { OutlinedButton({ confirm = false }) { Text(tr("Отмена")) } },
    )
    ServicePanel(MaterialTheme.colorScheme.primary) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelIcon(Glyph.Display, null, Modifier.size(32.dp), MaterialTheme.colorScheme.primary)
            Text("Chromium", style = MaterialTheme.typography.headlineSmall)
        }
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
                OutlinedButton({ confirm = true }) { Text(tr("Удалить Chromium")) }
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
    SettingsCard(tr("Загрузки из VK Музыки")) {
        DownloadLocationRow(tr("Папка загрузок"), tr("Треки, скачанные из VK Music."),
            state.vkDownloadFolder, transfer == null, change = model::setVkDownloadFolder)
    }
}

private enum class VkTab(val label: String, val icon: Glyph) {
    Music("Моя музыка", Glyph.Library), Playlists("Плейлисты", Glyph.Playlist), Recommendations("Для вас", Glyph.SmartMix),
}

private enum class VkFilter(val label: String, val icon: Glyph, val kind: VkSearchKind?) {
    Tracks("Треки", Glyph.Music, VkSearchKind.Tracks), Albums("Альбомы", Glyph.Library, VkSearchKind.Albums),
    Artists("Артисты", Glyph.Headphones, VkSearchKind.Artists), Playlists("Плейлисты", Glyph.Playlist, VkSearchKind.Playlists),
    Library("В моей музыке", Glyph.Favorite, null),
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
    var tab by rememberSaveable { mutableStateOf(VkTab.Music) }
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(VkFilter.Tracks) }
    var revision by remember { mutableIntStateOf(0) }
    val paneState = rememberSaveableStateHolder()
    val motion = LocalPixelMotion.current
    LaunchedEffect(query) {
        if (query.isNotBlank()) delay(400)
        submitted = query.trim()
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (profile == null) {
            FilledTonalButton(onClick = openSettings) { Text(tr("Настройки")) }
            return@Column
        }
        when (destination) {
            is VkDestination.Artist -> {
                ServiceBack(MusicBrand.VK, tr("Артист"), back)
                VkArtistDetail(destination.artist, client, model, state, openDestination)
                return@Column
            }
            is VkDestination.Release -> {
                ServiceBack(MusicBrand.VK, tr(if (destination.release.officialAlbum) "Альбом" else "Плейлист"), back)
                VkPlaylistDetail(destination.release, client, model, state, openDestination)
                return@Column
            }
            null -> Unit
        }
        ServiceHeader(MusicBrand.VK, query, { query = it.take(512) }, { submitted = query.trim() }) {
            submitted = query.trim()
            revision++
        }
        if (query.isBlank()) {
            ConnectedChoices(VkTab.entries.map { Choice(tr(it.label), it.icon) }, tab.ordinal) {
                tab = VkTab.entries[it]
                revision = 0
            }
        } else {
            ConnectedChoices(VkFilter.entries.map { Choice(tr(it.label), it.icon) }, filter.ordinal) {
                filter = VkFilter.entries[it]
                submitted = query.trim()
                revision = 0
            }
        }
        val selection = if (query.isBlank()) tab.name else "search-" + filter.name
        AnimatedContent(selection, Modifier.fillMaxWidth().weight(1f).clipToBounds(),
            transitionSpec = { (routeEnter(motion) togetherWith routeExit(motion)).using(null) },
            label = "VK Music section",
        ) { section ->
            paneState.SaveableStateProvider(section) {
                val refresh = if (revision == 0) state.vkRefreshSeconds else 0
                key(revision) {
                    when (section) {
                        VkTab.Music.name -> VkLibraryTab(client, model, state, openDestination, refresh)
                        VkTab.Recommendations.name -> VkRecommendationsTab(client, model, state, openDestination, refresh)
                        VkTab.Playlists.name -> {
                            var playlists by remember { mutableStateOf(client.cachedPlaylists()) }
                            VkPlaylistsTab(client, refresh, playlists, { playlists = it }) {
                                openDestination(VkDestination.Release(it))
                            }
                        }
                        else -> key(submitted) {
                            val kind = VkFilter.valueOf(section.removePrefix("search-")).kind
                            when {
                                submitted != query.trim() -> ServiceNotice(tr("Ищем в VK…"), loading = true)
                                submitted.length < 2 -> ServiceNotice(tr("Введите хотя бы два символа"))
                                kind == null -> VkLibraryTab(client, model, state, openDestination, refresh, submitted)
                                else -> VkSearchResults(client, model, state, submitted, kind, openDestination, revision > 0)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VkCollectionActions(
    model: PlayerModel, available: Boolean, load: suspend () -> List<VkTrack>,
) {
    val scope = rememberCoroutineScope()
    var preparing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        PlayActions(available && !preparing) { shuffle ->
            preparing = true
            error = null
            scope.launch {
                try {
                    val tracks = load().distinctBy(VkTrack::key)
                    if (tracks.isNotEmpty()) model.playVk(if (shuffle) tracks.random() else tracks.first(), tracks,
                        shuffle, restartQueue = true)
                    else error = tr("В медиатеке VK пока нет треков")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = vkErrorMessage(e)
                } finally {
                    preparing = false
                }
            }
        }
        if (preparing) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun VkRecommendationsTab(
    client: VkAudioClient,
    model: PlayerModel,
    state: PlayerState,
    open: (VkDestination) -> Unit,
    refresh: Int,
) {
    var playlist by remember(client) { mutableStateOf(client.cachedRecommendations()) }
    var error by remember(client) { mutableStateOf<String?>(null) }
    var retry by remember(client) { mutableIntStateOf(0) }
    LaunchedEffect(client, retry) {
        error = null
        try {
            playlist = client.recommendationPlaylist(if (retry > 0) 0 else refresh)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = vkErrorMessage(e)
        }
    }

    val found = playlist
    val message = error
    when {
        message != null -> ServiceNotice(message) { retry++ }
        found != null -> VkPlaylistDetail(found, client, model, state, open, section = "general", refresh = refresh)
        else -> ServiceNotice(tr("Загружаем рекомендации VK…"), true)
    }
}

// ---------------------------------- library ----------------------------------

internal suspend fun collectLibrary(first: List<VkTrack>, next: String?, load: suspend (String) -> VkLibraryPage): List<VkTrack> {
    val seen = mutableSetOf<String>()
    val tracks = first.toMutableList()
    var cursor = next
    while (cursor != null && seen.add(cursor)) {
        val page = load(cursor)
        tracks.addAll(page.items)
        cursor = page.cursor
    }
    return tracks.distinctBy(VkTrack::key)
}

internal fun List<VkTrack>.inLibrary(query: String): List<VkTrack> {
    val terms = query.trim().split(Regex("\\s+"))
    return filter { track ->
        val text = listOf(track.artist, track.title, track.album).joinToString(" ")
        terms.all { text.contains(it, ignoreCase = true) }
    }
}

@Composable
private fun VkLibraryTab(client: VkAudioClient, model: PlayerModel, state: PlayerState,
    open: (VkDestination) -> Unit, refresh: Int, query: String = "",
) {
    val cached = remember(client) { client.cachedLibrary() }
    var tracks by remember { mutableStateOf(cached?.items) }
    var cursor by remember { mutableStateOf(cached?.cursor) }
    val seen = remember { mutableSetOf<String>() }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    val listState = rememberLazyListState()
    val visible = remember(tracks, query) { if (query.isEmpty()) tracks else tracks?.inLibrary(query) }
    var pageRequested by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(client, retry) {
        loading = true
        error = null
        seen.clear()
        try {
            val page = client.libraryPage(null, if (retry > 0) 0 else refresh)
            tracks = page.items.distinctBy(VkTrack::key)
            cursor = page.cursor
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = vkErrorMessage(e)
        } finally {
            loading = false
        }
    }
    LaunchedEffect(client, retry, query) {
        snapshotFlow {
            val size = tracks.orEmpty().size
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            cursor?.takeIf { !loading && error == null &&
                (last >= size - 15 || query.isNotEmpty() || size < pageRequested) }
        }.collect { next ->
            if (next == null) return@collect
            loading = true
            try {
                val page = client.libraryPage(next, state.vkRefreshSeconds)
                seen.add(next)
                tracks = (tracks.orEmpty() + page.items).distinctBy(VkTrack::key)
                cursor = page.cursor?.takeUnless { it in seen }
                pageRequested = maxOf(pageRequested, tracks.orEmpty().size)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = vkErrorMessage(e)
            } finally {
                loading = false
            }
        }
    }
    val loaded = visible.orEmpty()
    LazyColumn(Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (loaded.isNotEmpty()) item("library") {
            ServiceHeading(tr(if (query.isEmpty()) "Медиатека" else "В моей музыке")) {
                VkCollectionActions(model, query.isEmpty() || cursor == null) {
                    if (query.isNotEmpty()) loaded
                    else collectLibrary(loaded, cursor) { client.libraryPage(it, state.vkRefreshSeconds) }
                }
            }
        }
        itemsIndexed(loaded, key = { _, track -> track.key }) { index, track ->
            VkTrackRow(track, index + 1, loaded, state, model, open)
        }
        item("end") {
            when {
                error != null -> ServiceNotice(error!!) { retry++ }
                loading || (query.isNotEmpty() && cursor != null) -> ServiceNotice(tr("Загружаем медиатеку VK…"), true)
                loaded.isEmpty() -> ServiceNotice(tr(if (query.isEmpty()) "В медиатеке VK пока нет треков" else "В VK совпадений нет"))
                cursor != null -> ServiceMore { pageRequested = loaded.size + 1 }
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
            val loaded = client.playlistPage(0, if (retry > 0) 0 else refreshSeconds)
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
        error != null && loaded == null -> ServiceNotice(error!!) { retry++ }
        loaded == null -> ServiceNotice(tr("Загружаем плейлисты VK…"), true)
        loaded.isEmpty() -> ServiceNotice(tr("Плейлистов в VK пока нет"))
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
            LazyVerticalGrid(columns = GridCells.Adaptive(166.dp), state = gridState,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 8.dp)) {
                items(loaded, key = { it.key }) { playlist ->
                    VkPlaylistCard(playlist) { open(playlist) }
                }
                if (loadingMore) item("vk:loading", span = { GridItemSpan(maxLineSpan) }) { ServiceNotice(tr("Загружаем ещё…"), true) }
                error?.let { message ->
                    item("vk:error", span = { GridItemSpan(maxLineSpan) }) {
                        ServiceNotice(message) {
                            if (pagingFailed) scope.launch { loadMore(loaded) } else retry++
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VkPlaylistCard(playlist: VkPlaylist, artistPage: Boolean = false, open: () -> Unit) {
    BrowseTile(
        title = playlist.title,
        subtitle = listOfNotNull(
            playlist.author.takeIf { !artistPage && it.isNotBlank() },
            playlist.edition.takeIf(String::isNotBlank),
            playlist.year?.toString()?.takeUnless(playlist.edition::contains),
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
    open: (VkDestination) -> Unit,
    section: String? = null,
    refresh: Int = state.vkRefreshSeconds,
) {
    var tracks by remember(client, playlist.key, section) { mutableStateOf(client.cachedPlaylist(playlist, section)) }
    var error by remember(playlist.key) { mutableStateOf<String?>(null) }
    var retry by remember(playlist.key) { mutableIntStateOf(0) }

    LaunchedEffect(client, playlist.key, section, retry) {
        error = null
        try {
            tracks = client.playlistContents(playlist, if (retry == 0) refresh else 0, section)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = vkErrorMessage(e)
        }
    }
    val loaded = tracks.orEmpty()
    val cover = rememberVkCover(playlist.cover.ifBlank { loaded.firstOrNull()?.thumb.orEmpty() })
    val credit = playlist.author.ifBlank { if (playlist.officialAlbum) loaded.firstOrNull()?.artist.orEmpty() else "" }
    val artist = remember(loaded, credit) {
        if (!playlist.officialAlbum || credit.isBlank()) null
        else loaded.asSequence().flatMap(VkTrack::credits).firstOrNull { it.name.equals(credit, true) }
            ?: playlist.artists.singleOrNull() ?: VkArtist(credit)
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item("header") {
            val count = loaded.size.takeIf { it > 0 } ?: playlist.count.takeIf { it > 0 }
            val year = playlist.year ?: loaded.firstNotNullOfOrNull { it.release?.takeIf { r -> r.key == playlist.key }?.year }
            val facts = listOfNotNull(playlist.edition.takeIf(String::isNotBlank), year?.toString()?.takeUnless(playlist.edition::contains),
                count?.let { tr("Треков · {0}", it) }).joinToString(" · ")
            ServiceHero(MusicBrand.VK, playlist.title, facts, cover, credit = credit,
                onCredit = artist?.let { { open(VkDestination.Artist(it)) } }) {
                VkCollectionActions(model, loaded.isNotEmpty()) { loaded }
            }
        }
        itemsIndexed(loaded, key = { index, track -> track.key + "-" + index }) { index, track ->
            VkTrackRow(track, index + 1, loaded, state, model, open)
        }
        item("status") {
            when {
                error != null -> ServiceNotice(error!!) { retry++ }
                tracks == null -> ServiceNotice(tr(if (playlist.officialAlbum) "Загружаем треки альбома…" else "Загружаем треки плейлиста…"), true)
                loaded.isEmpty() -> ServiceNotice(tr(if (playlist.officialAlbum) "В альбоме нет треков" else "В плейлисте нет треков"))
            }
        }
    }
}

// ---------------------------------- search ----------------------------------

@Composable
private fun VkSearchResults(
    client: VkAudioClient,
    model: PlayerModel,
    state: PlayerState,
    query: String,
    kind: VkSearchKind,
    open: (VkDestination) -> Unit,
    force: Boolean,
) {
    var overview by remember(client) { mutableStateOf(client.cachedSearch(query)) }
    var error by remember(client) { mutableStateOf<String?>(null) }
    var retry by remember(client) { mutableIntStateOf(0) }
    LaunchedEffect(client, retry) {
        error = null
        try {
            overview = client.searchOverview(query, if (force || retry > 0) 0 else 60)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = vkErrorMessage(e)
        }
    }
    val loaded = overview
    when {
        error != null -> ServiceNotice(error!!) { retry++ }
        loaded != null -> {
            val resultState = rememberSaveableStateHolder()
            resultState.SaveableStateProvider(kind.name) {
                VkSearchCategory(client, model, state, kind, loaded, open)
            }
        }
        else -> ServiceNotice(tr("Ищем в VK…"), true)
    }
}

@Composable
private fun VkSearchCategory(
    client: VkAudioClient,
    model: PlayerModel,
    state: PlayerState,
    kind: VkSearchKind,
    overview: VkSearchPage,
    open: (VkDestination) -> Unit,
) {
    var loadedCursors by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val pages = loadedCursors.mapNotNull { client.cachedSearchContinuation(it) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val block = overview.blocks[kind].takeUnless { pages.isNotEmpty() }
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
                    client.searchContinuation(nextRequest)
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
            error != null -> ServiceNotice(error!!, retry = loadMore)
            loading -> ServiceNotice(tr("Загружаем ещё…"), true)
            hasMore -> ServiceMore(onClick = loadMore)
        }
    }
    when (kind) {
        VkSearchKind.Tracks -> {
            val tracks = allPages.flatMap(VkSearchPage::items).distinctBy(VkTrack::key)
            if (tracks.isEmpty() && !hasMore) ServiceNotice(tr("В VK совпадений нет"))
            else LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(tracks, key = { _, track -> track.key }) { index, track ->
                    VkTrackRow(track, index + 1, tracks, state, model, open)
                }
                item("more") { footer() }
            }
        }
        VkSearchKind.Artists -> {
            val artists = allPages.flatMap(VkSearchPage::artists).distinctBy(VkArtist::key)
            if (artists.isEmpty() && !hasMore) ServiceNotice(tr("В VK совпадений нет"))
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
            if (releases.isEmpty() && !hasMore) ServiceNotice(tr("В VK совпадений нет"))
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
    val tracks = loaded?.tracks.orEmpty()
    val albums = remember(loaded) { loaded?.albums.orEmpty().groupBy { it.count in 1..2 } }
    val long = albums[false].orEmpty()
    val short = albums[true].orEmpty()
    var choice by rememberSaveable { mutableIntStateOf(-1) }
    val tab = if (choice >= 0) choice else if (long.isEmpty()) 1 else 0
    var limit by rememberSaveable { mutableIntStateOf(10) }
    var discography by rememberSaveable { mutableStateOf(false) }
    val cover = rememberVkCover(loaded?.artist?.cover?.ifBlank { artist.cover } ?: artist.cover)
    val motion = LocalPixelMotion.current
    LazyVerticalGrid(GridCells.Adaptive(158.dp), Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        item("header", span = { GridItemSpan(maxLineSpan) }) {
            ServiceHero(MusicBrand.VK, loaded?.artist?.name?.ifBlank { artist.name } ?: artist.name,
                if (tracks.isEmpty()) tr("Артист") else tr("Треков · {0}", tracks.size), cover, artist = true) {
                VkCollectionActions(model, tracks.isNotEmpty() && !loading) { tracks }
            }
        }
        if (loading) item(span = { GridItemSpan(maxLineSpan) }) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        error?.let { message ->
            item(span = { GridItemSpan(maxLineSpan) }) { ServiceNotice(message) { retry++ } }
        }
        if (tracks.isNotEmpty() && albums.isNotEmpty()) item("sections", span = { GridItemSpan(maxLineSpan) }) {
            ConnectedChoices(listOf(Choice(tr("Обзор"), Glyph.Music), Choice(tr("Дискография"), Glyph.Library)),
                if (discography) 1 else 0) { discography = it == 1 }
        }
        if (!discography && tracks.isNotEmpty()) {
            item("popular", span = { GridItemSpan(maxLineSpan) }) {
                ServiceHeading(tr(if (loaded?.tracksFromAlbums == true) "Треки из альбомов" else "Треки"))
            }
            items(minOf(limit, tracks.size), key = { "t-" + tracks[it].key }, span = { GridItemSpan(maxLineSpan) }) { i ->
                VkTrackRow(tracks[i], i + 1, tracks, state, model, open)
            }
            if (tracks.size > limit) item(span = { GridItemSpan(maxLineSpan) }) { ServiceMore { limit += 10 } }
        } else if (tracks.isEmpty() && !loading && error == null) item(span = { GridItemSpan(maxLineSpan) }) {
            if (albums.isEmpty()) ServiceNotice(tr("В VK совпадений нет"))
            else ServiceNotice(tr("Не удалось загрузить треки исполнителя.")) { retry++ }
        }
        if (albums.isNotEmpty()) {
            item("categories", span = { GridItemSpan(maxLineSpan) }) {
                ConnectedChoices(listOf(Choice(tr("Альбомы"), count = long.size),
                    Choice(tr("Релизы"), count = short.size)), tab) { choice = it }
            }
            val releases = if (tab == 0) long else short
            if (releases.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { ServiceNotice(tr("Ничего не найдено")) }
            items(releases, key = { "release-" + it.key }) { release ->
                Box(if (motion) Modifier.animateItem() else Modifier) {
                    VkPlaylistCard(release, artistPage = true) { open(VkDestination.Release(release)) }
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
private fun VkTrackRow(track: VkTrack, position: Int, list: List<VkTrack>, state: PlayerState,
    model: PlayerModel, open: (VkDestination) -> Unit,
) {
    var removeDownload by remember(track.downloadId) { mutableStateOf(false) }
    val downloaded = track.downloadId in state.vkDownloaded
    val current = model.vkTrack(state.current?.path)?.downloadId == track.downloadId
    val details = listOf(track.artist, track.album).filter(String::isNotBlank).joinToString(" · ")
    MusicTrackRow(track.title, details, formatClock(track.durationMs), position, current, state.audio.playing, true,
        play = { model.playVk(track, list) }, artwork = {
            val cover = if (downloaded) {
                val key = ArtworkKey("vk-cover:${track.downloadId}", 0, null, ArtworkSize.CARD)
                val local by produceState(artworkLoader.preview(key), key, track.thumb) {
                    value = artworkLoader.load(key, online = true) { model.downloadedVkArtwork(track) }
                }
                local
            } else rememberVkCover(track.thumb)
            Cover(cover, it.aspectRatio(1f))
        }, quick = {
            if (track.explicit) Surface(shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer) {
                Text("E", Modifier.padding(horizontal = 7.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
            }
            VkTrackDownloadButton(track, state, model)
        }) { close ->
        TrackAction(tr("Играть следующим"), Glyph.Next) { close(); model.rememberVkTrack(track)?.let(model::queueNext) }
        TrackAction(tr("Добавить в очередь"), Glyph.PlaylistAdd) { close(); model.rememberVkTrack(track)?.let(model::enqueue) }
        track.release?.let { album ->
            TrackAction(tr("Открыть альбом"), Glyph.Library) { close(); open(VkDestination.Release(album)) }
        }
        track.artists.distinctBy(VkArtist::key).forEach { artist ->
            TrackAction(artist.name, Glyph.Headphones, image = { VkArtistMenuArtwork(artist, model) }) {
                close()
                open(VkDestination.Artist(artist))
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.outlineVariant)
        if (downloaded) TrackAction(tr("Удалить загрузку"), Glyph.Close) { close(); removeDownload = true }
        else {
            val transfer by model.vkDownload.collectAsState()
            TrackAction(tr("Скачать"), Glyph.Download, transfer == null) { close(); model.downloadVk(track) }
        }
    }
    if (removeDownload && downloaded) {
        RemoveDownloadDialog(track.title, dismiss = { removeDownload = false }) { model.removeVkDownload(track) }
    }
}

@Composable
private fun VkTrackDownloadButton(track: VkTrack, state: PlayerState, model: PlayerModel) {
    if (track.downloadId in state.vkDownloaded) {
        PixelIcon(Glyph.Check, tr("Скачано"), Modifier.size(24.dp), MaterialTheme.colorScheme.primary)
        return
    }
    val transfer by model.vkDownload.collectAsState()
    val active = transfer
    if (active?.id == track.downloadId) {
        val progress = active.progress
        if (progress == null) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        else Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
    } else {
        ToolIcon(Glyph.Download, tr("Скачать"), enabled = active == null) { model.downloadVk(track) }
    }
}

@Composable
internal fun VkArtistMenuArtwork(artist: VkArtist, model: PlayerModel) {
    val url by produceState(artist.cover, artist, model) {
        value = artist.cover.ifBlank {
            try {
                model.vkArtistCover(artist).orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ""
            }
        }
    }
    VkCover(url, Modifier.size(30.dp), artist = true)
}

@Composable
private fun VkCover(url: String, modifier: Modifier, artist: Boolean = false) {
    val cover = rememberVkCover(url)
    if (artist) ArtistPicture(cover, modifier.aspectRatio(1f))
    else Cover(cover, modifier.aspectRatio(1f))
}

@Composable
private fun rememberVkCover(url: String): CoverData? {
    val uri = vkImageUri(url) ?: return null
    return rememberVkImage(uri)
}

@Composable
private fun rememberVkImage(uri: java.net.URI): CoverData? {
    val key = ArtworkKey(uri.toString(), 0, null, ArtworkSize.CARD, ArtworkQuality.BALANCED)
    val cover by produceState(artworkLoader.preview(key), key) {
        value = artworkLoader.load(key, online = true) {
            runInterruptible(Dispatchers.IO) {
                runCatching { ArtworkFetch.read(uri.toString()) }.getOrNull()
            }
        }
    }
    return cover
}

@Composable
private fun VkProfileRow(profile: VkMusicProfile) {
    val cover = vkAvatarUri(profile.avatar)?.let { rememberVkImage(it) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            val artwork = cover
            if (artwork == null) PixelIcon(Glyph.Music, null, Modifier.size(24.dp))
            else Image(artwork.image, contentDescription = null, modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f)) {
            Text(profile.name.ifBlank { "@${profile.handle}" }, style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (profile.name.isNotBlank()) {
                Text("@${profile.handle}", color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
