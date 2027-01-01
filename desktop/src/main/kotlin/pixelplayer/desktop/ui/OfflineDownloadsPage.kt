package pixelplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.LibraryQuery
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.displayArtist
import pixelplayer.desktop.library.displayTitle
import pixelplayer.desktop.online.DownloadService
import pixelplayer.desktop.online.OfflineFile
import pixelplayer.desktop.online.StandaloneDownload
import java.text.NumberFormat
import java.nio.file.Path
import javax.swing.JFileChooser
import kotlinx.coroutines.launch

internal val LocalDownloadedPaths = compositionLocalOf<Set<String>> { emptySet() }

@Composable
internal fun TrackDownloadBadge(track: Track?) {
    if (track?.path !in LocalDownloadedPaths.current) return
    DownloadedBadge()
}

@Composable
internal fun DownloadedBadge() {
    val colors = MaterialTheme.colorScheme
    val label = tr("Скачано")
    DownloadTooltip(label) {
        Box(
            Modifier.size(19.dp).clip(CircleShape).background(colors.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            PixelIcon(Glyph.Download, label, Modifier.size(12.dp), tint = colors.onSecondaryContainer)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadTooltip(label: String, state: TooltipState = rememberTooltipState(), content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = state,
        content = content,
    )
}

@Composable
internal fun OfflineSettingsPage(state: PlayerState, model: PlayerModel, openManager: () -> Unit, modifier: Modifier) {
    LaunchedEffect(model) { model.refreshStandaloneDownloads() }
    val colors = MaterialTheme.colorScheme
    val soulseek by model.soulseekDownload.collectAsState()
    val jioSaavn by model.jioSaavnDownload.collectAsState()
    val vk by model.vkDownload.collectAsState()
    val files = rememberDownloadFiles(state)
    val transferCount = state.offlineTransfers.size + listOfNotNull(soulseek, jioSaavn, vk).size
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth().interactiveCard(LargeCorner, tr("Управление загрузками"), openManager),
                shape = LargeCorner, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer,
            ) {
                Row(
                    Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Surface(shape = CircleShape, color = colors.secondary, contentColor = colors.onSecondary) {
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            PixelIcon(Glyph.Download, null)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(tr("Управление загрузками"), style = MaterialTheme.typography.titleLarge)
                        Text(tr("{0} треков · {1}", files.size, downloadSize(files.sumOf { it.file.bytes })),
                            style = MaterialTheme.typography.bodyMedium)
                        if (transferCount > 0) {
                            Text(tr("В очереди · {0}", transferCount), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    PixelIcon(Glyph.Forward, null, Modifier.size(20.dp))
                }
            }
        }
        item {
            SettingsCard(tr("Папки загрузок")) {
                DownloadLocationRow(
                    tr("Музыкальный сервер"), tr("Треки и плейлисты, скачанные с Navidrome или Jellyfin."),
                    state.offlineFolder, true,
                    supportingText = tr("В выбранной папке создаётся подпапка ToneShelf-Offline."),
                ) { model.setServerDownloadFolder(it) }
                HorizontalDivider(color = colors.outlineVariant)
                DownloadLocationRow("Soulseek", tr("Файлы, скачанные из поиска Soulseek."),
                    state.soulseekDownloadFolder, soulseek == null, change = model::setSoulseekDownloadFolder)
                HorizontalDivider(color = colors.outlineVariant)
                DownloadLocationRow("JioSaavn", tr("Треки, скачанные из поиска JioSaavn."),
                    state.jioSaavnDownloadFolder, jioSaavn == null, change = model::setJioSaavnDownloadFolder)
                HorizontalDivider(color = colors.outlineVariant)
                DownloadLocationRow("VK Music", tr("Треки, скачанные из VK Music."),
                    state.vkDownloadFolder, vk == null, change = model::setVkDownloadFolder)
            }
        }
        item {
            SettingsCard(tr("Автозагрузка")) {
                SettingsSwitch(tr("Скачивать избранное"), tr("Сохранять треки с музыкального сервера при добавлении в избранное."),
                    state.offlineAutoDownloadFavorites, model::setAutoDownloadFavorites)
                if (state.serverPlaylists.isNotEmpty()) AutomaticPlaylistDownloads(state, model)
            }
        }
        item { DownloadQualitySettings(state, model) }
        item { PlaybackCacheSettings(model) }
    }
}

@Composable
private fun AutomaticPlaylistDownloads(state: PlayerState, model: PlayerModel) {
    var show by rememberSaveable { mutableStateOf(false) }
    val playlists = remember(state.serverPlaylists) {
        state.serverPlaylists.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }
    OutlinedButton(onClick = { show = true }) { Text(tr("Плейлисты для автозагрузки")) }
    if (show) AlertDialog(
        onDismissRequest = { show = false },
        title = {
            pixelplayer.desktop.ui.MenuPresence()
             Text(tr("Плейлисты для автозагрузки")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Новые треки из выбранных плейлистов скачаются при обновлении сервера."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(playlists, key = { it.offlineId }) { playlist ->
                        SettingsSwitch(playlist.name, "", playlist.offlineId in state.autoDownloadPlaylists) {
                            if (it && state.offlineFolder == null) show = false
                            model.setAutoDownloadPlaylist(playlist.offlineId, it)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { show = false }) { Text(tr("Готово")) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadLocationRow(
    source: String,
    hint: String,
    folder: String?,
    enabled: Boolean,
    supportingText: String? = null,
    change: (Path?) -> Unit,
) {
    val tooltip = rememberTooltipState()
    val scope = rememberCoroutineScope()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.weight(1f).clip(SoftCorner).clickable(enabled = enabled, onClickLabel = tr("Выбрать папку")) {
                choosePath(tr("Папка загрузок"), JFileChooser.DIRECTORIES_ONLY)?.let(change)
            }.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            PixelIcon(Glyph.Folder, null, Modifier.size(22.dp), MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(source, style = MaterialTheme.typography.titleSmall)
                    DownloadTooltip(hint, tooltip) {
                        IconButton(onClick = { scope.launch { tooltip.show() } }, modifier = Modifier.size(24.dp)) {
                            PixelIcon(Glyph.Info, hint, Modifier.size(16.dp), MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Text(folder ?: tr("Выбрать папку"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (supportingText != null) {
                    Text(
                        supportingText, Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            PixelIcon(Glyph.Forward, null, Modifier.size(18.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (folder != null) ToolIcon(Glyph.Close, tr("Сбросить папку загрузок"), enabled = enabled) { change(null) }
    }
}

private enum class DownloadView(val icon: Glyph) {
    Tracks(Glyph.Music), Playlists(Glyph.Playlist), Queue(Glyph.Queue);

    val title get() = when (this) {
        Tracks -> tr("Треки")
        Playlists -> tr("Плейлисты")
        Queue -> tr("Очередь")
    }
}

private enum class DownloadSort {
    Recent, Name, Size;

    val title get() = when (this) {
        Recent -> tr("Сначала новые")
        Name -> tr("Название")
        Size -> tr("Размер файла")
    }
}

private data class DownloadRow(val file: OfflineFile, val standalone: StandaloneDownload? = null)

@Composable
private fun rememberDownloadFiles(state: PlayerState): List<DownloadRow> =
    remember(state.offlineFiles, state.standaloneDownloads) {
        (state.offlineFiles.map { DownloadRow(it) } + state.standaloneDownloads.map { DownloadRow(it.file, it) })
            .distinctBy { it.file.track.path }
    }

private data class ActiveServiceDownload(
    val service: DownloadService,
    val title: String,
    val progress: Float?,
    val cancel: () -> Unit,
)

@Composable
private fun serviceTransfers(model: PlayerModel): List<ActiveServiceDownload> {
    val soulseek by model.soulseekDownload.collectAsState()
    val jioSaavn by model.jioSaavnDownload.collectAsState()
    val vk by model.vkDownload.collectAsState()
    return listOfNotNull(
        soulseek?.let { transfer ->
            val fraction = transfer.received?.takeIf { transfer.match.size > 0 }?.let {
                (it.toDouble() / transfer.match.size).toFloat().coerceIn(0f, 1f)
            }
            ActiveServiceDownload(DownloadService.Soulseek, transfer.match.filename, fraction, model::cancelSoulseekDownload)
        },
        jioSaavn?.let { ActiveServiceDownload(DownloadService.JioSaavn, it.match.track.displayTitle(), it.progress, model::cancelJioSaavnDownload) },
        vk?.let { ActiveServiceDownload(DownloadService.VkMusic, it.track.title, it.progress, model::cancelVkDownload) },
    )
}

@Composable
internal fun OfflineDownloadsPage(
    state: PlayerState,
    model: PlayerModel,
    openPlaylist: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(model) { model.refreshStandaloneDownloads() }
    val allFiles = rememberDownloadFiles(state)
    val serviceTransfers = serviceTransfers(model)
    val hasTransfers = state.offlineTransfers.isNotEmpty() || serviceTransfers.isNotEmpty()
    var query by rememberSaveable { mutableStateOf("") }
    var view by rememberSaveable { mutableStateOf(if (hasTransfers) DownloadView.Queue else DownloadView.Tracks) }
    var sort by rememberSaveable { mutableStateOf(DownloadSort.Recent) }
    var sortMenu by remember { mutableStateOf(false) }
    var clearAll by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<DownloadRow?>(null) }
    val colors = MaterialTheme.colorScheme
    val matcher = remember(query) { LibraryQuery(query) }
    val files = remember(allFiles, matcher, sort) {
        val matched = allFiles.filter { matcher.matches(it.file.track) }
        when (sort) {
            DownloadSort.Recent -> matched.sortedByDescending { it.file.modifiedAt }
            DownloadSort.Name -> matched.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.file.track.displayTitle() })
            DownloadSort.Size -> matched.sortedByDescending { it.file.bytes }
        }
    }
    val tracks = remember(files) { files.map { it.file.track } }
    val playlists = remember(state.offlinePlaylists, matcher) {
        state.offlinePlaylists.filter { matcher.matches(it.name) }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }
    val list = rememberLazyListState()
    val updateQuery: (String) -> Unit = {
        if (query != it) {
            query = it
            list.requestScrollToItem(0)
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("{0} треков · {1}", allFiles.size, downloadSize(allFiles.sumOf { it.file.bytes })),
                Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = colors.onSurfaceVariant)
            if (state.offlineFiles.isNotEmpty() || state.offlinePlaylists.isNotEmpty() || state.offlineTransfers.isNotEmpty()) {
                TextButton(onClick = { clearAll = true }) { Text(tr("Очистить загрузки сервера"), color = colors.error) }
            }
        }
        ConnectedChoices(DownloadView.entries.map { Choice(it.title, it.icon) }, view.ordinal) {
            view = DownloadView.entries[it]
            list.requestScrollToItem(0)
        }
        if (view != DownloadView.Queue) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                MusicSearchField(query, updateQuery, tr("Поиск по скачанному"), Modifier.weight(1f))
                if (view == DownloadView.Tracks) Box {
                    FilledTonalButton(onClick = { sortMenu = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(sort.title, style = MaterialTheme.typography.titleSmall)
                    }
                    PlayerMenu(sortMenu, { sortMenu = false }) {
                        DownloadSort.entries.forEach { option ->
                            PlayerMenuItem(text = { Text(option.title) }, chosen = option == sort, onClick = {
                                sortMenu = false
                                if (sort != option) {
                                    sort = option
                                    list.requestScrollToItem(0)
                                }
                            })
                        }
                    }
                }
            }
        } else if (state.offlineTransfers.any { it.retryable }) {
            TextButton(onClick = model::retryFailedDownloads) {
                Text(tr("Повторить неудавшиеся"))
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().then(searchArrival(view, LocalPixelMotion.current)), state = list,
            verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (view == DownloadView.Queue) items(serviceTransfers, key = { "service:${it.service}" }) { entry ->
                Surface(shape = SoftCorner, color = colors.surfaceContainerLow) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(entry.service.label, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            val progress = entry.progress
                            if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())
                        }
                        ToolIcon(Glyph.Close, tr("Отменить загрузку"), onClick = entry.cancel)
                    }
                }
            }
            if (view == DownloadView.Queue) items(state.offlineTransfers, key = { "transfer:${it.key}" }) { entry ->
                Surface(shape = SoftCorner, color = colors.surfaceContainerLow) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val detail = when {
                                entry.failure != null -> entry.failure
                                state.offlineFolder == null -> tr("Сначала выбери папку загрузок.")
                                entry.waiting -> tr("Ожидает подключения")
                                entry.active && entry.total > 0 -> tr("{0} из {1}", downloadSize(entry.received), downloadSize(entry.total))
                                entry.active -> tr("Скачивается")
                                else -> tr("В очереди")
                            }
                            Text(detail, style = MaterialTheme.typography.bodyMedium,
                                color = if (entry.failure != null) colors.error else colors.onSurfaceVariant)
                            if (entry.active && entry.total > 0) {
                                LinearProgressIndicator({ (entry.received.toDouble() / entry.total).toFloat().coerceIn(0f, 1f) },
                                    Modifier.fillMaxWidth())
                            } else if (entry.active) LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        if (entry.retryable) TextButton(onClick = {
                            model.retryOfflineDownload(entry.key)
                        }) {
                            Text(tr("Повторить"))
                        }
                        ToolIcon(Glyph.Close, tr("Отменить загрузку")) { model.cancelOfflineDownload(entry.key) }
                    }
                }
            }
            if (view == DownloadView.Playlists) items(playlists, key = { "playlist:${it.id}" }) { playlist ->
                Row(
                    Modifier.fillMaxWidth().background(colors.surfaceContainerLow, SoftCorner)
                        .interactiveCard(SoftCorner, playlist.name) { openPlaylist(playlist.id) }.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    val first = playlist.tracks.firstOrNull()
                    val artwork = rememberArtwork(model, first)
                    if (artwork != null) Cover(artwork, Modifier.size(56.dp), RoundedCornerShape(16.dp))
                    else Box(Modifier.size(56.dp).clip(CircleShape).background(colors.secondaryContainer), Alignment.Center) {
                        PixelIcon(Glyph.Playlist, null, Modifier.size(26.dp), colors.onSecondaryContainer)
                    }
                    Text(playlist.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(tr("{0} из {1}", playlist.tracks.size, playlist.total), style = MaterialTheme.typography.labelLarge)
                    PixelIcon(Glyph.Forward, null, Modifier.size(22.dp))
                }
            }
            if (view == DownloadView.Tracks) items(files, key = { it.file.track.path }) { row ->
                val file = row.file
                val track = file.track
                val source = remember { MutableInteractionSource() }
                val current = state.current?.path == track.path
                val highlight = playbackHighlight(current)
                Row(
                    Modifier.fillMaxWidth().trackSurface(current, colors.surfaceContainerLow, 24.dp, highlight)
                        .tonalStateLayer(source)
                        .clickable(interactionSource = source, indication = null, role = Role.Button,
                            onClickLabel = tr("Играть {0}", track.displayTitle())) { model.play(track, tracks) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(rememberArtwork(model, track), Modifier.size(56.dp), RoundedCornerShape(16.dp + 12.dp * highlight), track)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(track.displayTitle(), style = MaterialTheme.typography.titleMedium, fontSize = 18.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val detail = row.standalone?.let {
                            (listOf(track.artist) + it.services.map(DownloadService::label)).filter(String::isNotBlank).joinToString(" · ")
                        } ?: track.displayArtist()
                        Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PixelIcon(Glyph.Download, tr("Скачано"), Modifier.size(18.dp), colors.primary)
                        Text(downloadSize(file.bytes), style = MaterialTheme.typography.labelLarge)
                    }
                    FilledTonalIconButton(onClick = { remove = row }, modifier = Modifier.size(44.dp)) {
                        PixelIcon(Glyph.Close, tr("Удалить загрузку"), Modifier.size(22.dp))
                    }
                }
            }
            val empty = when (view) {
                DownloadView.Tracks -> files.isEmpty()
                DownloadView.Playlists -> playlists.isEmpty()
                DownloadView.Queue -> !hasTransfers
            }
            if (empty) item {
                val label = when {
                    view == DownloadView.Queue -> tr("Очередь пуста")
                    query.isNotBlank() -> tr("Ничего не найдено")
                    view == DownloadView.Tracks -> tr("Скачанных треков пока нет")
                    else -> tr("Скачанных плейлистов пока нет")
                }
                Hint(label, "", view.icon, Modifier.fillMaxWidth().padding(top = 24.dp))
            }
        }
    }
    if (clearAll) {
        AlertDialog(
            onDismissRequest = { clearAll = false },
            title = {
                pixelplayer.desktop.ui.MenuPresence()
                 Text(tr("Очистить загрузки сервера")) },
            text = { Text(state.offlineFolder?.let {
                tr("Файлы ToneShelf будут удалены из выбранной папки «{0}». Очередь загрузок остановится.", it)
            } ?: tr("Выбери папку музыкального сервера в разделе «Папки загрузок».")) },
            confirmButton = { TextButton(onClick = { clearAll = false; model.clearOfflineDownloads() }) {
                Text(tr("Удалить"), color = colors.error)
            } },
            dismissButton = { TextButton(onClick = { clearAll = false }) { Text(tr("Отмена")) } },
        )
    }
    remove?.let { row ->
        RemoveDownloadDialog(row.file.track.displayTitle(), dismiss = { remove = null }) {
            val standalone = row.standalone
            if (standalone == null) model.removeOfflineTrack(row.file.track) else model.removeStandaloneDownload(standalone)
        }
    }
}

@Composable
internal fun RemoveDownloadDialog(title: String, dismiss: () -> Unit, remove: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = {
            pixelplayer.desktop.ui.MenuPresence()
             Text(tr("Удалить загрузку")) },
        text = { Text(tr("Удалить скачанный файл «{0}»?", title)) },
        confirmButton = { TextButton(onClick = { dismiss(); remove() }) { Text(tr("Удалить")) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(tr("Отмена")) } },
    )
}

internal fun downloadSize(bytes: Long): String {
    val gib = 1024.0 * 1024 * 1024
    val formatter = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
    return if (bytes >= gib) tr("{0} ГиБ", formatter.format(bytes / gib))
    else tr("{0} МиБ", formatter.format(bytes / (1024.0 * 1024)))
}
