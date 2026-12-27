package pixelplayer.desktop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.*

private fun CollectionIssue.title() = when (this) {
    CollectionIssue.Copies -> tr("Дубликаты")
    CollectionIssue.Artwork -> tr("Без обложки")
    CollectionIssue.Tags -> tr("Теги")
    CollectionIssue.Missing -> tr("Недоступные файлы")
}

@Composable
internal fun CheckLibraryPage(state: PlayerState, model: PlayerModel, edit: (Track) -> Unit) {
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var issues by remember { mutableStateOf<Map<CollectionIssue, List<Finding>>?>(null) }
    var selected by remember { mutableStateOf(CollectionIssue.Copies) }
    var position by remember { mutableStateOf(0 to 0) }
    var failed by remember { mutableStateOf(false) }
    fun scan() {
        position = 0 to 0
        failed = false
        issues = null
        job = scope.launch {
            try {
                val list = model.inspectCollection(state) { index, count -> position = index to count }
                issues = list.groupBy { it.kind }
                selected = list.firstOrNull()?.kind ?: CollectionIssue.Copies
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { job = null }
        }
    }
    val report = issues
    val hint = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
    Column(Modifier.fillMaxSize().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            job != null -> {
                Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(tr("Проверка файлов"), style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(15.dp))
                    if (position.second > 0) {
                        LinearProgressIndicator({ position.first.toFloat() / position.second }, Modifier.fillMaxWidth())
                        Text(tr("{0} из {1}", position.first, position.second))
                    } else LinearProgressIndicator()
                    TextButton({ job?.cancel() }) { Text(tr("Отмена")) }
                }
            }
            failed -> Hint(tr("Не удалось проверить файлы"), tr("Проверь доступ к папкам с музыкой."), Glyph.Folder, hint) {
                Button(::scan) { Text(tr("Повторить")) }
            }
            report == null -> Hint(tr("Проверка медиатеки"), tr("Найди дубликаты, пропавшие файлы, недостающие обложки и ошибки в тегах. Проверка не меняет файлы."),
                Glyph.Library, hint) {
                Button(::scan) { PixelIcon(Glyph.Check, null); Spacer(Modifier.width(6.dp)); Text(tr("Проверить файлы")) }
            }
            position.second == 0 -> Hint(tr("Нет локальных файлов"), tr("Добавь папку с музыкой."), Glyph.Folder, hint) {
                TextButton(::scan) { Text(tr("Повторить")) }
            }
            report.isEmpty() -> Hint(tr("Проблем не найдено"), tr("Проверено файлов · {0}", position.first), Glyph.Check, hint) {
                TextButton(::scan) { Text(tr("Проверить снова")) }
            }
            else -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Проверено файлов · {0}", position.first), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Pill(tr("Проверить снова"), false, Glyph.Refresh, compact = true, onClick = ::scan)
                }
                ConnectedChoices(CollectionIssue.entries.map { Choice(it.title(), count = report[it].orEmpty().size) },
                    selected.ordinal) { selected = CollectionIssue.entries[it] }
                val rows = report[selected].orEmpty()
                if (rows.isEmpty()) Hint(tr("Проблем не найдено"), selected.title(), Glyph.Check, hint)
                else key(selected) {
                    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(rows, key = { it.track.path }) { issue ->
                            FindingRow(issue, model, edit)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FindingRow(issue: Finding, model: PlayerModel, edit: (Track) -> Unit) {
    val track = issue.track
    val available = issue.kind != CollectionIssue.Missing
    val c = MaterialTheme.colorScheme
    val detail = when (issue.kind) {
        CollectionIssue.Copies -> if (issue.exact) tr("Файлы совпадают") else tr("Похожи по тегам и длительности")
        CollectionIssue.Tags -> issue.fields.joinToString(" · ") { tr(it) }
        else -> issue.kind.title()
    }
    Surface(shape = RoundedCornerShape(22.dp), color = c.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Cover(if (available && issue.kind != CollectionIssue.Artwork) rememberArtwork(model, track) else null,
                Modifier.size(56.dp), RoundedCornerShape(16.dp), track)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(track.displayTitle(), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(detail, style = MaterialTheme.typography.labelLarge, color = c.primary)
                SelectionContainer {
                    Text(listOfNotNull(track.path, issue.other?.path).joinToString("\n"), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (available) {
                FilledTonalIconButton({ model.play(track, listOf(track)) }) { PixelIcon(Glyph.Play, tr("Играть")) }
                ToolIcon(Glyph.Edit, tr("Изменить")) { edit(track) }
            }
        }
    }
}
