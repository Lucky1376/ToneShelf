package pixelplayer.desktop.ui

import pixelplayer.desktop.i18n.tr

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.PlayerModel

@Composable
internal fun AudioOutputPicker(model: PlayerModel, compact: Boolean = false) {
    val outputs by model.audioOutputs.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    val requested = outputs.devices.firstOrNull { it.id == outputs.preferredId }
    val defaultDevice = outputs.devices.firstOrNull { it.id == outputs.defaultId }
    val defaultLabel = tr("Системное устройство")
    val fallback = outputs.preferredId != null &&
        (requested == null || outputs.activeId?.let { it != requested.id } == true)
    val name = requested?.name ?: defaultLabel
    Column {
        Box {
            if (compact) {
                ToolIcon(Glyph.Volume, tr("Устройство вывода"), Modifier.size(34.dp)) { expanded = true }
            } else {
                FilledTonalButton(onClick = { expanded = true }) {
                    PixelIcon(Glyph.Volume, null, Modifier.size(19.dp))
                    Text(name, Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            DropdownMenu(expanded, { expanded = false }, modifier = Modifier.widthIn(max = 360.dp)) {
                fun choose(id: String?) {
                    model.setAudioOutput(id)
                    expanded = false
                }
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(defaultLabel)
                            if (defaultDevice != null) Text(defaultDevice.name, style = MaterialTheme.typography.bodySmall)
                        }
                    },
                    onClick = { choose(null) }, modifier = Modifier.semantics { selected = outputs.preferredId == null },
                    trailingIcon = if (outputs.preferredId == null) ({ Text("✓") }) else null,
                )
                outputs.devices.forEach { device ->
                    val chosen = device.id == outputs.preferredId
                    DropdownMenuItem(
                        text = { Text(device.name) }, onClick = { choose(device.id) },
                        modifier = Modifier.semantics { selected = chosen },
                        trailingIcon = if (chosen) ({ Text("✓") }) else null,
                    )
                }
                if (compact && fallback) {
                    Text(tr("Выбранный выход недоступен. Используется системное устройство."),
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (!compact && fallback) {
            Text(tr("Выбранный выход недоступен. Используется системное устройство."),
                Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
