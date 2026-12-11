package pixelplayer.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import pixelplayer.desktop.DownloadQuality
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr

@Composable
internal fun DownloadQualitySettings(state: PlayerState, model: PlayerModel) {
    SettingsCard(tr("Качество загрузки")) {
        Text(
            tr("Для новых загрузок с Navidrome и совместимых серверов Subsonic. Jellyfin загружает оригиналы."),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        OptionRow(DownloadQuality.entries.map {
            it to (it.bitrateKbps?.let { bitrate -> tr("MP3 · до {0} кбит/с", bitrate) } ?: tr("Оригинал"))
        }, state.downloadQuality, model::setDownloadQuality)
    }
}
