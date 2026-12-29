@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.toneshelf.presentation.studio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.toneshelf.R
import org.toneshelf.data.model.Song
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import org.toneshelf.data.equalizer.SoundOutput
import org.toneshelf.presentation.viewmodel.EqualizerViewModel

@Composable
internal fun DeviceSoundPanel(model: EqualizerViewModel = hiltViewModel(), back: () -> Unit) {
    val ui by model.uiState.collectAsStateWithLifecycle()
    val playing by model.soundOutput.collectAsStateWithLifecycle()
    val choices by model.outputPresets.collectAsStateWithLifecycle(emptyMap())
    var target by rememberSaveable { mutableStateOf(playing) }
    val titles = listOf(stringResource(R.string.studio_speaker), "Bluetooth", stringResource(R.string.studio_wired))
    val presets = ui.allAvailablePresets
    StudioHeader(stringResource(R.string.studio_eq), back, true)
    Text(stringResource(R.string.studio_device_info), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    StudioToggle(stringResource(R.string.studio_eq_enable), ui.isEnabled, model::setEnabled)
    if (!ui.isEnabled) Text(stringResource(R.string.studio_no_eq), style = MaterialTheme.typography.bodySmall)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(when(playing) {
            SoundOutput.Bluetooth -> Icons.Rounded.Bluetooth
            SoundOutput.Wired -> Icons.Rounded.Headphones
            SoundOutput.Speaker -> Icons.Rounded.Speaker
        }, null, tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.studio_active) + " · " + titles[playing.ordinal], style = MaterialTheme.typography.labelLarge)
    }
    StudioSegments(titles, target.ordinal) { target = SoundOutput.entries[it] }
    val selected = presets.indexOfFirst { it.name == choices[target] }
    StudioSegments(listOf(stringResource(R.string.studio_device_default)) + presets.map { it.displayName }, selected + 1) {
        model.setOutputPreset(target, presets.getOrNull(it - 1)?.name)
    }
}
