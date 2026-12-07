package pixelplayer.desktop.ui

import pixelplayer.desktop.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.online.LyricsSearchResult

@Composable
internal fun LyricsSearchDialog(model: PlayerModel, track: Track, onDismiss: () -> Unit) = key(track.path) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(track.title) }
    var artist by remember { mutableStateOf(track.artist) }
    var results by remember { mutableStateOf<List<LyricsSearchResult>?>(null) }
    var selected by remember { mutableStateOf<LyricsSearchResult?>(null) }
    var synced by remember { mutableStateOf(false) }
    var embed by remember { mutableStateOf(false) }
    var canEmbed by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val text = if (synced) selected?.synced else selected?.plain

    LaunchedEffect(model, track.path) { canEmbed = model.canEmbedLyrics(track) }

    fun select(result: LyricsSearchResult) {
        selected = result
        synced = result.synced != null
    }

    fun search() {
        if (title.isBlank() || searching || saving) return
        searching = true
        error = null
        selected = null
        results = null
        scope.launch {
            try {
                results = model.searchLyrics(title, artist)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: tr("Не удалось выполнить поиск.")
            } finally {
                searching = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(tr("Поиск текста в LRCLIB")) },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().onPreviewKeyEvent { event ->
                        if (event.key == Key.Enter && event.type == KeyEventType.KeyDown) {
                            search()
                            true
                        } else false
                    },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        modifier = Modifier.weight(1f),
                        label = { Text(tr("Название")) },
                        singleLine = true,
                        enabled = !searching && !saving,
                        shape = RoundedCornerShape(18.dp),
                    )
                    OutlinedTextField(
                        value = artist,
                        onValueChange = { artist = it },
                        modifier = Modifier.weight(1f),
                        label = { Text(tr("Исполнитель")) },
                        singleLine = true,
                        enabled = !searching && !saving,
                        shape = RoundedCornerShape(18.dp),
                    )
                }
                OutlinedButton(onClick = ::search, enabled = title.isNotBlank() && !searching && !saving) {
                    Text(tr("Найти"))
                }
                if (searching || saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                results?.let { matches ->
                    if (matches.isEmpty()) {
                        Text(tr("Совпадений нет. Попробуй изменить название или исполнителя."))
                    } else {
                        Text(tr("Совпадения · {0}", matches.size), style = MaterialTheme.typography.labelLarge)
                        LyricsMatches(matches, selected, !saving, ::select)
                    }
                }
                selected?.let { result ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = synced,
                            enabled = result.synced != null && !saving,
                            onClick = { synced = true },
                            label = { Text(tr("Синхронный")) },
                            shape = CircleShape,
                        )
                        FilterChip(
                            selected = !synced && result.plain != null,
                            enabled = result.plain != null && !saving,
                            onClick = { synced = false },
                            label = { Text(tr("Обычный")) },
                            shape = CircleShape,
                        )
                    }
                    key(result.id, synced) {
                        val preview = text ?: if (result.instrumental) tr("Инструментальная композиция") else tr("Текст недоступен")
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ) {
                            SelectionContainer {
                                Text(
                                    preview,
                                    Modifier.fillMaxWidth().heightIn(max = 132.dp).verticalScroll(rememberScrollState()).padding(12.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                    if (text != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !embed,
                                onClick = { embed = false },
                                enabled = !saving,
                                label = { Text(tr("В плеере")) },
                                shape = CircleShape,
                            )
                            FilterChip(
                                selected = embed,
                                onClick = { embed = true },
                                enabled = !saving && canEmbed,
                                label = { Text(tr("В аудиофайле")) },
                                shape = CircleShape,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = text != null && !searching && !saving, onClick = {
                val chosen = text ?: return@Button
                saving = true
                error = null
                scope.launch {
                    try {
                        model.storeSearchedLyrics(track, chosen, embed)
                        onDismiss()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e.message ?: tr("Не удалось сохранить текст.")
                    } finally {
                        saving = false
                    }
                }
            }) { Text(tr("Сохранить")) }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text(tr("Отмена")) } },
    )
}

@Composable
private fun LyricsMatches(
    results: List<LyricsSearchResult>,
    selected: LyricsSearchResult?,
    enabled: Boolean,
    select: (LyricsSearchResult) -> Unit,
) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 160.dp)) {
            items(results, key = { it.id }) { result ->
                val details = listOfNotNull(
                    result.artist.takeIf(String::isNotBlank),
                    result.album.takeIf(String::isNotBlank),
                    result.durationMs?.let {
                        val seconds = it / 1000
                        "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
                    },
                    when {
                        result.synced != null -> tr("Синхронный")
                        result.plain != null -> tr("Обычный")
                        result.instrumental -> tr("Инструментал")
                        else -> null
                    },
                ).joinToString(" · ")
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .selectable(selected?.id == result.id, enabled = enabled, role = Role.RadioButton) { select(result) }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected?.id == result.id, enabled = enabled, onClick = null)
                    Column {
                        Text(result.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (details.isNotBlank()) {
                            Text(
                                details,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
