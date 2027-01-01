package pixelplayer.desktop.ui

import pixelplayer.desktop.i18n.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.library.LrcTimingRow
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.editLrcTime
import pixelplayer.desktop.library.editableLrcRows
import pixelplayer.desktop.library.formatLrcEditorTime
import pixelplayer.desktop.library.parseLrcEditorTime
import pixelplayer.desktop.library.parseLyrics

@Composable
internal fun LyricsTimingDialog(model: PlayerModel, track: Track, onDismiss: () -> Unit) = key(track.path) {
    val base = remember { model.state.value.lyricsText }
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(base) }
    val rows = remember(draft) { editableLrcRows(draft) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var time by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val line = selected?.let(rows::getOrNull)
    val inputMs = parseLrcEditorTime(time)

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            pixelplayer.desktop.ui.MenuPresence()
             Text(tr("Синхронизация текста")) },
        text = {
            Column(
                Modifier.heightIn(max = 490.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LyricsTimingPreview(model, track, draft)
                if (rows.isEmpty()) {
                    Text(
                        tr("Для изменения отдельных строк нужен текст LRC с временными метками."),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(tr("Время отдельных строк"), style = MaterialTheme.typography.titleSmall)
                    EditableLrcRows(rows, selected, !saving) { index ->
                        selected = index
                        time = formatLrcEditorTime(rows[index].timeMs)
                    }
                    if (line != null) {
                        OutlinedTextField(
                            value = time,
                            onValueChange = { time = it.take(15) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(tr("Время строки")) },
                            supportingText = { Text(tr("Минуты, секунды и миллисекунды — 01:23.450")) },
                            singleLine = true,
                            isError = time.isNotBlank() && inputMs == null,
                            enabled = !saving,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                enabled = !saving && model.state.value.current?.path == track.path,
                                onClick = {
                                    val playback = model.state.value
                                    time = formatLrcEditorTime((playback.audio.positionMs - playback.lyricsOffsetMs).coerceAtLeast(0))
                                },
                            ) { Text(tr("Взять время плеера")) }
                            TextButton(
                                enabled = !saving && inputMs != null,
                                onClick = {
                                    val mark = inputMs ?: return@TextButton
                                    val edited = editLrcTime(draft, line, mark)
                                    draft = edited
                                    val after = editableLrcRows(edited)
                                    selected = after.indices.filter { after[it].text == line.text }
                                        .minByOrNull { kotlin.math.abs(after[it].timeMs - mark) }
                                    selected?.let { time = formatLrcEditorTime(after[it].timeMs) }
                                },
                            ) { Text(tr("Применить к строке")) }
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = draft != base && !saving, onClick = {
                saving = true
                error = null
                scope.launch {
                    try {
                        model.storeSearchedLyrics(track, draft, embed = false)
                        onDismiss()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e.message ?: tr("Не удалось сохранить тайминги.")
                    } finally {
                        saving = false
                    }
                }
            }) { Text(tr("Сохранить тайминги")) }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text(tr("Закрыть")) } },
    )
}

@Composable
private fun LyricsTimingPreview(model: PlayerModel, track: Track, lyrics: String) {
    val state by model.state.collectAsState()
    val timed = remember(lyrics) { parseLyrics(lyrics).filter { it.timeMs != null } }
    if (timed.isEmpty()) return
    val current = state.current?.path == track.path
    val time = if (current) state.audio.positionMs else 0
    val offset = if (current) state.lyricsOffsetMs else 0
    val normalized = time - offset
    val activeIndex = timed.binarySearchBy(normalized) { it.timeMs ?: 0L }.let { match ->
        if (match >= 0) match else -match - 2
    }
    val now = timed.getOrNull(activeIndex)
    val next = timed.getOrNull(activeIndex + 1)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(formatLrcEditorTime(time), Modifier.weight(1f), fontFamily = FontFamily.Monospace)
                TextButton(enabled = current, onClick = model::togglePlayback) {
                    Text(if (current && state.audio.playing) tr("Пауза") else tr("Играть"))
                }
            }
            Text(
                now?.text?.takeIf(String::isNotBlank) ?: "…",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            next?.let {
                Text(it.text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    Text(tr("Сдвиг для этого трека"), style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = current, onClick = { model.setLyricsOffset(track, offset - 500) }) { Text("−500") }
        TextButton(enabled = current, onClick = { model.setLyricsOffset(track, offset - 100) }) { Text("−100") }
        val offsetLabel = if (offset > 0) tr("+{0} мс", offset) else tr("{0} мс", offset)
        Text(offsetLabel, Modifier.weight(1f), fontFamily = FontFamily.Monospace, maxLines = 1)
        TextButton(enabled = current, onClick = { model.setLyricsOffset(track, offset + 100) }) { Text("+100") }
        TextButton(enabled = current, onClick = { model.setLyricsOffset(track, offset + 500) }) { Text("+500") }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Положительный сдвиг показывает строки позже."), style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        TextButton(enabled = current && offset != 0L, onClick = { model.setLyricsOffset(track, 0) }) { Text(tr("Сбросить")) }
    }
}

@Composable
private fun EditableLrcRows(rows: List<LrcTimingRow>, selected: Int?, enabled: Boolean, choose: (Int) -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 148.dp)) {
            itemsIndexed(rows) { index, row ->
                Surface(
                    color = if (index == selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth().selectable(index == selected, enabled = enabled, role = Role.RadioButton) { choose(index) },
                ) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(formatLrcEditorTime(row.timeMs), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        Text(row.text.ifBlank { tr("Пауза") }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
