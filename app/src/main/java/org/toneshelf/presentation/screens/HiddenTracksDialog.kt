package org.toneshelf.presentation.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import org.toneshelf.R
import org.toneshelf.data.database.HiddenTrack
import org.toneshelf.library.MusicTerms

@Composable
internal fun HiddenTracksDialog(tracks: List<HiddenTrack>, dismiss: () -> Unit, restore: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val matches = remember(tracks, query) {
        val terms = MusicTerms(query)
        if (!terms.active) tracks else terms.ranked(tracks, name = HiddenTrack::label, fields = HiddenTrack::path)
    }
    AlertDialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 12.dp).widthIn(max = 560.dp).fillMaxWidth(),
        title = { Text(stringResource(R.string.shelf_hidden)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.shelf_hidden_search)) })
                if (matches.isEmpty()) Text(stringResource(R.string.shelf_hidden_empty))
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                    items(matches, key = HiddenTrack::path) { track ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 4.dp)) {
                                Text(track.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(track.path, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(onClick = { restore(track.path) }) { Text(stringResource(R.string.shelf_restore), maxLines = 1) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(android.R.string.ok)) } }
    )
}
