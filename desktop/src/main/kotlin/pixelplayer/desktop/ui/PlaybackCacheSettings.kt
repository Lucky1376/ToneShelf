package pixelplayer.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.online.PlaybackCache

@Composable
internal fun PlaybackCacheSettings(model: PlayerModel) {
    val cache by model.playbackCacheStatus.collectAsState()
    var limitMenu by remember { mutableStateOf(false) }
    SettingsCard(tr("Кэш прослушивания")) {
        SettingsSwitch(
            tr("Кэшировать прослушанное"),
            tr("Сохранять полностью полученные аудиопотоки с музыкального сервера."),
            cache.enabled,
            model::setPlaybackCacheEnabled,
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Лимит кэша"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Box {
                TextButton(onClick = { limitMenu = true }) { Text(downloadSize(cache.limit)) }
                DropdownMenu(expanded = limitMenu, onDismissRequest = { limitMenu = false }) {
                    pixelplayer.desktop.ui.MenuPresence()
                    for (limit in PlaybackCache.LIMITS) {
                        DropdownMenuItem(text = { Text(downloadSize(limit)) }, onClick = {
                            limitMenu = false
                            model.setPlaybackCacheLimit(limit)
                        })
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Занято · {0} из {1}", downloadSize(cache.used), downloadSize(cache.limit)), Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = model::clearPlaybackCache, enabled = cache.enabled || cache.used > 0) {
                Text(tr("Очистить кэш"))
            }
        }
    }
}
