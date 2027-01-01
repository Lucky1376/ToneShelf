package pixelplayer.desktop.ui

import androidx.compose.material3.HorizontalDivider
import com.sun.jna.Platform

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.audio.AudioOutputKind
import pixelplayer.desktop.audio.AudioOutputSelection
import pixelplayer.desktop.audio.ExclusiveOutputFailure
import pixelplayer.desktop.i18n.tr

@Composable
internal fun AudioOutputPicker(model: PlayerModel, tint: Color) {
    // Linux port: expose this menu and the Playback settings card according to backend capabilities.
    if (!Platform.isWindows()) return
    val outputs by model.audioOutputs.collectAsState()
    var expanded by remember { mutableStateOf(false) }
    val requested = outputs.devices.firstOrNull { it.id == outputs.preferredId }
    val defaultDevice = outputs.devices.firstOrNull { it.id == outputs.defaultId }
    val actual = outputs.devices.firstOrNull { it.id == outputs.activeId }
    val fallback = outputs.preferredId != null &&
        (requested == null || outputs.activeId?.let { it != requested.id } == true)
    val buttonDevice = actual ?: if (fallback) defaultDevice else requested ?: defaultDevice
    val buttonLabel = tr("Устройство вывода")
    val colors = MaterialTheme.colorScheme
    Box {
        ToolIcon(buttonDevice?.kind?.glyph ?: Glyph.Volume, buttonLabel, Modifier.size(36.dp), tint = tint) {
            expanded = true
        }
        PlayerMenu(expanded, { expanded = false }, Modifier.width(320.dp)) {
            Text(tr("Воспроизводить на"), Modifier.padding(horizontal = 18.dp, vertical = 7.dp),
                style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            fun choose(id: String?) {
                model.setAudioOutput(id)
                expanded = false
            }
            OutputMenuItem(
                title = tr("Системное устройство"),
                detail = defaultDevice?.name,
                icon = defaultDevice?.kind?.glyph ?: Glyph.Volume,
                selected = outputs.preferredId == null,
            ) { choose(null) }
            outputs.devices.forEach { device ->
                OutputMenuItem(
                    title = device.name, icon = device.kind.glyph, selected = device.id == outputs.preferredId,
                ) { choose(device.id) }
            }
            HorizontalDivider()
            Text(tr("Режим вывода звука"), Modifier.padding(horizontal = 18.dp, vertical = 7.dp),
                style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            OutputMenuItem(tr("Общий WASAPI"), Glyph.Volume, !outputs.exclusiveRequested) {
                model.setExclusiveAudioOutput(false)
            }
            OutputMenuItem(tr("Эксклюзивный WASAPI"), Glyph.Headphones, outputs.exclusiveRequested,
                detail = outputs.exclusiveFallbackMessage()) {
                model.setExclusiveAudioOutput(true)
            }
            if (fallback) {
                Text(tr("Выбранный выход недоступен. Используется системное устройство."),
                    Modifier.padding(horizontal = 18.dp, vertical = 9.dp), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
        }
    }
}

internal fun AudioOutputSelection.exclusiveFallbackMessage(): String? {
    if (!exclusiveRequested || exclusiveActive != false) return null
    return tr(when (exclusiveFailure) {
        ExclusiveOutputFailure.Busy -> "Устройство занято другим аудиопотоком. Используется общий режим."
        ExclusiveOutputFailure.Disabled -> "Windows запретила эксклюзивный доступ к устройству. Используется общий режим."
        ExclusiveOutputFailure.UnsupportedFormat -> "Устройство отклонило формат 48 кГц, 16 бит. Используется общий режим."
        ExclusiveOutputFailure.Disconnected -> "Устройство вывода отключилось. Используется общий режим."
        ExclusiveOutputFailure.Stalled -> "Драйвер перестал принимать звук в эксклюзивном режиме. Воспроизведение продолжается через общий WASAPI."
        else -> "Эксклюзивный вывод недоступен. Используется общий режим."
    })
}

@Composable
private fun OutputMenuItem(title: String, icon: Glyph, selected: Boolean, detail: String? = null, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    PlayerMenuItem(
        text = {
            Column {
                Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        onClick = choose,
        chosen = selected,
        leadingIcon = {
            Box(Modifier.size(32.dp).background(
                if (selected) colors.primary else colors.surfaceContainerHighest, CircleShape,
            ), contentAlignment = Alignment.Center) {
                PixelIcon(icon, null, Modifier.size(18.dp), if (selected) colors.onPrimary else colors.onSurface)
            }
        },
        trailingIcon = {
            Box(Modifier.size(18.dp)) {
                if (selected) PixelIcon(Glyph.Check, null, Modifier.size(18.dp))
            }
        },
    )
}

private val AudioOutputKind.glyph: Glyph
    get() = when (this) {
        AudioOutputKind.Bluetooth -> Glyph.Bluetooth
        AudioOutputKind.Headphones -> Glyph.Headphones
        AudioOutputKind.Speakers -> Glyph.Speakers
        AudioOutputKind.Display -> Glyph.Display
        AudioOutputKind.Virtual -> Glyph.Cable
        AudioOutputKind.Other -> Glyph.Volume
    }
