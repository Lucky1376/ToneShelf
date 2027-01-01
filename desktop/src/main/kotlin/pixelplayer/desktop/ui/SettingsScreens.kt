package pixelplayer.desktop.ui

import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.interaction.MutableInteractionSource
import pixelplayer.desktop.online.VkMusicAccount

import pixelplayer.desktop.i18n.currentLocale
import pixelplayer.desktop.i18n.tr

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.nio.file.Path
import java.nio.file.Files
import java.time.Duration
import java.time.Instant
import java.util.Locale
import javax.swing.filechooser.FileNameExtensionFilter
import javax.swing.JFileChooser
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import pixelplayer.desktop.AppearanceSettings
import pixelplayer.desktop.MinimizeBehavior
import pixelplayer.desktop.ArtworkShape
import pixelplayer.desktop.BuildInfo
import pixelplayer.desktop.LyricsAnchor
import pixelplayer.desktop.LyricsTextAlignment
import pixelplayer.desktop.LyricsView
import pixelplayer.desktop.PlaybackSettings
import pixelplayer.desktop.ArtworkQuality
import pixelplayer.desktop.PlayerAlignment
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.ArtistPhotoSource
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.SettingsSection
import pixelplayer.desktop.audio.EqualizerPreset
import pixelplayer.desktop.i18n.AppLanguage
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.TrackEdits
import pixelplayer.desktop.library.MAX_ARTWORK_BYTES
import pixelplayer.desktop.library.readFolderArtwork
import pixelplayer.desktop.online.MusicBrainz
import pixelplayer.desktop.online.MusicBrainzMatch
import pixelplayer.desktop.online.MusicBrainzUnavailable
import pixelplayer.desktop.online.OnlineServiceProxy
import pixelplayer.desktop.online.ServerKind
import pixelplayer.desktop.online.LyricsProvider
import pixelplayer.desktop.update.UpdateController

@Composable
internal fun SettingsPage(
    state: PlayerState,
    model: PlayerModel,
    updates: UpdateController,
    onInstallerStarted: (ProcessBuilder?) -> Unit,
    resetKey: Int = 0,
    initialSection: SettingsSection? = null,
    vkMusic: VkMusicAccount,
    openVkMusic: () -> Unit,
    openYandexMusic: () -> Unit,
    openOfflinePlaylist: (String) -> Unit = {},
) {
    var section by rememberSaveable(resetKey) { mutableStateOf(initialSection) }
    var offlineManager by rememberSaveable(resetKey) { mutableStateOf(false) }
    var onlineTab by remember(resetKey) { mutableStateOf(OnlineSettingsTab.Soulseek) }
    var search by remember(resetKey) { mutableStateOf("") }
    var serverDialog by remember { mutableStateOf(false) }
    var folderToRemove by remember { mutableStateOf<String?>(null) }
    var restoreFrom by remember { mutableStateOf<Path?>(null) }
    val backupFilter = remember { FileNameExtensionFilter(tr("Резервная копия {0}", BuildInfo.NAME), "zip") }
    val categoryList = key(resetKey) { rememberLazyListState() }
    val animated = LocalPixelMotion.current
    AnimatedContent(
        targetState = section,
        modifier = Modifier.fillMaxSize().clipToBounds(),
        transitionSpec = {
            if (animated) {
                val direction = if (targetState == null) -1 else 1
                val enter = fadeIn(tween(190, delayMillis = 35)) +
                    slideInHorizontally(spatialMotion(true)) { direction * (it / 10).coerceAtMost(54) }
                val exit = fadeOut(tween(125)) +
                    slideOutHorizontally(tween(155)) { -direction * (it / 14).coerceAtMost(36) }
                (enter togetherWith exit).using(null).apply {
                    targetContentZIndex = if (targetState == null) 0f else 1f
                }
            } else {
                (EnterTransition.None togetherWith ExitTransition.None).using(null)
            }
        },
        label = "Settings section",
    ) { selected ->
        if (selected == SettingsSection.DEVICES) {
            DesktopDeviceSettings(model.links) { section = null }
            return@AnimatedContent
        }
        Column(Modifier.fillMaxSize()) {
            if (selected == null) {
                ScreenTitle(tr("Настройки"), Glyph.Settings)
                MusicSearchField(search, { search = it }, tr("Поиск по настройкам"), Modifier.fillMaxWidth().padding(bottom = 12.dp))
            } else if (selected == SettingsSection.MUSIC_INTEGRATIONS) {
                Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalIconButton({ section = null }) { PixelIcon(Glyph.Back, tr("К списку настроек")) }
                    Text(tr("Музыкальные сервисы"), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer) {
                        PixelIcon(Glyph.Headphones, null, Modifier.padding(12.dp).size(27.dp))
                    }
                }
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val manager = selected == SettingsSection.OFFLINE && offlineManager
                    FilledTonalIconButton({ if (manager) offlineManager = false else section = null }) {
                        PixelIcon(Glyph.Back, if (manager) tr("Скачанное и офлайн") else tr("К списку настроек"))
                    }
                    Box(Modifier.weight(1f)) {
                        if (manager) ScreenTitle(tr("Управление загрузками"), Glyph.Download)
                        else if (selected == SettingsSection.OFFLINE) ScreenTitle(selected.title, selected.glyph)
                        else ScreenTitle(selected.title, selected.glyph, selected.description)
                    }
                }
            }

            if (selected == SettingsSection.MUSIC_INTEGRATIONS) {
                ServiceAccounts(state, model, vkMusic, openVkMusic, openYandexMusic)
            } else if (selected == SettingsSection.APPEARANCE) {
                AppearancePage(state, model, Modifier.weight(1f))
            } else if (selected == SettingsSection.AI) {
                AiOptions(state, model, Modifier.weight(1f))
            } else if (selected == SettingsSection.OFFLINE) {
                if (offlineManager) OfflineDownloadsPage(state, model, openOfflinePlaylist, Modifier.weight(1f))
                else OfflineSettingsPage(state, model, { offlineManager = true }, Modifier.weight(1f))
            } else if (selected == null) {
                val results = SettingsSection.entries.filter { it.matches(search) }
                BoxWithConstraints(Modifier.weight(1f)) {
                    val columns = if (maxWidth >= 820.dp) 2 else 1
                    LazyColumn(state = categoryList, verticalArrangement = Arrangement.spacedBy(9.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)) {
                        if (results.isEmpty()) item { Hint(tr("Ничего не найдено"), "", Glyph.Search, Modifier.fillMaxWidth()) }
                        results.chunked(columns).forEach { group ->
                            item(key = group.first().name) {
                                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                    group.forEach { category ->
                                        Box(Modifier.weight(1f)) {
                                            SettingsCategory(category) {
                                                if (category != SettingsSection.MUSIC_INTEGRATIONS || !model.links.blockService()) section = category
                                            }
                                        }
                                    }
                                    if (group.size < columns) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    if (selected == SettingsSection.LIBRARY) item {
                        SettingsCard(tr("Папки с музыкой")) {
                            if (state.folders.isEmpty()) Text(tr("Ни одна папка не добавлена"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            state.folders.forEach { folder ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    PixelIcon(Glyph.Folder, null, Modifier.size(19.dp))
                                    Text(folder, Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    ToolIcon(Glyph.Close, tr("Исключить папку"), Modifier.size(36.dp)) { folderToRemove = folder }
                                }
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Pill(tr("Добавить"), false, Glyph.FolderAdd, compact = true) { selectFolder()?.let(model::addFolder) }
                                if (state.folders.isNotEmpty() || state.soulseekDownloadFolder != null ||
                                    state.jioSaavnDownloadFolder != null || state.vkDownloadFolder != null) {
                                    Pill(tr("Пересканировать"), false, compact = true) { model.rescan() }
                                }
                            }
                        }
                    }
                    if (selected == SettingsSection.LIBRARY) item("cue") {
                        SettingsCard(tr("Альбомы CUE")) {
                            Text(tr("Если рядом с длинной записью лежит файл .cue с границами песен, пересканируй папку. Песни появятся по отдельности, файл записи останется целым."),
                                style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (selected == SettingsSection.LIBRARY) item("hidden-tracks") {
                        var showHidden by remember { mutableStateOf(false) }
                        if (state.shelf.hidden.isNotEmpty()) SettingsCard(tr("Скрытые треки")) {
                            Pill(tr("Открыть скрытые треки ({0})", state.shelf.hidden.size), false) { showHidden = true }
                        }
                        if (showHidden) HiddenTracksDialog(state.shelf.hidden, { showHidden = false }) { path ->
                            model.updateShelf { it.copy(hidden = it.hidden - path) }
                        }
                    }
                if (selected == SettingsSection.LANGUAGE) item {
                    SettingsCard(tr("Язык интерфейса")) {
                        OptionRow(AppLanguage.entries.map { it to it.label }, state.language, model::setLanguage)
                    }
                }
                if (selected == SettingsSection.PLAYBACK) {
                    if (com.sun.jna.Platform.isWindows()) item("audio-output-mode") { AudioOutputModeCard(model) }
                    item { PlaybackOptions(state, model) }
                }
                    if (selected == SettingsSection.EQUALIZER) item { EqualizerOptions(state, model) }
                    if (selected == SettingsSection.LYRICS) item { LyricsOptions(state, model) }
                    if (selected == SettingsSection.ONLINE_SERVICES) {
                        item {
                            ConnectedChoices(OnlineSettingsTab.entries.map { Choice(it.label()) }, onlineTab.ordinal) {
                                onlineTab = OnlineSettingsTab.entries[it]
                            }
                        }
                        when (onlineTab) {
                            OnlineSettingsTab.Soulseek -> {
                                item { SoulseekOptions(state, model) }
                                item { SoulseekDownloadOptions(state, model) }
                            }
                            OnlineSettingsTab.JioSaavn -> item { JioSaavnOptions(state, model) }
                            OnlineSettingsTab.Proxy -> item { OnlineProxyOptions(state, model) }
                        }
                    }
                    if (selected == SettingsSection.LIBRARY) item {
                        SettingsCard(tr("Серверная медиатека")) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(state.serverLabel ?: tr("Navidrome / Subsonic и Jellyfin"))
                                    Text(
                                        when {
                                            state.serverBusy -> tr("Синхронизация…")
                                            state.serverSyncError != null -> state.serverSyncError
                                            state.serverLabel == null -> tr("Подключи свою серверную медиатеку")
                                            else -> tr("Серверная медиатека подключена")
                                        },
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                if (state.serverBusy) CircularProgressIndicator(Modifier.size(21.dp), strokeWidth = 2.dp)
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (!state.serverBusy) {
                                    if (state.serverNeedsLogin) {
                                        Pill(tr("Войти снова"), false, compact = true) { serverDialog = true }
                                    } else if (state.serverLabel == null) {
                                        Pill(tr("Подключить"), false, compact = true) { serverDialog = true }
                                        if (state.navidromeRemembered) Pill(tr("Повторить"), false, compact = true) { model.restoreNavidrome() }
                                    } else {
                                        Pill(tr("Синхронизировать"), false, compact = true) { model.syncServer() }
                                    }
                                } else {
                                    Pill(tr("Отменить синхронизацию"), false, compact = true) { model.cancelServerSync() }
                                }
                                if (state.serverLabel != null || state.navidromeRemembered) {
                                    Pill(tr("Отключить"), false, compact = true) { model.disconnectServer() }
                                }
                            }
                        }
                    }
                    if (selected == SettingsSection.LIBRARY) item {
                        SettingsCard(tr("Обложки и фото")) {
                            Text(tr("Качество обложек"), style = MaterialTheme.typography.titleSmall)
                            OptionRow(
                                listOf(
                                    pixelplayer.desktop.ArtworkQuality.ECONOMY to tr("Минимум"),
                                    pixelplayer.desktop.ArtworkQuality.BALANCED to tr("Среднее"),
                                    pixelplayer.desktop.ArtworkQuality.ORIGINAL to tr("Оригинал"),
                                ),
                                state.appearance.artworkQuality,
                            ) { model.setAppearance(state.appearance.copy(artworkQuality = it)) }
                            Text(
                                tr("Качество обложек в медиатеке. В плеере, блоке «Сейчас играет» и предпросмотре используются оригиналы."),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            SettingsSwitch(tr("Фото исполнителей из интернета"), tr("Загружает фото для исполнителей без локальной обложки."),
                                state.artistArtworkOnline, model::setArtistArtworkOnline)
                            if (state.artistArtworkOnline) {
                                Text(tr("Источник фотографий"), style = MaterialTheme.typography.titleSmall)
                                OptionRow(ArtistPhotoSource.entries.map { it to it.label }, state.artistPhotoSource, model::setArtistPhotoSource)
                            }
                            SettingsSwitch(
                                tr("Обложка альбома вместо фото"),
                                tr("Показывать обложку альбома, если у исполнителя нет своего фото."),
                                state.appearance.artistAlbumCoverFallback,
                            ) { model.setAppearance(state.appearance.copy(artistAlbumCoverFallback = it)) }
                        }
                    }
                    if (selected == SettingsSection.BACKUP) item {
                        SettingsCard(tr("Резервная копия")) {
                            Text(tr("Плейлисты, избранное, настройки и история прослушиваний."), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Pill(tr("Сохранить копию"), false, compact = true) {
                                    choosePath(tr("Сохранить резервную копию"), save = true, defaultName = "${BuildInfo.NAME}-backup.zip", filter = backupFilter)
                                        ?.let { path -> model.backup(if (path.fileName.toString().endsWith(".zip", true)) path else path.resolveSibling(path.fileName.toString() + ".zip")) }
                                }
                                Pill(tr("Восстановить"), false, compact = true) {
                                    restoreFrom = choosePath(tr("Открыть резервную копию"), filter = backupFilter)
                                }
                            }
                        }
                    }
                    if (selected == SettingsSection.ABOUT) item {
                        AboutPage(
                            updates, state.notifyUpdatesAtStartup, model::setNotifyUpdatesAtStartup, onInstallerStarted,
                        )
                    }
                }
            }
        }
    }
    folderToRemove?.let { folder ->
        AlertDialog(
            onDismissRequest = { folderToRemove = null },
            title = {
                pixelplayer.desktop.ui.MenuPresence()
                 Text(tr("Убрать папку из медиатеки?")) },
            text = { Text(folder) },
            confirmButton = { Button(onClick = { model.removeFolder(Path.of(folder)); folderToRemove = null }) { Text(tr("Убрать")) } },
            dismissButton = { TextButton(onClick = { folderToRemove = null }) { Text(tr("Отмена")) } },
        )
    }
    restoreFrom?.let { path ->
        AlertDialog(
            onDismissRequest = { restoreFrom = null },
            title = {
                pixelplayer.desktop.ui.MenuPresence()
                 Text(tr("Восстановить данные из копии?")) },
            text = { Text(tr("Сохранённые в копии настройки, плейлисты и история заменят текущие.")) },
            confirmButton = { Button(onClick = { model.restore(path); restoreFrom = null }) { Text(tr("Восстановить")) } },
            dismissButton = { TextButton(onClick = { restoreFrom = null }) { Text(tr("Отмена")) } },
        )
    }
    if (serverDialog) ServerDialog(model, if (state.serverNeedsLogin) ServerKind.JELLYFIN else ServerKind.SUBSONIC) {
        serverDialog = false
    }
}
private val SettingsSection.glyph: Glyph
    get() = when (this) {
        SettingsSection.LANGUAGE -> Glyph.Settings
        SettingsSection.LIBRARY -> Glyph.Library
        SettingsSection.DEVICES -> Glyph.Display
        SettingsSection.OFFLINE -> Glyph.Download
        SettingsSection.APPEARANCE -> Glyph.Settings
        SettingsSection.PLAYBACK -> Glyph.Music
        SettingsSection.EQUALIZER -> Glyph.Stats
        SettingsSection.LYRICS -> Glyph.Lyrics
        SettingsSection.AI -> Glyph.SmartMix
        SettingsSection.ONLINE_SERVICES -> Glyph.Search
        SettingsSection.MUSIC_INTEGRATIONS -> Glyph.Headphones
        SettingsSection.BACKUP -> Glyph.Download
        SettingsSection.ABOUT -> Glyph.Info
    }

@Composable
private fun SettingsCategory(category: SettingsSection, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val accent = when (category) {
        SettingsSection.LIBRARY, SettingsSection.PLAYBACK, SettingsSection.MUSIC_INTEGRATIONS, SettingsSection.EQUALIZER -> colors.primaryContainer
        SettingsSection.APPEARANCE, SettingsSection.LYRICS, SettingsSection.AI, SettingsSection.ONLINE_SERVICES -> colors.tertiaryContainer
        else -> colors.secondaryContainer
    }
    val shape = RoundedCornerShape(22.dp)
    Surface(modifier = Modifier.fillMaxSize().interactiveCard(shape, category.title, open), shape = shape, color = colors.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(shape = if (accent == colors.primaryContainer) Blossom else CircleShape, color = accent) {
                PixelIcon(category.glyph, null, Modifier.padding(12.dp).size(23.dp), tint = contentColorFor(accent))
            }
            Column(Modifier.weight(1f)) {
                Text(category.title, style = MaterialTheme.typography.titleMedium)
                Text(category.description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            PixelIcon(Glyph.Forward, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun AppearancePage(state: PlayerState, model: PlayerModel, modifier: Modifier) {
    val preview = state.appearance
    val controls: @Composable (Modifier) -> Unit = { layout ->
        LazyColumn(layout, contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            item("layout") {
                var edit by remember { mutableStateOf("") }
                SettingsCard(tr("Разделы и действия")) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill(tr("Главная"), false, Glyph.Home) { edit = "home" }
                        Pill(tr("Кнопки под обложкой"), false, Glyph.Reorder) { edit = "buttons" }
                        Pill(tr("Меню трека"), false, Glyph.More) { edit = "menu" }
                    }
                }
                when (edit) {
                    "home" -> org.toneshelf.library.OrderEditor(tr("Разделы главной"), homeLabels(), state.shelf.home,
                        pixelplayer.desktop.i18n.currentLocale.language == "ru", { edit = "" }) { order ->
                            model.updateShelf { it.copy(home = order) }
                        }
                    "buttons" -> PlayerButtonsEditor(state, model) { edit = "" }
                    "menu" -> SongMenuEditor(state, model) { edit = "" }
                }
            }
            item("styles") { StylePicker(state, model) }
            item {
                AppearanceOptions(
                    state = state,
                    model = model,
                    preview = preview,
                    onPreview = model::setAppearance,
                )
            }
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth >= 770.dp) {
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                controls(Modifier.weight(1.45f))
                AppearancePreview(state, model, preview, Modifier.weight(1f).heightIn(min = 260.dp))
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                AppearancePreview(state, model, preview, Modifier.fillMaxWidth())
                controls(Modifier.weight(1f))
            }
        }
    }
}

internal fun coverShapeChoices() = listOf(
    ArtworkShape.ROUNDED to tr("Скруглённая"),
    ArtworkShape.SQUARE to tr("Квадрат"),
    ArtworkShape.CIRCLE to tr("Круг"),
    ArtworkShape.BLOSSOM to tr("Цветок"),
    ArtworkShape.SQUIRCLE to tr("Суперэллипс"),
    ArtworkShape.DIAMOND to tr("Ромб"),
    ArtworkShape.CLOVER to tr("Клевер"),
    ArtworkShape.STAR to tr("Звезда"),
    ArtworkShape.CAPSULE to tr("Капсула"),
)

@Composable
private fun AppearanceOptions(
    state: PlayerState,
    model: PlayerModel,
    preview: AppearanceSettings,
    onPreview: (AppearanceSettings) -> Unit,
) {
    val settings = state.appearance
    SettingsCard(tr("Тема")) {
        OptionRow(listOf(null to tr("Системная"), false to tr("Светлая"), true to tr("Тёмная")), state.dark, model::setTheme)
        Text(tr("Акцент"), style = MaterialTheme.typography.titleSmall)
        OptionRow(listOf(true to tr("Из обложки"), false to tr("Свой цвет")), settings.albumColors) {
            model.setAppearance(settings.copy(albumColors = it))
        }
        if (!settings.albumColors) {
            AccentPalette(settings.customAccentRgb) { model.setAppearance(settings.copy(customAccentRgb = it)) }
        }
        org.toneshelf.library.TitleOptions(state.shelf.reading.title, currentLocale.language == "ru") { title ->
            model.updateShelf { it.copy(reading = it.reading.copy(title = title)) }
        }
        SettingsSwitch(tr("Размытие под меню"), tr("Смягчать фон под меню и диалогами."), state.shelf.menuBlur) { checked ->
            model.updateShelf { it.copy(menuBlur = checked) }
        }
        SettingsSwitch(tr("Анимация"), tr("Анимировать переходы, кнопки и шкалу воспроизведения."), settings.animations) {
            model.setAppearance(settings.copy(animations = it))
        }
    }
    Spacer(Modifier.height(9.dp))
    SettingsCard(tr("Полноэкранный плеер · F11")) {
        AudioVisualOptions(settings, model)
        SceneOptions(settings, model)
    }
    DesktopWindowOptions(state, model)
    Spacer(Modifier.height(9.dp))
    SearchShortcutOptions(state, model)
    Spacer(Modifier.height(9.dp))
    SettingsCard(tr("Плавающий мини-плеер")) {
        SettingsSwitch(tr("Оставлять развёрнутым"), tr("Показывать управление, даже когда курсор вне окна."), settings.miniPinned) {
            model.setAppearance(settings.copy(miniPinned = it))
        }
        GeometrySlider(tr("Ширина окна"), settings.miniWidthDp, AppearanceSettings.miniWidths, " dp") {
            model.setAppearance(settings.copy(miniWidthDp = it))
        }
        GeometrySlider(tr("Высота свёрнутого окна"), settings.miniHeightDp, AppearanceSettings.miniHeights, " dp") {
            model.setAppearance(settings.copy(miniHeightDp = it))
        }
        GeometrySlider(tr("Высота развёрнутого окна"), settings.miniExpandedHeightDp, AppearanceSettings.miniExpandedHeights, " dp") {
            model.setAppearance(settings.copy(miniExpandedHeightDp = it))
        }
        GeometrySlider(tr("Непрозрачность"), settings.miniOpacity * 100f, 45f..100f, "%") {
            model.setAppearance(settings.copy(miniOpacity = it / 100f))
        }
    }
    Spacer(Modifier.height(9.dp))
    SettingsCard(tr("Сворачивание окна")) {
        OptionRow(
            listOf(MinimizeBehavior.TASKBAR to tr("На панель задач"), MinimizeBehavior.TRAY to tr("В трей")),
            settings.minimizeBehavior,
        ) { model.setAppearance(settings.copy(minimizeBehavior = it)) }
    }
    Spacer(Modifier.height(9.dp))
    SettingsCard(tr("Геометрия плеера")) {
        Text(tr("Форма обложки"), style = MaterialTheme.typography.titleSmall)
        OptionRow(coverShapeChoices(), preview.artworkShape) { model.setAppearance(settings.copy(artworkShape = it)) }
        if (preview.artworkShape in setOf(ArtworkShape.ROUNDED, ArtworkShape.SQUIRCLE, ArtworkShape.DIAMOND)) {
            GeometrySlider(tr("Радиус углов"), preview.artworkCornerRadiusDp, AppearanceSettings.artworkCornerRadii, " dp") {
                onPreview(preview.copy(artworkCornerRadiusDp = it.roundToInt().toFloat()))
            }
        }
        if (preview.artworkShape in setOf(ArtworkShape.BLOSSOM, ArtworkShape.STAR)) {
            val range = AppearanceSettings.artworkPetalCounts
            GeometrySlider(
                if (preview.artworkShape == ArtworkShape.STAR) tr("Лучи звезды") else tr("Лепестки цветка"),
                preview.artworkPetalCount.toFloat(), range.first.toFloat()..range.last.toFloat(), "",
                steps = range.last - range.first - 1,
            ) { onPreview(preview.copy(artworkPetalCount = it.roundToInt())) }
        }
        GeometrySlider(tr("Высота бокового плеера"), preview.playerHeightPercent, AppearanceSettings.playerHeights, "%") {
            onPreview(preview.copy(playerHeightPercent = it.roundToInt().toFloat()))
        }
        GeometrySlider(tr("Высота нижней панели"), preview.dockHeightDp, AppearanceSettings.dockHeights, " dp") {
            onPreview(preview.copy(dockHeightDp = it.roundToInt().toFloat()))
        }
        GeometrySlider(tr("Толщина шкалы перемотки"), preview.seekThicknessDp, AppearanceSettings.seekThicknesses, " dp") {
            onPreview(preview.copy(seekThicknessDp = it.roundToInt().toFloat()))
        }
        Text(tr("Расположение плеера"), style = MaterialTheme.typography.titleSmall)
        OptionRow(
            listOf(PlayerAlignment.TOP to tr("Сверху"), PlayerAlignment.CENTER to tr("По центру"), PlayerAlignment.BOTTOM to tr("Снизу")),
            settings.playerAlignment,
        ) { model.setAppearance(settings.copy(playerAlignment = it)) }
        Text(tr("Сторона плеера"), style = MaterialTheme.typography.titleSmall)
        OptionRow(listOf(true to tr("Слева"), false to tr("Справа")), settings.playerOnLeft) {
            model.setAppearance(settings.copy(playerOnLeft = it))
        }
        SettingsSwitch(tr("Звуковая волна"), tr("Громкость по ходу трека. Для потоков волна появляется по мере прослушивания."), settings.realWaveform) {
            model.setAppearance(settings.copy(realWaveform = it))
        }
        if (!settings.realWaveform) SettingsSwitch(tr("Волнистая шкала"), tr("Форма шкалы перемотки в большом плеере."), settings.wavySeek) {
            model.setAppearance(settings.copy(wavySeek = it))
        }
        SettingsSwitch(tr("Информация о файле"), tr("Показывать формат файла или источник трека."), settings.fileInfo) {
            model.setAppearance(settings.copy(fileInfo = it))
        }
        TextButton(onClick = {
            model.setTheme(null)
            model.setAppearance(AppearanceSettings.Default.copy(
                artistAlbumCoverFallback = settings.artistAlbumCoverFallback,
                artworkQuality = settings.artworkQuality,
            ))
        }) {
            Text(tr("Сбросить оформление"))
        }
    }
}

@Composable
internal fun GeometrySlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    unit: String,
    steps: Int = 0,
    update: (Float) -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(value.roundToInt().toString() + unit, style = MaterialTheme.typography.labelLarge)
        }
        ExpressiveSlider(
            value = value,
            onValueChange = update,
            valueRange = range,
            steps = steps,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

@Composable
private fun AppearancePreview(state: PlayerState, model: PlayerModel, settings: AppearanceSettings, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalPixelMotion.current
    val shape = rememberPlayerArtworkShape(settings.artworkShape, (settings.artworkCornerRadiusDp * 0.42f).dp, settings.artworkPetalCount)
    val dockHeight by animateDpAsState((settings.dockHeightDp * 0.58f).dp, spatialMotion(motion), label = "Dock preview height")
    val strokeWidth by animateDpAsState(settings.seekThicknessDp.dp, spatialMotion(motion), label = "Seek preview width")
    val track = state.current
    val art = rememberArtwork(model, track, size = ArtworkSize.CARD, quality = ArtworkQuality.ORIGINAL)
    var sampleProgress by remember { mutableFloatStateOf(0.6f) }
    val alignment = when (settings.playerAlignment) {
        PlayerAlignment.TOP -> Alignment.TopCenter
        PlayerAlignment.CENTER -> Alignment.Center
        PlayerAlignment.BOTTOM -> Alignment.BottomCenter
    }
    Surface(modifier, shape = SoftCorner, color = colors.surfaceContainerLowest) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(tr("Предпросмотр"), style = MaterialTheme.typography.titleSmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(86.dp, 100.dp), contentAlignment = alignment) {
                    Cover(art, Modifier.size(82.dp), shape, track, largePlaceholder = true)
                }
                Column(Modifier.weight(1f).padding(end = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(track?.title ?: tr("Название трека"), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text(
                        track?.artist?.takeIf(String::isNotBlank) ?: tr("Исполнитель"),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (settings.wavySeek || settings.realWaveform) {
                        WavySliderExpressive(
                            waveform = if (settings.realWaveform) model.waveform.collectAsState().value?.second else null,
                            isPlaying = !settings.realWaveform,
                            value = { sampleProgress },
                            onValueChange = { sampleProgress = it },
                            modifier = Modifier.fillMaxWidth().height(32.dp),
                            motionEnabled = motion,
                            strokeWidth = strokeWidth,
                            thumbRadius = 4.dp,
                            waveAmplitudeWhenPlaying = 3.dp,
                            semanticsLabel = tr("Демонстрационная шкала"),
                        )
                    } else {
                        Box(Modifier.fillMaxWidth().height(32.dp), contentAlignment = Alignment.CenterStart) {
                            Box(Modifier.fillMaxWidth().height(strokeWidth).clip(CircleShape).background(colors.surfaceContainerHighest))
                            Box(Modifier.fillMaxWidth(sampleProgress).height(strokeWidth).clip(CircleShape).background(colors.primary))
                        }
                    }
                }
            }
            Surface(
                Modifier.fillMaxWidth().height(dockHeight),
                shape = RoundedCornerShape(percent = 50),
                color = colors.secondaryContainer,
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(art, Modifier.size(23.dp), CircleShape, track)
                    Text(track?.title ?: tr("Текущий трек"), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge)
                    PixelIcon(Glyph.Previous, null, Modifier.size(17.dp))
                    PixelIcon(Glyph.Play, null, Modifier.size(18.dp))
                    PixelIcon(Glyph.Next, null, Modifier.size(17.dp))
                }
            }
        }
    }
}

@Composable
private fun PlaybackOptions(state: PlayerState, model: PlayerModel) {
    val settings = state.playback
    SettingsCard(tr("Очередь и продолжение прослушивания")) {
        Text(
            tr("«Играть сразу следующим» ставит трек сразу после текущего. «После добавленных вручную» ставит его за уже добавленными треками, перед продолжением альбома или плейлиста."),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SettingsSwitch(tr("Похожие треки после очереди"), tr("Автоподбор из медиатеки по исполнителю, жанру и альбому."), state.shelf.autoplay) { enabled ->
            model.updateShelf { it.copy(autoplay = enabled) }
        }
        SettingsSwitch(tr("Кнопки «Назад» и «Далее» переключают главы"), tr("Главы — это отметки внутри одной записи, например части подкаста. Настройка действует только для файлов, где есть такие отметки."), state.shelf.chapters) { enabled ->
            model.updateShelf { it.copy(chapters = enabled) }
        }
        Text(tr("Продолжать записи от 15 минут"), style = MaterialTheme.typography.titleSmall)
        OptionRow(listOf("off" to tr("С начала"), "ask" to tr("Спрашивать"), "auto" to tr("Автоматически")), state.shelf.resume) { mode ->
            model.updateShelf { it.copy(resume = mode) }
        }
    }
    Spacer(Modifier.height(9.dp))
    SettingsCard(tr("Плавность воспроизведения")) {
        for (start in listOf(true, false)) {
            val value = if (start) state.shelf.fadeIn else state.shelf.fadeOut
            EffectSlider(if (start) tr("Плавный старт") else tr("Затухание при паузе"), value.coerceIn(0, 3000), 0..3000, tr(" мс")) { ms ->
                model.updateShelf { if (start) it.copy(fadeIn = ms) else it.copy(fadeOut = ms) }
            }
        }
    }
    Spacer(Modifier.height(9.dp))
    SettingsCard(tr("Переход между треками")) {
        val faded = state.crossfadeMs / 1000f
        var dragging by remember { mutableStateOf<Float?>(null) }
        val current = dragging ?: faded
        Text(if (current > 0) tr("Наложение · {0} с", (current * 10).roundToInt() / 10f) else tr("Без наложения треков"))
        ExpressiveSlider(
            value = current, onValueChange = { dragging = it }, valueRange = 0f..12f, steps = 23,
            onValueChangeFinished = { dragging?.let { model.setCrossfade((it * 1000).toLong()) }; dragging = null },
            modifier = Modifier.semantics { contentDescription = tr("Длительность плавного перехода") },
        )
    }
    Spacer(Modifier.height(9.dp))
    SettingsCard(tr("Управление")) {
        Text(tr("Шаг перемотки с клавиатуры"), style = MaterialTheme.typography.titleSmall)
        OptionRow(PlaybackSettings.seekSteps.map { it to tr("{0} с", it) }, settings.seekStepSeconds) {
            model.setPlayback(settings.copy(seekStepSeconds = it))
        }
        SettingsSwitch(tr("Запоминать позицию"), tr("Сохранять текущий трек и позицию для следующего запуска."), settings.rememberPosition) {
            model.setPlayback(settings.copy(rememberPosition = it))
        }
    }
    Spacer(Modifier.height(9.dp))
    SettingsCard(tr("Таймер сна")) {
        val timerOn = state.sleepAt != null
        if (timerOn) Text(tr("Таймер включён"))
        OptionRow(listOf(15 to tr("15 мин"), 30 to tr("30 мин"), 60 to tr("1 час")), null, model::setSleep)
        if (timerOn) TextButton(onClick = { model.setSleep(null) }) { Text(tr("Отключить таймер")) }
    }
}

@Composable
private fun LyricsOptions(state: PlayerState, model: PlayerModel) {
    var confirmEmbed by remember { mutableStateOf(false) }
    val settings = state.playback
    SettingsCard(tr("Вид текста")) {
        org.toneshelf.library.LineOptions(state.shelf.reading, currentLocale.language == "ru", settings.lyricsFontSizeSp) { style ->
            model.updateShelf { it.copy(reading = style.copy(title = it.reading.title)) }
        }
        LyricsOptionSlider(
            label = tr("Размер текста"),
            value = settings.lyricsFontSizeSp,
            range = PlaybackSettings.lyricsFontSizes,
            format = { it.roundToInt().toString() },
        ) { model.setPlayback(settings.copy(lyricsFontSizeSp = it.roundToInt().toFloat())) }
        LyricsOptionSlider(
            label = tr("Непрозрачность соседних строк"),
            value = settings.lyricsInactiveOpacity,
            range = PlaybackSettings.lyricsOpacityRange,
            format = { "${(it * 100).roundToInt()}%" },
        ) { model.setPlayback(settings.copy(lyricsInactiveOpacity = it)) }
        Text(tr("Выравнивание строк"), style = MaterialTheme.typography.titleSmall)
        OptionRow(
            listOf(LyricsTextAlignment.LEFT to tr("Слева"), LyricsTextAlignment.CENTER to tr("По центру"), LyricsTextAlignment.RIGHT to tr("Справа")),
            settings.lyricsTextAlignment,
        ) { model.setPlayback(settings.copy(lyricsTextAlignment = it)) }
        Text(tr("Режим открытия"), style = MaterialTheme.typography.titleSmall)
        OptionRow(listOf(LyricsView.SYNCED to tr("Синхронный"), LyricsView.PLAIN to tr("Обычный")), settings.lyricsView) {
            model.setPlayback(settings.copy(lyricsView = it))
        }
        SettingsSwitch(tr("Автопрокрутка"), tr("Прокручивать текст к текущей строке."), settings.lyricsAutoScroll) {
            model.setPlayback(settings.copy(lyricsAutoScroll = it))
        }
        if (settings.lyricsAutoScroll) {
            Text(tr("Расположение активной строки"), style = MaterialTheme.typography.titleSmall)
            OptionRow(listOf(LyricsAnchor.TOP to tr("Сверху"), LyricsAnchor.CENTER to tr("По центру"), LyricsAnchor.BOTTOM to tr("Снизу")), settings.lyricsAnchor) {
                model.setPlayback(settings.copy(lyricsAnchor = it))
            }
        }
    }
    Spacer(Modifier.height(9.dp))
    SettingsCard(tr("Движение текста")) {
        SettingsSwitch(tr("Анимация строк"), tr("Плавная прокрутка и выделение текущей строки."), settings.lyricsMotion) {
            model.setPlayback(settings.copy(lyricsMotion = it))
        }
        SettingsSwitch(tr("Вращать диск в тексте"), tr("Вращает круглую обложку во время воспроизведения."), settings.lyricsSpinArtwork) {
            model.setPlayback(settings.copy(lyricsSpinArtwork = it))
        }
        SettingsSwitch(tr("Размытие соседних строк"), "", settings.lyricsBlur) {
            model.setPlayback(settings.copy(lyricsBlur = it))
        }
        if (settings.lyricsBlur) {
            LyricsOptionSlider(
                label = tr("Сила размытия"),
                value = settings.lyricsBlurStrength,
                range = PlaybackSettings.lyricsBlurAmounts,
                format = { String.format(Locale.ROOT, "%.1f", it) },
            ) { model.setPlayback(settings.copy(lyricsBlurStrength = it)) }
            SettingsSwitch(tr("Усиливать размытие вдали"), tr("Строки дальше от текущей размываются сильнее."), settings.lyricsDistanceBlur) {
                model.setPlayback(settings.copy(lyricsDistanceBlur = it))
            }
            if (settings.lyricsDistanceBlur) {
                val range = PlaybackSettings.lyricsBlurNearLineRange
                LyricsOptionSlider(
                    label = tr("Строк до усиления размытия"),
                    value = settings.lyricsBlurNearLines.toFloat(),
                    range = range.first.toFloat()..range.last.toFloat(),
                    format = { it.roundToInt().toString() },
                    steps = range.last - range.first - 1,
                ) { model.setPlayback(settings.copy(lyricsBlurNearLines = it.roundToInt())) }
            }
        }
    }
    Spacer(Modifier.height(9.dp))
    SettingsCard(tr("Источники текста")) {
        Text(tr("Если у трека есть встроенный текст или файл .lrc, плеер читает его с диска."),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        SettingsSwitch(tr("Поиск текстов в интернете"), tr("Плеер ищет текст для треков Яндекс Музыки автоматически. Для других треков поиск можно запустить вручную."),
            state.lyricsOnline, model::setLyricsOnline)
        if (state.lyricsOnline) {
            LyricsProvider.entries.forEach { provider ->
                SettingsSwitch(provider.label, "", provider in state.lyricsProviders) {
                    model.setLyricsProvider(provider, it)
                }
            }
        }
    }
    Spacer(Modifier.height(9.dp))
    SettingsCard(tr("Тексты в аудиофайлах")) {
        OutlinedButton(onClick = { confirmEmbed = true }, enabled = !state.lyricsWriting) {
            Text(tr("Разовая запись сохранённых текстов"))
        }
        state.lyricsWriteProgress?.let { (done, total) ->
            LinearProgressIndicator(
                progress = { done.toFloat() / total.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(tr("Файлы: {0} из {1}", done, total))
        }
    }
    if (confirmEmbed) {
        AlertDialog(
            onDismissRequest = { confirmEmbed = false },
            title = {
                pixelplayer.desktop.ui.MenuPresence()
                 Text(tr("Записать сохранённые тексты в файлы?")) },
            text = { Text(tr("Тексты из памяти плеера заменят встроенные тексты в поддерживаемых аудиофайлах.")) },
            confirmButton = {
                Button(onClick = { confirmEmbed = false; model.embedSavedLyrics() }) { Text(tr("Записать")) }
            },
            dismissButton = { TextButton(onClick = { confirmEmbed = false }) { Text(tr("Отмена")) } },
        )
    }
}

@Composable
private fun LyricsOptionSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, format: (Float) -> String,
    steps: Int = 0, commit: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Text(format(value), style = MaterialTheme.typography.labelLarge)
    }
    ExpressiveSlider(
        value = value,
        onValueChange = commit,
        valueRange = range,
        steps = steps,
        modifier = Modifier.semantics { contentDescription = label },
    )
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun <T> OptionRow(choices: List<Pair<T, String>>, selected: T, pick: (T) -> Unit) {
    if (choices.size in 2..4 && selected != null) {
        ConnectedChoices(choices.map { Choice(it.second) }, choices.indexOfFirst { it.first == selected }) { pick(choices[it].first) }
        return
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        choices.forEach { (value, label) -> Pill(label, value == selected, compact = true) { pick(value) } }
    }
}

private enum class OnlineSettingsTab {
    Soulseek, JioSaavn, Proxy;

    fun label() = if (this == Proxy) tr("Подключение") else name
}

@Composable
private fun OnlineProxyOptions(state: PlayerState, model: PlayerModel) {
    val revision = state.onlineServiceProxyRevision
    val saved = remember(revision) { state.onlineServiceProxy?.let(OnlineServiceProxy::parse)?.uri }
    val savedPassword = remember(revision) { model.storedOnlineProxyPassword() }
    var enabled by remember(revision) { mutableStateOf(state.useOnlineServiceProxy) }
    var scheme by remember(revision) { mutableStateOf(saved?.scheme?.lowercase() ?: "socks5") }
    var address by remember(revision) { mutableStateOf(saved?.host?.removeSurrounding("[", "]").orEmpty()) }
    var port by remember(revision) { mutableStateOf(saved?.port?.toString().orEmpty()) }
    var login by remember(revision) { mutableStateOf(state.onlineServiceProxyUsername) }
    var password by remember(revision) { mutableStateOf(savedPassword) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val draft = OnlineServiceProxy.fromFields(scheme, address, port, login, password)
    val blank = address.isBlank() && port.isBlank() && login.isBlank() && password.isEmpty()
    val changed = enabled != state.useOnlineServiceProxy || draft?.uri != saved ||
        login.trim() != state.onlineServiceProxyUsername || password != savedPassword
    SettingsCard(tr("Альтернативное подключение")) {
        SettingsSwitch(tr("Использовать прокси"), tr("Прокси применяется к Soulseek, JioSaavn и загрузке фото исполнителей из Deezer и Wikimedia."),
            enabled) { enabled = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("SOCKS5", scheme == "socks5") { scheme = "socks5" }
            Pill("HTTP", scheme == "http") { scheme = "http" }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsField(address, { address = it }, tr("Адрес"), Modifier.weight(1f), enabled = !saving, hint = "127.0.0.1")
            SettingsField(port, { port = it.filter(Char::isDigit).take(5) }, tr("Порт"), Modifier.width(110.dp),
                enabled = !saving, hint = if (scheme == "socks5") "1080" else "8080")
        }
        SettingsField(login, { login = it }, tr("Логин"), enabled = !saving)
        key(revision) {
            SettingsField(password, { password = it }, tr("Пароль"), enabled = !saving, secret = true,
                explanation = tr("Если прокси не требует входа, оставь логин и пароль пустыми."))
        }
        if (!blank && draft == null) {
            Text(tr("Проверь адрес, порт и данные для входа."), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
        }
        saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(enabled = !saving && (changed || blank && saved != null) && (draft != null || blank && !enabled), onClick = {
            saveError = null
            saving = true
            scope.launch {
                try {
                    model.setOnlineServiceProxy(enabled, draft)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    saveError = if (e is pixelplayer.desktop.platform.SecretStorageUnavailable)
                        e.message else tr("Не удалось сохранить настройки прокси.")
                } finally {
                    saving = false
                }
            }
        }) { Text(tr("Сохранить")) }
    }
}

@Composable
private fun SoulseekOptions(state: PlayerState, model: PlayerModel) {
    val account = state.soulseekUsername
    val transfer by model.soulseekDownload.collectAsState()
    var username by remember(account) { mutableStateOf(account.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun submit(action: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            try {
                action()
                password = ""
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: tr("Не удалось связаться с Soulseek. Попробуй ещё раз.")
            } finally {
                busy = false
            }
        }
    }

    SettingsCard(tr("Учётная запись")) {
        if (account != null) {
            Text(tr("Подключён аккаунт {0}", account), style = MaterialTheme.typography.titleSmall)
            SettingsSwitch(
                tr("Искать в Soulseek"),
                tr("Запросы из общего поиска также отправляются в сеть Soulseek."),
                state.soulseekSearch, model::setSoulseekSearch,
            )
        } else {
            Text(tr("Первый вход со свободным именем создаёт аккаунт Soulseek."),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SettingsField(username, { username = it }, tr("Имя пользователя"), enabled = !busy && transfer == null)
        SettingsField(password, { password = it }, tr("Пароль"), enabled = !busy && transfer == null, secret = true,
            explanation = tr("Soulseek передаёт пароль без шифрования. Используй отдельный пароль."))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy && transfer == null && username.isNotBlank() && password.isNotBlank(),
                onClick = { submit { model.connectSoulseek(username, password) } }) {
                Text(tr("Войти или создать аккаунт"))
            }
            if (account != null) {
                TextButton(enabled = !busy && transfer == null, onClick = { submit { model.disconnectSoulseek() } }) {
                    Text(tr("Отключить аккаунт"))
                }
            }
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun SoulseekDownloadOptions(state: PlayerState, model: PlayerModel) {
    val transfer by model.soulseekDownload.collectAsState()
    DownloadFolderOptions(state.soulseekDownloadFolder, tr("Выбери папку, чтобы скачивать треки из Soulseek."),
        transfer == null, model::setSoulseekDownloadFolder)
}

@Composable
private fun JioSaavnOptions(state: PlayerState, model: PlayerModel) {
    val transfer by model.jioSaavnDownload.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        SettingsCard("JioSaavn") {
            SettingsSwitch(tr("Искать в JioSaavn"), tr("Запросы из общего поиска отправляются в каталог JioSaavn."),
                state.jioSaavnSearch, model::setJioSaavnSearch)
            SettingsSwitch(tr("Обложки JioSaavn в поиске"), tr("Загружать обложки для найденных треков."),
                state.jioSaavnSearchArtwork, model::setJioSaavnSearchArtwork)
        }
        DownloadFolderOptions(state.jioSaavnDownloadFolder, tr("Выбери папку, чтобы скачивать треки из JioSaavn."),
            transfer == null, model::setJioSaavnDownloadFolder)
    }
}

@Composable
private fun DownloadFolderOptions(folder: String?, hint: String, enabled: Boolean, change: (Path?) -> Unit) {
    val title = tr("Папка загрузок")
    SettingsCard(title) {
        Text(folder ?: hint,
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(enabled = enabled, onClick = {
                choosePath(title, JFileChooser.DIRECTORIES_ONLY)?.let(change)
            }) { Text(tr("Выбрать папку")) }
            if (folder != null) {
                TextButton(enabled = enabled, onClick = { change(null) }) {
                    Text(tr("Сбросить"))
                }
            }
        }
    }
}

@Composable
internal fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.animateContentSize(spatialMotion(LocalPixelMotion.current)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
internal fun SettingsSwitch(title: String, body: String, checked: Boolean, change: (Boolean) -> Unit) {
    val source = remember { MutableInteractionSource() }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).tonalStateLayer(source)
        .toggleable(checked, interactionSource = source, indication = null, role = Role.Switch, onValueChange = change)
        .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (body.isNotEmpty()) Text(body, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        SettingsThumb(checked)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsThumb(checked: Boolean) {
    val motion = LocalPixelMotion.current
    val base = MaterialTheme.motionScheme
    val scheme = remember(base, motion) {
        object : MotionScheme by base {
            override fun <T> fastSpatialSpec(): FiniteAnimationSpec<T> = if (motion) tween(180) else snap()
        }
    }
    MaterialTheme(motionScheme = scheme) {
        Switch(checked, onCheckedChange = null,
            thumbContent = if (checked) ({ PixelIcon(Glyph.Check, null, Modifier.size(16.dp)) }) else null)
    }
}

@Composable
private fun ServerDialog(model: PlayerModel, initialKind: ServerKind, dismiss: () -> Unit) {
    var kind by remember { mutableStateOf(initialKind) }
    var address by remember { mutableStateOf("") }
    var login by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = dismiss, title = {
            pixelplayer.desktop.ui.MenuPresence()
             Text(tr("Подключение к серверу")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill("Navidrome / Subsonic", kind == ServerKind.SUBSONIC, compact = true) { kind = ServerKind.SUBSONIC }
                    Pill("Jellyfin", kind == ServerKind.JELLYFIN, compact = true) { kind = ServerKind.JELLYFIN }
                }
                SettingsField(address, { address = it }, tr("Адрес сервера"), hint = "https://music.example")
                SettingsField(login, { login = it }, tr("Имя пользователя"))
                SettingsField(password, { password = it }, tr("Пароль"), secret = true)
            }
        },
        confirmButton = {
            Button(
                enabled = address.isNotBlank() && login.isNotBlank() && password.isNotEmpty(),
                onClick = { model.connectServer(kind, address.trim(), login.trim(), password); dismiss() },
            ) { Text(tr("Подключить")) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(tr("Отмена")) } },
    )
}

@Composable
internal fun AudioOutputModeCard(model: PlayerModel) {
    val outputs by model.audioOutputs.collectAsState()
    SettingsCard(tr("Режим вывода звука")) {
        OptionRow(listOf(false to tr("Общий WASAPI"), true to tr("Эксклюзивный WASAPI")),
            outputs.exclusiveRequested, model::setExclusiveAudioOutput)
        Text(tr("Эксклюзивный режим обходит общий микшер Windows и может занять устройство. Плеер выводит PCM 48 кГц, 16 бит."),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        outputs.exclusiveFallbackMessage()?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.tertiary)
            TextButton(onClick = { model.setExclusiveAudioOutput(true) }) { Text(tr("Повторить подключение")) }
        }
        if (outputs.exclusiveActive == true) {
            Text(tr("Эксклюзивный WASAPI активен."), color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun EqualizerOptions(state: PlayerState, model: PlayerModel) {
    val effects = state.effects
    val outputs by model.audioOutputs.collectAsState()
    val showDeviceSound = outputs.devices.isNotEmpty() || state.separateSound
    if (showDeviceSound) SettingsCard(tr("Звук по устройствам")) {
        val device = outputs.devices.find { it.id == (outputs.activeId ?: outputs.targetId) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AudioOutputPicker(model, MaterialTheme.colorScheme.primary)
            Text(device?.name ?: tr("Системное устройство"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text("${(state.volume * 100).roundToInt()}%", color = MaterialTheme.colorScheme.primary)
        }
        SettingsSwitch(tr("Отдельное звучание"),
            tr("При смене выхода возвращать его громкость, эквалайзер и эффекты. Громкость может увеличиться."),
            state.separateSound, model::setSeparateSound)
    }
    if (showDeviceSound) Spacer(Modifier.height(9.dp))
    val bands = listOf(tr("31 Гц"), tr("62 Гц"), tr("125 Гц"), tr("250 Гц"), tr("500 Гц"), tr("1 кГц"), tr("2 кГц"), tr("4 кГц"), tr("8 кГц"), tr("16 кГц"))
    val levels = List(bands.size) { effects.bandLevelsDb.getOrElse(it) { 0 } }
    SettingsCard(tr("Десять полос")) {
        org.toneshelf.library.SoundCompare(tr("Удерживай для сравнения"), tr("Без эффектов"), tr("Отменить"),
            state.undoEffects != null, model::compareSound, model::undoSound)
        state.activePlaylist?.let { state.shelf.playlistPresets[it.toString()] }?.let { name ->
            val preset = EqualizerPreset.entries.find { it.name == name }
            if (preset != null) Text(tr("Пресет плейлиста · {0}", preset.label), color = MaterialTheme.colorScheme.primary)
        }
        SettingsSwitch(tr("Эквалайзер"), "", effects.equalizerEnabled) { model.setEffects(effects.copy(equalizerEnabled = it)) }
        if (effects.equalizerEnabled) {
            val matchingPreset = EqualizerPreset.entries.find { it.bandLevels == levels }
            Text(if (matchingPreset == null) tr("Свои настройки") else tr("Готовые пресеты"), style = MaterialTheme.typography.titleSmall)
            OptionRow(EqualizerPreset.entries.map { it to it.label }, matchingPreset) { preset ->
                if (preset != null) model.setEffects(effects.copy(bandLevelsDb = preset.bandLevels))
            }
            org.toneshelf.library.SoundCurve(levels, true) { band, gain ->
                if (levels[band] != gain) model.setEffects(effects.copy(bandLevelsDb = levels.toMutableList().apply { set(band, gain) }), bands[band])
            }
            Text(tr("Перетяни точку или нажми дважды для сброса полосы."), style = MaterialTheme.typography.bodySmall)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val rows = if (maxWidth >= 680.dp) 5 else bands.size
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    bands.indices.chunked(rows).forEach { group ->
                        Column(Modifier.weight(1f)) {
                            group.forEach { index ->
                                EffectSlider(bands[index], levels[index], -15..15, tr(" дБ")) { gain ->
                                    model.setEffects(effects.copy(bandLevelsDb = levels.toMutableList().apply { set(index, gain) }), bands[index])
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(9.dp))
    SettingsCard(tr("Звуковые эффекты")) {
        SettingsSwitch(tr("Усиление баса"), "", effects.bassBoostEnabled) { model.setEffects(effects.copy(bassBoostEnabled = it)) }
        if (effects.bassBoostEnabled) EffectSlider(tr("Бас"), effects.bassBoostStrength / 10, 0..100, "%") {
            model.setEffects(effects.copy(bassBoostStrength = it * 10))
        }
        SettingsSwitch(tr("Расширение стерео"), "", effects.virtualizerEnabled) { model.setEffects(effects.copy(virtualizerEnabled = it)) }
        if (effects.virtualizerEnabled) EffectSlider(tr("Стерео"), effects.virtualizerStrength / 10, 0..100, "%") {
            model.setEffects(effects.copy(virtualizerStrength = it * 10))
        }
        SettingsSwitch(tr("Усиление громкости"), "", effects.loudnessEnabled) { model.setEffects(effects.copy(loudnessEnabled = it)) }
        if (effects.loudnessEnabled) EffectSlider(tr("Усиление"), effects.loudnessGainMb / 100, 0..10, tr(" дБ")) {
            model.setEffects(effects.copy(loudnessGainMb = it * 100))
        }
    }
}

@Composable
private fun EffectSlider(label: String, value: Int, limits: IntRange, unit: String, change: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val source = remember { MutableInteractionSource() }
        val dragging by source.collectIsDraggedAsState()
        val scale by animateFloatAsState(if (dragging) 1.12f else 1f, spatialMotion(LocalPixelMotion.current), label = "Gain")
        Text(label, Modifier.width(78.dp), style = MaterialTheme.typography.bodySmall)
        ExpressiveSlider(
            value.toFloat(), { next -> next.roundToInt().takeIf { it != value }?.let(change) },
            Modifier.weight(1f).semantics { contentDescription = label },
            valueRange = limits.first.toFloat()..limits.last.toFloat(), source = source,
        )
        Surface(Modifier.padding(start = 6.dp).width(62.dp).graphicsLayer { scaleX = scale; scaleY = scale }, shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer) {
            Text("$value$unit", Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.labelMedium,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

@Composable
internal fun TrackEditor(track: Track, model: PlayerModel, dismiss: () -> Unit) {
    var title by remember(track.path) { mutableStateOf(track.title) }
    var artist by remember(track.path) { mutableStateOf(track.artist) }
    var album by remember(track.path) { mutableStateOf(track.album) }
    var albumArtist by remember(track.path) { mutableStateOf(track.albumArtist) }
    var genre by remember(track.path) { mutableStateOf(track.genre) }
    var year by remember(track.path) { mutableStateOf(track.year) }
    var number by remember(track.path) { mutableStateOf(track.number.takeIf { it > 0 }?.toString().orEmpty()) }
    var disc by remember(track.path) { mutableStateOf(track.disc.takeIf { it > 0 }?.toString().orEmpty()) }
    var composer by remember(track.path) { mutableStateOf(track.composer) }
    var comment by remember(track.path) { mutableStateOf(track.comment) }
    var picture by remember(track.path) { mutableStateOf<Path?>(null) }
    var removePicture by remember(track.path) { mutableStateOf(false) }
    val original = rememberArtwork(model, track, size = ArtworkSize.THUMBNAIL)
    val preview = key(track.path, picture, removePicture) {
        produceState<Pair<Boolean, CoverData?>>(false to null) {
            val selected = picture
            val cover = runInterruptible(Dispatchers.IO) {
                val bytes = runCatching {
                    if (selected != null) {
                        Files.newInputStream(selected).use { it.readNBytes(MAX_ARTWORK_BYTES + 1) }
                            .takeIf { it.size <= MAX_ARTWORK_BYTES }
                    } else if (removePicture) readFolderArtwork(Path.of(track.path)) else null
                }.getOrNull()
                bytes?.let { decodeCover(it, ArtworkSize.THUMBNAIL) }
            }
            value = true to cover
        }
    }
    var metadataMatches by remember(track.path) { mutableStateOf<List<MusicBrainzMatch>?>(null) }
    var metadataError by remember(track.path) { mutableStateOf<String?>(null) }
    var retryAt by remember(track.path) { mutableStateOf<Instant?>(null) }
    var retrySeconds by remember(track.path) { mutableStateOf(0L) }
    var metadataLoading by remember(track.path) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(retryAt) {
        val until = retryAt ?: return@LaunchedEffect
        while (true) {
            val remaining = Duration.between(Instant.now(), until)
            retrySeconds = if (remaining.isNegative) 0 else remaining.seconds + if (remaining.nano > 0) 1 else 0
            if (retrySeconds == 0L) break
            delay(1000)
        }
    }
    fun lookup() {
        if (metadataLoading || retrySeconds > 0L) return
        metadataLoading = true
        metadataError = null
        metadataMatches = null
        val searchTitle = title.trim()
        val searchArtist = artist.trim()
        val searchAlbum = album.trim()
        scope.launch {
            try {
                metadataMatches = runInterruptible(Dispatchers.IO) {
                    MusicBrainz.lookup(searchTitle, searchArtist, searchAlbum, track.durationMs)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: MusicBrainzUnavailable) {
                retryAt = e.retryAt
                retrySeconds = Duration.between(Instant.now(), e.retryAt).seconds.coerceAtLeast(0L) + 1
                metadataError = e.message
            } catch (e: Exception) {
                metadataError = e.message ?: tr("Не удалось выполнить поиск в MusicBrainz.")
            } finally {
                metadataLoading = false
            }
        }
    }
    AlertDialog(
        onDismissRequest = dismiss, title = {
            pixelplayer.desktop.ui.MenuPresence()
             Text(tr("Теги трека")) },
        text = {
            Column(Modifier.heightIn(max = 550.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(shape = SoftCorner, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Cover(if (picture != null || removePicture) preview.value.second else original,
                            Modifier.size(100.dp).semantics { contentDescription = tr("Предпросмотр обложки") }, track = track)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(title.ifBlank { track.title }, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Text(picture?.fileName?.toString() ?: artist, style = MaterialTheme.typography.bodySmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (picture != null && preview.value.first && preview.value.second == null) {
                                Text(tr("Не удалось открыть выбранное изображение."),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Pill(tr("Выбрать обложку"), picture != null, compact = true) {
                                    choosePath(tr("Изображение обложки"),
                                        filter = FileNameExtensionFilter(tr("Изображения"), "png", "jpg", "jpeg"))?.let {
                                        picture = it
                                        removePicture = false
                                    }
                                }
                                if (picture != null || removePicture) {
                                    Pill(tr("Сбросить"), false, compact = true) {
                                        picture = null
                                        removePicture = false
                                    }
                                } else {
                                    Pill(tr("Убрать обложку"), false, compact = true) { removePicture = true }
                                }
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (removePicture) Text(tr("Встроенная обложка будет удалена."), style = MaterialTheme.typography.bodySmall)
                    SettingsCard(tr("Трек")) {
                        SettingsField(title, { title = it }, tr("Название"))
                        SettingsField(artist, { artist = it }, tr("Исполнитель"))
                    }
                    SettingsCard(tr("Альбом")) {
                        SettingsField(album, { album = it }, tr("Альбом"))
                        SettingsField(albumArtist, { albumArtist = it }, tr("Исполнитель альбома"))
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            SettingsField(year, { year = it }, tr("Год"), Modifier.weight(1f))
                            SettingsField(number, { number = it.filter(Char::isDigit).take(4) }, tr("Дорожка"), Modifier.weight(1f))
                            SettingsField(disc, { disc = it.filter(Char::isDigit).take(4) }, tr("Диск"), Modifier.weight(1f))
                        }
                    }
                    SettingsCard(tr("Дополнительно")) {
                        SettingsField(genre, { genre = it }, tr("Жанр"))
                        SettingsField(composer, { composer = it }, tr("Композитор"))
                        SettingsField(comment, { comment = it }, tr("Комментарий"), multiline = true)
                    }
                    TextButton(
                        onClick = ::lookup,
                        enabled = !metadataLoading && retrySeconds == 0L && title.isNotBlank() && artist.isNotBlank(),
                    ) {
                        Text(when {
                            metadataLoading -> tr("Поиск в MusicBrainz…")
                            retrySeconds > 0L -> tr("Можно повторить через {0} с", retrySeconds)
                            else -> tr("Поиск в MusicBrainz")
                        })
                    }
                    metadataError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    metadataMatches?.let { matches ->
                        if (matches.isEmpty()) Text(tr("Совпадений в MusicBrainz нет"), style = MaterialTheme.typography.bodySmall)
                        matches.take(6).forEach { match ->
                            TextButton(onClick = {
                                model.applyMetadataMatch(track, match)
                                dismiss()
                            }) { Text(listOf(match.title, match.artist, match.album).filter(String::isNotBlank).joinToString(" · ")) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = title.isNotBlank() && (picture == null || preview.value.second != null), onClick = {
                // An older index can show an empty album artist even when the FLAC has an ALBUM_ARTIST tag.
                val changedAlbumArtist = albumArtist.trim().takeUnless { it == track.albumArtist }
                model.updateTags(track, TrackEdits(title.trim(), artist.trim(), album.trim(), genre.trim(), disc.toIntOrNull() ?: 0,
                    number.toIntOrNull() ?: 0, changedAlbumArtist, year.trim(), composer.trim(), comment.trim(), picture, removePicture))
                dismiss()
            }) { Text(tr("Сохранить")) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(tr("Отмена")) } },
    )
}
