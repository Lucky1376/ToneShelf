package pixelplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.PlayerStyle
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.validStyleName
import javax.swing.filechooser.FileNameExtensionFilter

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StylePicker(state: PlayerState, model: PlayerModel) {
    var draft by remember { mutableStateOf<PlayerStyle?>(null) }
    var removing by remember { mutableStateOf<PlayerStyle?>(null) }
    val filter = FileNameExtensionFilter("ToneShelf · JSON", "json")
    SettingsCard(tr("Мои стили")) {
        if (state.styles.isEmpty()) {
            Text(tr("Сохрани тему, форму плеера, эффекты и вид текста песни вместе."),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            val art = rememberArtwork(model, state.current)
            val systemDark = isSystemInDarkTheme()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                state.styles.forEach { style ->
                    key(style.name) {
                        val selected = style == PlayerStyle.capture(style.name, state)
                        val look = style.appearance
                        val palette = remember(style, art, systemDark) {
                            pixelColorScheme(style.theme ?: systemDark, art?.hue.takeIf { look.albumColors },
                                if (look.albumColors && art != null && art.hue == null) 0x808080 else look.activeCustomAccentRgb)
                        }
                        val shape = rememberPlayerArtworkShape(look.artworkShape, 48.dp * (look.artworkCornerRadiusDp / 340f), look.artworkPetalCount)
                        var menu by remember { mutableStateOf(false) }
                        Column(Modifier.width(191.dp).background(palette.primaryContainer, SoftCorner)
                            .then(if (selected) Modifier.border(2.dp, palette.primary, SoftCorner) else Modifier)
                            .interactiveCard(SoftCorner, tr("Применить стиль «{0}»", style.name)) { model.applyStyle(style) }
                            .padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Cover(art, Modifier.size(48.dp), shape, state.current)
                                Spacer(Modifier.width(8.dp))
                                listOf(palette.primary, palette.tertiary, palette.surface).forEach {
                                    Spacer(Modifier.size(19.dp).background(it, CircleShape))
                                }
                                Spacer(Modifier.weight(1f))
                                Box {
                                    ToolIcon(Glyph.More, tr("Действия со стилем"), Modifier.size(34.dp),
                                        tint = palette.onPrimaryContainer) { menu = true }
                                    PlayerMenu(menu, { menu = false }) {
                                        PlayerMenuItem({ Text(tr("Экспортировать стиль")) }, {
                                            menu = false
                                            val name = style.name.filter { it.isLetterOrDigit() || it in " _-" }.take(44)
                                            choosePath(tr("Экспортировать стиль"), save = true, defaultName = "ToneShelf-$name.json",
                                                filter = filter, extension = "json")?.let { model.exportStyle(style, it) }
                                        })
                                        PlayerMenuItem({ Text(tr("Удалить")) }, { menu = false; removing = style })
                                    }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(style.name, Modifier.weight(1f), color = palette.onPrimaryContainer,
                                    style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (selected) PixelIcon(Glyph.Check, tr("Выбрано"), Modifier.size(19.dp), palette.onPrimaryContainer)
                            }
                        }
                    }
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill(tr("Сохранить текущий"), false, Glyph.PlaylistAdd) { draft = PlayerStyle.capture("", state) }
            Pill(tr("Импортировать стиль"), false, Glyph.Folder) {
                choosePath(tr("Импортировать стиль"), filter = filter)?.let { path -> model.importStyle(path) { draft = it } }
            }
        }
    }
    draft?.let { SaveStyleDialog(it, state, model) { draft = null } }
    removing?.let { style ->
        AlertDialog(onDismissRequest = { removing = null }, title = {
            pixelplayer.desktop.ui.MenuPresence()
             Text(tr("Удалить стиль «{0}»?", style.name)) },
            confirmButton = { Button({ model.removeStyle(style); removing = null }) { Text(tr("Удалить")) } },
            dismissButton = { TextButton({ removing = null }) { Text(tr("Отмена")) } })
    }
}

@Composable
internal fun SaveStyleDialog(style: PlayerStyle, state: PlayerState, model: PlayerModel, dismiss: () -> Unit) {
    var name by remember(style) { mutableStateOf(style.name) }
    val duplicate = state.styles.any { it.name.equals(name.trim(), ignoreCase = true) }
    AlertDialog(onDismissRequest = { dismiss() }, title = {
        pixelplayer.desktop.ui.MenuPresence()
         Text(tr("Сохранить стиль")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { if (it.length <= 64) name = it }, singleLine = true,
                    label = { Text(tr("Название стиля")) }, isError = duplicate)
                if (duplicate) Text(tr("Такое имя уже занято"), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button({ model.saveStyle(style.copy(name = name.trim())); dismiss() },
                enabled = validStyleName(name.trim()) && !duplicate) { Text(tr("Сохранить")) }
        },
        dismissButton = { TextButton({ dismiss() }) { Text(tr("Отмена")) } })
}
