package pixelplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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

internal val LocalDownloadedPaths = compositionLocalOf<Set<String>> { emptySet() }

@Composable
internal fun TrackDownloadBadge(track: Track?) {
    if (track?.path !in LocalDownloadedPaths.current) return
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(19.dp).clip(CircleShape).background(colors.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        PixelIcon(Glyph.Download, tr("Скачано"), Modifier.size(12.dp), tint = colors.onSecondaryContainer)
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
    var remove by remember { mutableStateOf<Track?>(null) }
    val colors = MaterialTheme.colorScheme
    val matcher = remember(query) { LibraryQuery(query) }
    val files = state.offlineFiles.filter { matcher.matches(it.track) }
    val playlists = state.offlinePlaylists.filter { matcher.matches(it.name) }

    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(9.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Surface(shape = LargeCorner, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PixelIcon(Glyph.Download, null, Modifier.size(24.dp))
                    Column {
                        Text(tr("Скачано · {0}", state.offlineFiles.size), style = MaterialTheme.typography.titleLarge)
                        Text(tr("Занято на диске · {0}", downloadSize(state.offlineFiles.sumOf { it.bytes })),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        if (state.offlineTransfers.isNotEmpty()) item {
            Text(tr("Загрузки"), style = MaterialTheme.typography.titleMedium)
        }
        items(state.offlineTransfers, key = { "transfer:${it.key}" }) { entry ->
            Surface(shape = SoftCorner, color = colors.surfaceContainerLow) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(entry.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val detail = when {
                            entry.failure != null -> entry.failure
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
                    if (entry.failure != null) TextButton(onClick = { model.retryOfflineDownload(entry.key) }) {
                        Text(tr("Повторить"))
                    }
                    ToolIcon(Glyph.Close, tr("Отменить загрузку")) { model.cancelOfflineDownload(entry.key) }
                }
            }
        }
        item {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                label = { Text(tr("Поиск по скачанному")) }, leadingIcon = { PixelIcon(Glyph.Search, null) },
                modifier = Modifier.fillMaxWidth(), shape = SoftCorner,
            )
        }
        if (playlists.isNotEmpty()) item { Text(tr("Скачанные плейлисты"), style = MaterialTheme.typography.titleMedium) }
        items(playlists, key = { "playlist:${it.id}" }) { playlist ->
            Surface(
                Modifier.fillMaxWidth().clip(SoftCorner).clickable(onClick = { openPlaylist(playlist.id) }),
                shape = SoftCorner, color = colors.surfaceContainerLow,
            ) {
                Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    PixelIcon(Glyph.Playlist, null, Modifier.size(20.dp))
                    Text(playlist.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(tr("{0} из {1}", playlist.tracks.size, playlist.total), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        if (files.isNotEmpty()) item { Text(tr("Скачанные треки"), style = MaterialTheme.typography.titleMedium) }
        items(files, key = { it.track.path }) { file ->
            val track = file.track
            Surface(shape = SoftCorner, color = colors.surfaceContainerLow) {
                Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clip(SoftCorner).clickable { model.play(track, files.map { it.track }) },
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
        if (files.isEmpty() && playlists.isEmpty()) item {
            Text(if (query.isBlank()) tr("Скачай трек или плейлист с музыкального сервера.") else tr("Ничего не найдено"),
                color = colors.onSurfaceVariant, modifier = Modifier.padding(vertical = 12.dp))
        }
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

private fun downloadSize(bytes: Long): String {
    val gib = 1024.0 * 1024 * 1024
    val formatter = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
    return if (bytes >= gib) tr("{0} ГиБ", formatter.format(bytes / gib))
    else tr("{0} МиБ", formatter.format(bytes / (1024.0 * 1024)))
}
