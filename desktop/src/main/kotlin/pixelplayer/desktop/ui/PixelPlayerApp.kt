package pixelplayer.desktop.ui

import androidx.compose.animation.*
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.i18n.currentLocale
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sun.jna.Platform
import java.awt.Frame
import java.nio.file.Path
import java.util.Locale
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import pixelplayer.desktop.BuildInfo
import pixelplayer.desktop.ArtworkQuality
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.PlayerAlignment
import pixelplayer.desktop.SettingsSection
import pixelplayer.desktop.update.UpdateController
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.artistCredits
import pixelplayer.desktop.online.VkMusicAccount
import pixelplayer.desktop.platform.chooseLinuxPath

private enum class Page(private val sourceLabel: String, val glyph: Glyph) {
    Home("Главная", Glyph.Home), Search("Поиск", Glyph.Search), Library("Медиатека", Glyph.Library),
    Stats("Статистика", Glyph.Stats), VkMusic("VK Music", Glyph.Music), Settings("Настройки", Glyph.Settings);

    val label: String get() = tr(sourceLabel)
}
internal enum class Stage { Now, Lyrics, Queue }

private data class PageEntry(
    val page: Page,
    val key: String = page.name,
    val library: LibraryDestination = LibraryDestination.Section(),
    val returnToPlayer: Boolean = false,
)

@Composable
internal fun PixelPlayerApp(
    model: PlayerModel,
    updates: UpdateController,
    profileDirectory: Path,
    onInstallerStarted: (ProcessBuilder?) -> Unit,
    fullscreen: Boolean = false,
    showUpdateNotice: Boolean = true,
    onExitFullscreen: () -> Unit = {},
    navigationEvents: Flow<Int> = emptyFlow(),
    logo: Painter? = null,
    onMinimizeToTray: (() -> Unit)? = null,
    onStartupPrepared: () -> Unit,
) {
    val state by model.state.collectAsState()
    val vkMusic = remember(profileDirectory) { VkMusicAccount(profileDirectory) }
    val vkProfile by vkMusic.profile.collectAsState()
    SideEffect { model.attachVkMusic(vkMusic) }
    LaunchedEffect(vkMusic) { vkMusic.checkBrowserInstallation() }
    // тихое восстановление VK-сессии по сохранённым кукам (без окна и QR) —
    // ровно одна попытка за запуск, чтобы «Отключить» не превращался в мгновенный релогин
    var vkRestoreAttempted by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!vkRestoreAttempted && vkProfile == null) {
            vkRestoreAttempted = true
            runCatching { vkMusic.restoreSession() }
        }
    }
    val updateNotice by updates.notice.collectAsState()
    var backStack by remember { mutableStateOf(listOf(PageEntry(Page.Home))) }
    var forwardStack by remember { mutableStateOf<List<PageEntry>>(emptyList()) }
    val page = backStack.last()
    var startupPage by remember { mutableStateOf<PageEntry?>(null) }
    var startupStage by remember { mutableStateOf<Stage?>(null) }
    var startupFullscreen by remember { mutableStateOf(false) }
    var startupPrepared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        suspend fun drawFrames() { repeat(3) { withFrameNanos { } } }
        drawFrames()
        if (!fullscreen && model.state.value.current != null) {
            startupFullscreen = true
            drawFrames()
            startupFullscreen = false
            startupStage = Stage.Lyrics
            drawFrames()
            startupStage = Stage.Queue
            drawFrames()
            startupStage = null
        }
        for (destination in listOf(Page.Library, Page.Search, Page.Stats, Page.Settings)) {
            startupPage = PageEntry(destination, "startup-${destination.name}")
            drawFrames()
            if (destination == Page.Library && model.state.value.tracks.isNotEmpty()) {
                for (tab in listOf(LibraryTab.Albums, LibraryTab.Artists, LibraryTab.Playlists, LibraryTab.Genres)) {
                    startupPage = PageEntry(destination, "startup-${tab.name}", LibraryDestination.Section(tab))
                    drawFrames()
                }
            }
        }
        startupPage = null
        drawFrames()
        startupPrepared = true
        onStartupPrepared()
    }
    var nextRoute by remember { mutableIntStateOf(0) }
    val pageState = rememberSaveableStateHolder()
    var stage by remember { mutableStateOf(Stage.Now) }
    var playerOnly by remember { mutableStateOf(false) }
    var windowUsesDock by remember { mutableStateOf(false) }
    val showLargeCover = fullscreen || startupFullscreen || startupStage != null || playerOnly || windowUsesDock
    val cover = rememberArtwork(model, state.current, revision = state.artworkRevision,
        quality = ArtworkQuality.ORIGINAL,
        size = if (showLargeCover) ArtworkSize.HERO else ArtworkSize.THUMBNAIL)
    var editTrack by remember { mutableStateOf<Track?>(null) }
    var settingsReset by remember { mutableIntStateOf(0) }
    var settingsStart by remember { mutableStateOf<SettingsSection?>(null) }
    val searchFocus = remember { FocusRequester() }
    fun push(entry: PageEntry) {
        forwardStack.forEach { pageState.removeState(it.key) }
        forwardStack = emptyList()
        val entries = backStack + entry
        val retained = entries.takeLast(48)
        entries.take(entries.size - retained.size).forEach { pageState.removeState(it.key) }
        backStack = retained
    }
    fun selectPage(destination: Page) {
        if (destination == Page.Settings) {
            settingsStart = null
            settingsReset++
        }
        val sameTopLevel = page.page == destination && (destination != Page.Library ||
            page.library is LibraryDestination.Section)
        if (!sameTopLevel) push(PageEntry(destination, destination.name + "-" + nextRoute++))
        playerOnly = false
    }
    fun openLibrary(destination: LibraryDestination) {
        if (page.page == Page.Library && page.library == destination) {
            playerOnly = false
            return
        }
        push(PageEntry(Page.Library, "library-" + nextRoute++, destination, playerOnly))
        playerOnly = false
    }
    fun back() {
        if (fullscreen) {
            onExitFullscreen()
        } else if (playerOnly) {
            playerOnly = false
        } else if (backStack.size > 1) {
            forwardStack = forwardStack + backStack.last()
            backStack = backStack.dropLast(1)
            playerOnly = page.returnToPlayer
        }
    }
    fun forward() {
        val next = forwardStack.lastOrNull() ?: return
        forwardStack = forwardStack.dropLast(1)
        backStack = backStack + next
        playerOnly = false
    }
    val navigateBack by rememberUpdatedState(::back)
    val navigateForward by rememberUpdatedState(::forward)
    LaunchedEffect(navigationEvents) {
        navigationEvents.collect { direction -> if (direction < 0) navigateBack() else if (direction > 0) navigateForward() }
    }
    val grouping = model.libraryGroups
    val current = state.current
    val currentAlbum = current?.let { grouping.albumByPath[it.path] }?.let { LibraryDestination.Album(it) }
    val currentArtists = remember(current, grouping) {
        current?.artistCredits().orEmpty().mapNotNull { name ->
            val key = name.lowercase(Locale.ROOT)
            grouping.artists.firstOrNull { it.key == key }?.let { ArtistOption(it.name, key) }
        }
    }

    LaunchedEffect(state.notice, state.error) {
        if (state.notice != null || state.error != null) {
            delay(if (state.error == null) 4_000 else 6_000)
            model.dismissError()
        }
    }

    val animated = state.appearance.animations
    CompositionLocalProvider(
        LocalArtworkRevision provides state.artworkRevision,
        LocalArtworkQuality provides state.appearance.artworkQuality,
        LocalDownloadedPaths provides state.downloadedPaths,
        LocalPixelMotion provides (animated && startupPrepared),
    ) {
        if (fullscreen || startupFullscreen) {
            PixelTheme(true, cover?.hue.takeIf { state.appearance.albumColors }, state.appearance.activeCustomAccentRgb) {
                Box(Modifier.fillMaxSize()) {
                    ImmersivePlayer(state, model, cover, onExitFullscreen)
                    PlayerNotice(state, model)
                }
            }
            return@CompositionLocalProvider
        }
        PixelTheme(state.dark, cover?.hue.takeIf { state.appearance.albumColors }, state.appearance.activeCustomAccentRgb) {
        Surface(
            Modifier.fillMaxSize().onPreviewKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when {
                    it.isCtrlPressed && it.key == Key.F -> { selectPage(Page.Search); true }
                    it.isCtrlPressed && it.key == Key.O -> { selectAudio()?.let(model::openFile); true }
                    (it.key == Key.Escape || (it.isAltPressed && it.key == Key.DirectionLeft)) &&
                        (playerOnly || backStack.size > 1) -> { back(); true }
                    it.isAltPressed && it.key == Key.DirectionRight && forwardStack.isNotEmpty() -> { forward(); true }
                    else -> false
                }
            },
            color = MaterialTheme.colorScheme.background,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val wide = isDockedPlayer(maxWidth.value, maxHeight.value)
                SideEffect { windowUsesDock = wide }
                val compact = maxWidth < 850.dp
                val expansion by animateFloatAsState(
                    if (playerOnly) 1f else 0f, spatialMotion(animated), label = "Expand player",
                )
                val showStage = wide || startupStage != null || playerOnly || expansion > .01f
                val dockSide by animateFloatAsState(
                    if (state.appearance.playerOnLeft) 1f else 0f, spatialMotion(animated), label = "Side of player",
                )
                val dockScale by animateFloatAsState(
                    state.appearance.playerHeightPercent / 100f,
                    spatialMotion(animated), label = "Dock height",
                )
                Column(Modifier.fillMaxSize().padding(horizontal = if (maxWidth < 750.dp) 15.dp else 24.dp)) {
                    Header(
                        page.page, ::selectPage, compact, playerOnly, { playerOnly = !playerOnly },
                        state.busy, state.serverBusy, state.serverSyncError, state.serverNeedsLogin, {
                            if (state.serverNeedsLogin) {
                                selectPage(Page.Settings)
                                settingsStart = SettingsSection.LIBRARY
                            } else model.retryServerSync()
                        }, logo, onMinimizeToTray, vkProfile != null,
                    )
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(bottom = 12.dp).clipToBounds()) {
                        val stageSpace = maxWidth
                        val stageHeight = maxHeight
                        val dockedWidth = (stageSpace * .33f).coerceIn(310.dp, 438.dp)
                        val fullWidth = stageSpace.coerceAtMost(1130.dp)
                        val startWidth = if (wide) dockedWidth else (fullWidth * .92f)
                        val factor = if (startupStage != null) 1f else expansion.coerceIn(-.035f, 1.035f)
                        val panelWidth = (startWidth + (fullWidth - startWidth) * factor).coerceIn(0.dp, stageSpace)
                        val side = dockSide.coerceIn(0f, 1f)
                        val startX = if (wide) (stageSpace - dockedWidth) * (1f - side) else (stageSpace - startWidth) / 2f
                        val fullX = (stageSpace - fullWidth) / 2f
                        val panelX = (startX + (fullX - startX) * factor).coerceIn(0.dp, stageSpace - panelWidth)
                        val capsuleHeight = PlaybackCapsuleHeight + PlaybackCapsuleGap
                        val dockedHeight = dockedPlayerHeight(
                            (stageHeight - capsuleHeight).coerceAtLeast(0.dp).value,
                            dockedWidth.value, current != null, dockScale,
                        ).dp + capsuleHeight
                        val initialHeight = if (wide) dockedHeight else stageHeight
                        val panelHeight = (initialHeight + (stageHeight - initialHeight) * factor).coerceIn(0.dp, stageHeight)
                        val panelY = when (state.appearance.playerAlignment) {
                            PlayerAlignment.TOP -> 0.dp
                            PlayerAlignment.CENTER -> (stageHeight - panelHeight) / 2f
                            PlayerAlignment.BOTTOM -> stageHeight - panelHeight
                        }
                        val pageWidth = if (wide) stageSpace - dockedWidth - 20.dp else stageSpace
                        ContentVisibility(
                            !playerOnly,
                            modifier = Modifier.offset(x = if (wide) (dockedWidth + 20.dp) * side else 0.dp)
                                .width(pageWidth).fillMaxHeight(),
                            enter = routeEnter(animated && startupPrepared), exit = routeExit(animated && startupPrepared),
                        ) {
                            AnimatedContent(
                                startupPage ?: page, modifier = Modifier.fillMaxSize(),
                                transitionSpec = {
                                    routeEnter(animated && startupPrepared) togetherWith routeExit(animated && startupPrepared)
                                },
                                label = "Page",
                                contentKey = { it.key },
                            ) { selected ->
                                pageState.SaveableStateProvider(selected.key) {
                                    Box(Modifier.fillMaxSize().clipToBounds()) {
                                        when (selected.page) {
                                            Page.Home -> HomePage(state, model, { selectPage(Page.Library) }, { selectPage(Page.Settings) }, { editTrack = it }, openLibrary = ::openLibrary)
                                            Page.Search -> SearchPage(state, model, searchFocus, { editTrack = it }, ::openLibrary,
                                                autofocus = startupPrepared)
                                            Page.Library -> LibraryPage(state, model, { editTrack = it }, selected.library, ::openLibrary, ::back)
                                            Page.Stats -> ListeningInsightsPage(state, model, ::openLibrary)
                                            Page.VkMusic -> VkMusicPage(vkMusic, model, state) { selectPage(Page.Settings) }
                                            Page.Settings -> SettingsPage(state, model, updates, onInstallerStarted,
                                                resetKey = settingsReset, initialSection = settingsStart,
                                                vkMusic = vkMusic, openVkMusic = { selectPage(Page.VkMusic) },
                                                openOfflinePlaylist = { openLibrary(LibraryDestination.OfflinePlaylist(it)) })
                                        }
                                    }
                                }
                            }
                        }
                        ContentVisibility(
                            showStage,
                            modifier = Modifier.offset(x = panelX, y = panelY).width(panelWidth).height(panelHeight),
                            enter = routeEnter(animated && startupPrepared), exit = routeExit(animated && startupPrepared),
                        ) {
                            PlayerStage(
                                state, model, cover, startupStage ?: stage, { stage = it }, { editTrack = it },
                                openAlbum = currentAlbum?.let { album -> { openLibrary(album) } },
                                artists = currentArtists,
                                openArtist = { key -> openLibrary(LibraryDestination.Artist(key)) },
                            )
                        }
                    }
                    ContentVisibility(
                        !wide && !playerOnly && state.current != null,
                        enter = if (animated) expandVertically(spatialMotion(true)) + fadeIn() else EnterTransition.None,
                        exit = if (animated) shrinkVertically(spatialMotion(true)) + fadeOut() else ExitTransition.None,
                    ) {
                        MiniPlayer(
                            state, model, cover, { playerOnly = true },
                            openAlbum = currentAlbum?.let { album -> { openLibrary(album) } },
                            artists = currentArtists,
                            openArtist = { key -> openLibrary(LibraryDestination.Artist(key)) },
                        )
                    }
                }
                PlayerNotice(state, model)
            }
        }
            editTrack?.let { track -> TrackEditor(track, model) { editTrack = null } }
            updateNotice?.takeIf { showUpdateNotice && state.notifyUpdatesAtStartup }?.let { release ->
                AlertDialog(
                    onDismissRequest = updates::dismissNotice,
                    icon = { PixelIcon(Glyph.Download, null) },
                    title = { Text(tr("Доступна версия {0}", release.version)) },
                    text = { Text(tr(if (updates.linuxFormat == null) {
                        "Открой обновления, чтобы посмотреть изменения и скачать установщик."
                    } else "Открой обновления, чтобы посмотреть изменения и скачать новую версию.")) },
                    confirmButton = {
                        FilledTonalButton(onClick = {
                            updates.dismissNotice()
                            selectPage(Page.Settings)
                            settingsStart = SettingsSection.ABOUT
                        }) { Text(tr("Открыть обновления")) }
                    },
                    dismissButton = {
                        TextButton(onClick = updates::dismissNotice) { Text(tr("Позже")) }
                    },
                )
            }
        }
    }
}

@Composable
private fun BoxScope.PlayerNotice(state: PlayerState, model: PlayerModel) {
    val message = state.error?.let { it to true } ?: state.notice?.let { it to false }
    val animated = LocalPixelMotion.current
    AnimatedContent(
        targetState = message,
        modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 18.dp)
            .widthIn(max = 470.dp),
        transitionSpec = { (routeEnter(animated) togetherWith routeExit(animated)).using(null) },
        label = "Player notice",
    ) { notice ->
        if (notice != null) {
            val (text, error) = notice
            val colors = MaterialTheme.colorScheme
            Surface(
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                shape = RoundedCornerShape(22.dp),
                color = if (error) colors.errorContainer else colors.surfaceContainerHigh,
                contentColor = if (error) colors.onErrorContainer else colors.onSurface,
                shadowElevation = 6.dp,
            ) {
                Row(
                    Modifier.padding(start = 11.dp, end = 4.dp, top = 3.dp, bottom = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(26.dp).clip(CircleShape).clearAndSetSemantics {}
                            .background(if (error) colors.error else colors.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (error) Text("!", color = colors.onError, style = MaterialTheme.typography.titleSmall)
                        else PixelIcon(Glyph.Check, null, Modifier.size(16.dp), colors.onPrimaryContainer)
                    }
                    Text(text, Modifier.weight(1f, fill = false).padding(vertical = 6.dp),
                        style = MaterialTheme.typography.bodyMedium)
                    IconButton(onClick = model::dismissError, modifier = Modifier.size(40.dp)) {
                        PixelIcon(Glyph.Close, tr("Закрыть"), Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ContentVisibility(
    visible: Boolean,
    modifier: Modifier = Modifier,
    enter: EnterTransition,
    exit: ExitTransition,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    AnimatedVisibility(visible, modifier, enter, exit, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Header(
    activePage: Page,
    onPage: (Page) -> Unit,
    compact: Boolean,
    playerOnly: Boolean,
    openPlayer: () -> Unit,
    busy: Boolean,
    serverBusy: Boolean,
    serverError: String?,
    serverNeedsLogin: Boolean,
    retryServer: () -> Unit,
    logo: Painter?,
    onMinimizeToTray: (() -> Unit)?,
    showVkMusic: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalPixelMotion.current
    Row(Modifier.fillMaxWidth().height(if (compact) 60.dp else 68.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            if (logo != null) {
                Image(logo, contentDescription = null, modifier = Modifier.size(37.dp))
            }
            if (!compact) {
                Text(BuildInfo.NAME, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(
            Modifier.clip(CircleShape).background(colors.surfaceContainer)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Page.entries.filter { it != Page.VkMusic || showVkMusic }.forEach { page ->
                val selected = activePage == page && !playerOnly
                val interaction = remember { MutableInteractionSource() }
                val container by animateColorAsState(
                    if (selected) colors.primary else colors.primary.copy(alpha = 0f), spatialMotion(motion), label = "Selected tab",
                )
                val color by animateColorAsState(
                    if (selected) colors.onPrimary else colors.onSurfaceVariant, spatialMotion(motion), label = "Tab text",
                )
                Row(
                    Modifier.height(40.dp).pressMotion(interaction).clip(CircleShape).background(container)
                        .clickable(interactionSource = interaction, indication = LocalIndication.current, onClickLabel = page.label) { onPage(page) }
                        .padding(horizontal = if (compact) 11.dp else 13.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    PixelIcon(page.glyph, if (compact) page.label else null, Modifier.size(17.dp), color)
                    if (!compact) Text(page.label, color = color, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            if (serverBusy) {
                val label = tr("Обновление серверной медиатеки")
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        Modifier.size(20.dp).semantics { contentDescription = label },
                        strokeWidth = 2.dp,
                    )
                }
            } else if (serverError != null) {
                val retryLabel = tr(if (serverNeedsLogin) "Войти снова" else "Повторить обновление серверной медиатеки")
                TooltipBox(
                    positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
                    tooltip = { PlainTooltip { Text("$serverError $retryLabel") } },
                    state = rememberTooltipState(),
                ) {
                    ToolIcon(Glyph.Info, "$serverError $retryLabel", tint = colors.error, onClick = retryServer)
                }
            }
            if (onMinimizeToTray != null && !compact) {
                ToolIcon(Glyph.Tray, tr("Свернуть в трей (Ctrl+M)"), onClick = onMinimizeToTray)
            }
            ToolIcon(
                if (playerOnly) Glyph.Close else Glyph.Music,
                if (playerOnly) tr("Свернуть плеер") else tr("Развернуть плеер"),
                onClick = openPlayer,
            )
        }
    }
}

@Composable
internal fun ToolIcon(
    icon: Glyph,
    label: String,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    IconButton(onClick, modifier, enabled = enabled) { PixelIcon(icon, label, tint = if (enabled) tint else tint.copy(alpha = .35f)) }
}

@Composable
internal fun Pill(
    label: String,
    selected: Boolean,
    icon: Glyph? = null,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tint = if (selected) colors.onPrimary else colors.onSurfaceVariant
    Row(
        Modifier.height(if (compact) 34.dp else 40.dp).clip(CircleShape)
            .background(if (selected) colors.primary else colors.surfaceContainerHigh)
            .clickable(onClickLabel = label) { onClick() }.padding(horizontal = if (compact) 12.dp else 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        icon?.let { PixelIcon(it, null, Modifier.size(17.dp), tint) }
        Text(label, color = tint, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun ScreenTitle(title: String, detail: String? = null, action: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            detail?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
        }
        action()
    }
}

@Composable
internal fun Hint(
    title: String, detail: String, glyph: Glyph = Glyph.Music,
    modifier: Modifier = Modifier.fillMaxSize(), action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.padding(20.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val colors = MaterialTheme.colorScheme
        Box(Modifier.size(54.dp).clip(Blossom).background(colors.secondaryContainer), contentAlignment = Alignment.Center) {
            PixelIcon(glyph, null, Modifier.size(24.dp), colors.onSecondaryContainer)
        }
        Spacer(Modifier.height(12.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        action?.let { Spacer(Modifier.height(16.dp)); it() }
    }
}

internal fun selectFolder(): Path? = choosePath(tr("Папка с музыкой"), JFileChooser.DIRECTORIES_ONLY)
internal fun selectAudio(): Path? =
    choosePath(tr("Открыть аудиофайл"), JFileChooser.FILES_ONLY, filter = FileNameExtensionFilter(
        tr("Аудиофайлы"), "mp3", "flac", "m4a", "aac", "ogg", "wav", "opus", "aiff", "alac", "wma", "ape", "wv", "mp4", "mka"
    ))

internal fun choosePath(
    title: String, mode: Int = JFileChooser.FILES_ONLY, save: Boolean = false,
    defaultName: String? = null, filter: FileNameExtensionFilter? = null,
): Path? {
    val parent = Frame.getFrames().firstOrNull { it.isActive }
    if (Platform.isLinux()) {
        val selection = chooseLinuxPath(parent, title, mode == JFileChooser.DIRECTORIES_ONLY, save, defaultName, filter)
        if (selection.isSuccess) return selection.getOrNull()
    }
    val chooser = JFileChooser().apply {
        locale = currentLocale
        dialogTitle = title
        fileSelectionMode = mode
        filter?.let { fileFilter = it }
        defaultName?.let { selectedFile = java.io.File(it) }
    }
    val result = if (save) chooser.showSaveDialog(parent) else chooser.showOpenDialog(parent)
    if (result != JFileChooser.APPROVE_OPTION) return null
    val selected = chooser.selectedFile
    if (save && selected.exists() &&
        javax.swing.JOptionPane.showConfirmDialog(parent, tr("Заменить файл «{0}»?", selected.name), title, javax.swing.JOptionPane.YES_NO_OPTION)
        != javax.swing.JOptionPane.YES_OPTION
    ) return null
    return selected.toPath()
}

internal fun formatClock(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000
    return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%d:%02d".format(seconds / 60, seconds % 60)
}
