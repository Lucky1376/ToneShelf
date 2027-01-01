package pixelplayer.desktop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.toneshelf.library.MusicTerms
import pixelplayer.desktop.i18n.tr

@Composable
internal fun HiddenTracksDialog(hidden: Map<String, String>, dismiss: () -> Unit, restore: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val matches = remember(hidden, query) {
        val terms = MusicTerms(query)
        val rows = hidden.entries.toList()
        if (!terms.active) rows.sortedBy { it.value.lowercase() } else terms.ranked(rows, name = { it.value }, fields = { it.key })
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { MenuPresence(); Text(tr("Скрытые треки")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MusicSearchField(query, { query = it }, tr("Поиск по скрытым трекам"), Modifier.fillMaxWidth())
                if (matches.isEmpty()) Text(tr("Треки не найдены"))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 365.dp)) {
                    items(matches, key = { it.key }) { (path, label) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(path, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton({ restore(path) }) { Text(tr("Вернуть")) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(dismiss) { Text(tr("Готово")) } }
    )
}
