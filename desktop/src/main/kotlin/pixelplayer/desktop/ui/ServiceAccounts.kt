package pixelplayer.desktop.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.online.MAX_LIBRARY_REFRESH_SECONDS
import pixelplayer.desktop.online.VkMusicAccount

@Composable
internal fun ServiceAccounts(state: PlayerState, model: PlayerModel, browser: VkMusicAccount,
    openVk: () -> Unit, openYandex: () -> Unit,
) {
    var showBrowser by remember { mutableStateOf(false) }
    val scroll = androidx.compose.foundation.rememberScrollState()
    LaunchedEffect(showBrowser) { scroll.scrollTo(0) }
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (showBrowser) {
            FilledTonalButton({ showBrowser = false }) {
                PixelIcon(Glyph.Back, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(tr("Музыкальные сервисы"))
            }
            MusicChromiumSettings(browser, install = { model.installVkBrowser(browser) }, remove = { model.removeVkBrowser(browser) })
        } else {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 940.dp
                val yandex: @Composable () -> Unit = {
                    YandexMusicSettings(model, browser, openYandex, { showBrowser = true }, state.yandexRefreshSeconds)
                }
                val vk: @Composable () -> Unit = {
                    VkMusicSettings(browser, { showBrowser = true }, openVk, state.vkRefreshSeconds, model::setVkRefreshSeconds)
                }
                if (wide) Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.weight(1f)) { yandex() }
                    Box(Modifier.weight(1f)) { vk() }
                } else Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { yandex(); vk() }
            }
            VkMusicLibrarySettings(state, model)
            Surface(onClick = { showBrowser = true }, shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    PixelIcon(Glyph.Display, null, tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        Text("Chromium", style = MaterialTheme.typography.titleMedium)
                        Text(tr("Встроенный браузер для входа в VK Music и Яндекс Музыку."),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    PixelIcon(Glyph.Forward, null)
                }
            }
        }
    }
}

@Composable
internal fun AccountPanel(
    brand: MusicBrand, connected: Boolean, busy: Boolean, seconds: Int, save: (Int) -> Unit,
    open: () -> Unit, disconnect: () -> Unit, change: (() -> Unit)? = null, profile: @Composable ColumnScope.() -> Unit,
) {
    var confirm by remember(connected) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        icon = { BrandMark(brand, 52.dp) },
        title = {
            pixelplayer.desktop.ui.MenuPresence()
             Text(tr("Отключить {0}?", tr(brand.label))) },
        text = { Text(tr("Чтобы слушать музыку в ToneShelf, потребуется снова войти в аккаунт.")) },
        confirmButton = {
            Button({ confirm = false; disconnect() }, colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)) {
                Text(tr("Отключить"))
            }
        },
        dismissButton = { OutlinedButton({ confirm = false }) { Text(tr("Отмена")) } },
    )
    ServicePanel(brand.accent) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 405.dp
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                BrandMark(brand, 56.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(tr(brand.label), style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        PixelIcon(if (connected) Glyph.Check else Glyph.Info, null, Modifier.size(16.dp), colors.primary)
                        Text(tr(if (connected) "Подключено" else "Не подключено"), color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (connected && compact) {
                    FilledIconButton(open, enabled = !busy) { PixelIcon(Glyph.Forward, tr("Открыть")) }
                } else if (connected) Button(open, enabled = !busy) { Text(tr("Открыть")) }
            }
        }
        profile()
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (connected) {
            RefreshInterval(seconds, save)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (change != null) FilledTonalButton(change, enabled = !busy) {
                    PixelIcon(Glyph.Refresh, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(tr("Сменить аккаунт"))
                }
                OutlinedButton({ confirm = true }, enabled = !busy) {
                    PixelIcon(Glyph.Close, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(tr("Отключить"))
                }
            }
        }
    }
}

@Composable
private fun RefreshInterval(seconds: Int, save: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val dragging by source.collectIsDraggedAsState()
    var value by remember(seconds) { mutableIntStateOf(seconds) }
    val motion = LocalPixelMotion.current
    val scale by animateFloatAsState(if (dragging) 1.12f else 1f, spatialMotion(motion), label = "Value")
    val label = tr("Обновление медиатеки")
    val description = if (value == 0) tr("При каждом открытии раздела") else tr("{0} сек.", value)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.surface.copy(alpha = .74f))
        .padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PixelIcon(Glyph.Timer, null, Modifier.size(19.dp), colors.primary)
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(if (value == 0) tr("Всегда") else description,
                Modifier.graphicsLayer { scaleX = scale; scaleY = scale }.clip(CircleShape)
                    .background(colors.primaryContainer).animateContentSize(spatialMotion(motion))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                color = colors.onPrimaryContainer, style = MaterialTheme.typography.labelLarge)
        }
        ExpressiveSlider(value.toFloat(), { value = (it / 5f).roundToInt() * 5 },
            Modifier.fillMaxWidth().semantics { contentDescription = label; stateDescription = description },
            valueRange = 0f..MAX_LIBRARY_REFRESH_SECONDS.toFloat(), steps = MAX_LIBRARY_REFRESH_SECONDS / 5 - 1,
            source = source, onValueChangeFinished = { save(value) })
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(tr("При каждом открытии раздела"), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Text(tr("{0} сек.", MAX_LIBRARY_REFRESH_SECONDS), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}
