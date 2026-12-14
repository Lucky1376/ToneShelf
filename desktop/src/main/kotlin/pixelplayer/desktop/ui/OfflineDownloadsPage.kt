package pixelplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.LibraryQuery
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.displayArtist
import pixelplayer.desktop.library.displayTitle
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
    val colors = MaterialTheme.colorScheme
    val soulseek by model.soulseekDownload.collectAsState()
    val jioSaavn by model.jioSaavnDownload.collectAsState()
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Surface(
                onClick = openManager, modifier = Modifier.fillMaxWidth(),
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
                        Text(tr("{0} треков · {1}", state.offlineFiles.size, downloadSize(state.offlineFiles.sumOf { it.bytes })),
                            style = MaterialTheme.typography.bodyMedium)
                        if (state.offlineTransfers.isNotEmpty()) {
                            Text(tr("В очереди · {0}", state.offlineTransfers.size), style = MaterialTheme.typography.labelMedium)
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
        title = { Text(tr("Плейлисты для автозагрузки")) },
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
private fun DownloadLocationRow(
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

@Composable
internal fun OfflineDownloadsPage(
    state: PlayerState,
    model: PlayerModel,
    openPlaylist: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var view by rememberSaveable { mutableStateOf(if (state.offlineTransfers.isEmpty()) DownloadView.Tracks else DownloadView.Queue) }
    var sort by rememberSaveable { mutableStateOf(DownloadSort.Recent) }
    var sortMenu by remember { mutableStateOf(false) }
    var clearAll by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<Track?>(null) }
    val colors = MaterialTheme.colorScheme
    val matcher = remember(query) { LibraryQuery(query) }
    val files = remember(state.offlineFiles, matcher, sort) {
        val matched = state.offlineFiles.filter { matcher.matches(it.track) }
        when (sort) {
            DownloadSort.Recent -> matched.sortedByDescending { it.modifiedAt }
            DownloadSort.Name -> matched.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.track.displayTitle() })
            DownloadSort.Size -> matched.sortedByDescending { it.bytes }
        }
    }
    val tracks = remember(files) { files.map { it.track } }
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
            Text(tr("{0} треков · {1}", state.offlineFiles.size, downloadSize(state.offlineFiles.sumOf { it.bytes })),
                Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (state.offlineFiles.isNotEmpty() || state.offlinePlaylists.isNotEmpty() || state.offlineTransfers.isNotEmpty()) {
                TextButton(onClick = { clearAll = true }) { Text(tr("Очистить загрузки"), color = colors.error) }
            }
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            DownloadView.entries.forEachIndexed { index, option ->
                SegmentedButton(selected = view == option, onClick = {
                    if (view != option) {
                        view = option
                        list.requestScrollToItem(0)
                    }
                },
                    shape = SegmentedButtonDefaults.itemShape(index, DownloadView.entries.size),
                    icon = { PixelIcon(option.icon, null, Modifier.size(16.dp)) },
                ) { Text(option.title, maxLines = 1) }
            }
        }
        if (view != DownloadView.Queue) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query, onValueChange = updateQuery, singleLine = true,
                    placeholder = { Text(tr("Поиск по скачанному"), maxLines = 1) },
                    leadingIcon = { PixelIcon(Glyph.Search, null) },
                    trailingIcon = if (query.isBlank()) null else ({ ToolIcon(Glyph.Close, tr("Очистить поиск")) { updateQuery("") } }),
                    modifier = Modifier.weight(1f), shape = CircleShape,
                )
                if (view == DownloadView.Tracks) Box {
                    FilledTonalButton(onClick = { sortMenu = true }) { Text(sort.title, maxLines = 1) }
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
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list,
            verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            if (view == DownloadView.Queue) items(state.offlineTransfers, key = { "transfer:${it.key}" }) { entry ->
                Surface(shape = SoftCorner, color = colors.surfaceContainerLow) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(entry.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val detail = when {
                                entry.failure != null -> entry.failure
                                state.offlineFolder == null -> tr("Сначала выбери папку загрузок.")
                                entry.waiting -> tr("Ожидает подключения")
                                entry.active && entry.total > 0 -> tr("{0} из {1}", downloadSize(entry.received), downloadSize(entry.total))
                                entry.active -> tr("Скачивается")
                                else -> tr("В очереди")
                            }
                            Text(detail, style = MaterialTheme.typography.bodySmall,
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
                Surface(
                    Modifier.fillMaxWidth().clip(SoftCorner).clickable(onClick = { openPlaylist(playlist.id) }),
                    shape = SoftCorner, color = colors.surfaceContainerLow,
                ) {
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        PixelIcon(Glyph.Playlist, null, Modifier.size(20.dp))
                        Text(playlist.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(tr("{0} из {1}", playlist.tracks.size, playlist.total), style = MaterialTheme.typography.labelMedium)
                        PixelIcon(Glyph.Forward, null, Modifier.size(16.dp))
                    }
                }
            }
            if (view == DownloadView.Tracks) items(files, key = { it.track.path }) { file ->
                val track = file.track
                Surface(shape = SoftCorner, color = colors.surfaceContainerLow) {
                    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f).clip(SoftCorner).clickable { model.play(track, tracks) },
                            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Cover(rememberArtwork(model, track), Modifier.size(36.dp), track = track)
                            Column(Modifier.weight(1f)) {
                                Text(track.displayTitle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.displayArtist(), style = MaterialTheme.typography.labelMedium,
                                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TrackDownloadBadge(track)
                        }
                        Text(downloadSize(file.bytes), style = MaterialTheme.typography.labelSmall)
                        ToolIcon(Glyph.Close, tr("Удалить загрузку")) { remove = track }
                    }
                }
            }
            val empty = when (view) {
                DownloadView.Tracks -> files.isEmpty()
                DownloadView.Playlists -> playlists.isEmpty()
                DownloadView.Queue -> state.offlineTransfers.isEmpty()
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
            title = { Text(tr("Очистить загрузки")) },
            text = { Text(state.offlineFolder?.let {
                tr("Файлы ToneShelf будут удалены из выбранной папки «{0}». Очередь загрузок остановится.", it)
            } ?: tr("Выбери папку музыкального сервера в разделе «Папки загрузок».")) },
            confirmButton = { TextButton(onClick = { clearAll = false; model.clearOfflineDownloads() }) {
                Text(tr("Удалить"), color = colors.error)
            } },
            dismissButton = { TextButton(onClick = { clearAll = false }) { Text(tr("Отмена")) } },
        )
    }
    remove?.let { track ->
        AlertDialog(
            onDismissRequest = { remove = null },
            title = { Text(tr("Удалить загрузку")) },
            text = { Text(tr("Удалить скачанный файл «{0}»?", track.displayTitle())) },
            confirmButton = { TextButton(onClick = { remove = null; model.removeOfflineTrack(track) }) { Text(tr("Удалить")) } },
            dismissButton = { TextButton(onClick = { remove = null }) { Text(tr("Отмена")) } },
        )
    }
}

internal fun downloadSize(bytes: Long): String {
    val gib = 1024.0 * 1024 * 1024
    val formatter = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
    return if (bytes >= gib) tr("{0} ГиБ", formatter.format(bytes / gib))
    else tr("{0} МиБ", formatter.format(bytes / (1024.0 * 1024)))
}
