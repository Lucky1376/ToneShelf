package pixelplayer.desktop.ui

import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.animation.*
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.i18n.currentLocale
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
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
import pixelplayer.desktop.online.YandexRelease
import pixelplayer.desktop.online.isYandexTrack
import pixelplayer.desktop.platform.chooseLinuxPath

private enum class Page(private val sourceLabel: String, val glyph: Glyph) {
    Home("Главная", Glyph.Home), Search("Поиск", Glyph.Search), Library("Медиатека", Glyph.Library),
    Stats("Статистика", Glyph.Stats), VkMusic("VK Музыка", Glyph.VkMusic), YandexMusic("Яндекс Музыка", Glyph.YandexMusic),
    Settings("Настройки", Glyph.Settings);

    val label: String get() = tr(sourceLabel)
    val isMusicService: Boolean get() = this == VkMusic || this == YandexMusic
}
internal enum class Stage { Now, Lyrics, Queue }
internal val LocalKeyboardFocus = compositionLocalOf { false }

@Composable
internal fun MutableInteractionSource.keyboardFocused(): Boolean =
    collectIsFocusedAsState().value && LocalKeyboardFocus.current

internal fun Modifier.trackInputMode(onKeyboard: (Boolean) -> Unit) = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) onKeyboard(false)
        }
    }
}.onPreviewKeyEvent {
    if (it.type == KeyEventType.KeyDown) onKeyboard(true)
    false
}

private data class PageEntry(
    val page: Page,
    val key: String = page.name,
    val library: LibraryDestination = LibraryDestination.Section(),
    val returnToPlayer: Boolean = false,
    val journal: JournalRoute? = null,
    val yandexRelease: YandexRelease? = null,
    val vkDestination: VkDestination? = null,
    val vkOwner: String? = null,
    val yandexMemory: YandexPageMemory? = if (page == Page.YandexMusic) YandexPageMemory() else null,
)

@Composable
internal fun PixelPlayerApp(
    model: PlayerModel,
    updates: UpdateController,
    profileDirectory: Path,
    onInstallerStarted: (ProcessBuilder?) -> Unit,
    fullscreen: Boolean = false,
    showUpdateNotice: Boolean = true,
    onEnterFullscreen: () -> Unit,
    miniVisible: Boolean,
    toggleMini: () -> Unit,
    onExitFullscreen: () -> Unit = {},
    navigationEvents: Flow<Int> = emptyFlow(),
    onQuickSearch: () -> Unit = {},
    quickTargets: Flow<QuickTarget> = emptyFlow(),
    logo: Painter? = null,
    onMinimizeToTray: (() -> Unit)? = null,
    motionEnabled: Boolean = true,
    onStartupPrepared: () -> Unit,
    onInitialArtworkReady: () -> Unit,
) {
    val state by model.displayState.collectAsState(model.state.value)
    val linked = org.toneshelf.connect.linkActive(model.links)
    var journalSource by remember { mutableStateOf<String?>(null) }
    val vkMusic = remember(profileDirectory) { VkMusicAccount(profileDirectory) }
    val vkProfile by vkMusic.profile.collectAsState()
    val yandexProfile by model.yandexMusic.profile.collectAsState()
    SideEffect { model.attachVkMusic(vkMusic) }
    LaunchedEffect(vkMusic) { withFrameNanos { }; vkMusic.checkBrowserInstallation() }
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
    var lastMusicService by remember { mutableStateOf<Page?>(null) }
    val connectedMusic = listOfNotNull(Page.VkMusic.takeIf { vkProfile != null }, Page.YandexMusic.takeIf { yandexProfile != null })
    val page = backStack.last()
    var preparing by remember { mutableStateOf(Platform.isWindows() && !motionEnabled) }
    LaunchedEffect(Unit) {
        // Allow the initial composition and its measured content to reach the window.
        repeat(2) { withFrameNanos { } }
        preparing = false
        onStartupPrepared()
    }
    var nextRoute by remember { mutableIntStateOf(0) }
    val pageState = rememberSaveableStateHolder()
    var stage by remember { mutableStateOf(Stage.Now) }
    var playerOnly by remember { mutableStateOf(false) }
    var windowUsesDock by remember { mutableStateOf(false) }
    val showLargeCover = fullscreen || playerOnly || windowUsesDock || miniVisible
    val cover = rememberArtwork(model, state.current, revision = state.artworkRevision,
        quality = ArtworkQuality.ORIGINAL,
        size = if (showLargeCover) ArtworkSize.HERO else ArtworkSize.THUMBNAIL,
        onLoaded = onInitialArtworkReady.takeIf { fullscreen && !motionEnabled })
    val upcoming = state.queue.firstOrNull()?.track
    LaunchedEffect(model, upcoming, state.artworkRevision, showLargeCover, motionEnabled, cover?.image?.width) {
        if (!motionEnabled || !showLargeCover || upcoming == null || model.vkTrack(upcoming.path) != null ||
            model.serverDownloadKey(upcoming.path) != null) return@LaunchedEffect
        // Wait for rapid skips to settle. Don't start a network request for a future song.
        delay(180)
        // Two 2048 px covers cannot fit in the hero cache together. Keep the current one sharp.
        val nextSize = if ((cover?.image?.width ?: 0) > 1024) ArtworkSize.CARD else ArtworkSize.HERO
        prefetchTrackArtwork(model, upcoming, state.artworkRevision, ArtworkQuality.ORIGINAL, nextSize)
    }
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
        if (destination.isMusicService && model.links.blockService()) return
        val active = backStack.last()
        if (destination.isMusicService) lastMusicService = destination
        if (destination == Page.Settings) {
            settingsStart = null
            settingsReset++
        }
        val sameTopLevel = active.page == destination && active.journal == null && active.yandexRelease == null && active.vkDestination == null &&
            (destination != Page.Library || active.library is LibraryDestination.Section)
        val owner = vkProfile?.handle.takeIf { destination == Page.VkMusic }
        if (!sameTopLevel || active.vkOwner != owner) {
            push(PageEntry(destination, destination.name + "-" + nextRoute++, vkOwner = owner))
        }
        playerOnly = false
    }
    fun openMusicServices() {
        val destination = lastMusicService?.takeIf { it in connectedMusic } ?: connectedMusic.firstOrNull() ?: return
        selectPage(destination)
    }
    fun leaveMusicServices() {
        val active = backStack.last()
        if (!active.page.isMusicService) return
        lastMusicService = active.page
        val boundary = backStack.indexOfLast { !it.page.isMusicService } + 1
        val serviceEntries = backStack.drop(boundary)
        forwardStack = forwardStack + serviceEntries.asReversed()
        backStack = backStack.take(boundary).ifEmpty { listOf(PageEntry(Page.Home)) }
        playerOnly = serviceEntries.firstOrNull()?.returnToPlayer == true
    }
    fun openLibrary(destination: LibraryDestination) {
        if (fullscreen) onExitFullscreen()
        if (page.page == Page.Library && page.library == destination) {
            playerOnly = false
            return
        }
        push(PageEntry(Page.Library, "library-" + nextRoute++, destination, playerOnly))
        playerOnly = false
    }
    fun openVkDestination(destination: VkDestination) {
        if (model.links.blockService()) return
        lastMusicService = Page.VkMusic
        if (backStack.last().vkDestination != destination) {
            push(PageEntry(Page.VkMusic, "vk-catalog-" + nextRoute++, returnToPlayer = playerOnly,
                vkDestination = destination, vkOwner = vkProfile?.handle))
        }
        playerOnly = false
        if (fullscreen) onExitFullscreen()
    }
    fun openYandexRelease(release: YandexRelease) {
        if (model.links.blockService()) return
        lastMusicService = Page.YandexMusic
        val active = backStack.last().yandexRelease
        if (active == null || active.id != release.id || active.catalog != release.catalog || active.owner != release.owner) {
            push(PageEntry(Page.YandexMusic, "yandex-catalog-" + nextRoute++, returnToPlayer = playerOnly,
                yandexRelease = release))
        }
        playerOnly = false
        if (fullscreen) onExitFullscreen()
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
    LaunchedEffect(connectedMusic, vkProfile?.handle) {
        val removed = (backStack + forwardStack).filter {
            it.page.isMusicService && it.page !in connectedMusic ||
                it.page == Page.VkMusic && it.vkOwner != vkProfile?.handle
        }
        removed.forEach { pageState.removeState(it.key) }
        backStack = backStack.filterNot { it in removed }.ifEmpty { listOf(PageEntry(Page.Home)) }
        forwardStack = forwardStack.filterNot { it in removed }
    }
    val navigateBack by rememberUpdatedState(::back)
    val navigateForward by rememberUpdatedState(::forward)
    LaunchedEffect(navigationEvents) {
        navigationEvents.collect { direction -> if (direction < 0) navigateBack() else if (direction > 0) navigateForward() }
    }
    val request by model.resumeRequest.collectAsState()
    request?.let { (track, position) ->
        AlertDialog(onDismissRequest = { model.answerResume(null) },
            title = {
                pixelplayer.desktop.ui.MenuPresence()
                 Text(tr("Продолжить прослушивание?")) },
            text = { Text(track.title + " · " + formatClock(position)) },
            confirmButton = { TextButton(onClick = { model.answerResume(true) }) { Text(tr("Продолжить")) } },
            dismissButton = { TextButton(onClick = { model.answerResume(false) }) { Text(tr("С начала")) } })
    }
    val grouping = model.libraryGroups
    val current = state.current
    val currentAlbum = current?.let { grouping.albumByPath[it.path] }?.let { LibraryDestination.Album(it) }
    val yandexPath = current?.path?.takeIf(::isYandexTrack)
    val yandexTrack = key(model, yandexPath, yandexProfile?.uid) {
        val metadata by produceState(yandexPath?.let(model::cachedYandexTrack)) {
            if (value == null && yandexPath != null && yandexProfile != null) value = model.loadYandexTrack(yandexPath)
        }
        metadata
    }
    val yandexArtistLinks = yandexTrack?.artists.orEmpty()
    val vkTrack = current?.let { model.vkTrack(it.path) }
    val vkArtistLinks = vkTrack?.artists
    val currentArtists = remember(current, grouping, yandexPath, yandexArtistLinks, vkArtistLinks) {
        when {
            vkArtistLinks != null -> vkArtistLinks.map { artist ->
                ArtistOption(artist.name, artist.key) { VkArtistMenuArtwork(artist, model) }
            }
            yandexPath != null -> yandexArtistLinks.map { entry ->
                ArtistOption(entry.title, entry.id.toString()) { YandexArtistMenuArtwork(entry, model) }
            }
            else -> current?.artistCredits().orEmpty().mapNotNull { name ->
                val key = name.lowercase(Locale.ROOT)
                grouping.artistsByKey[key]?.let { ArtistOption(it.name, key) }
            }
        }
    }
    val openCurrentArtist: (String) -> Unit = { key ->
        when {
            vkArtistLinks != null -> vkArtistLinks.firstOrNull { it.key == key }
                ?.let { openVkDestination(VkDestination.Artist(it)) }
            yandexPath != null -> yandexArtistLinks.firstOrNull { it.id.toString() == key }?.let(::openYandexRelease)
            else -> openLibrary(LibraryDestination.Artist(key))
        }
    }
    val openCurrentAlbum: (() -> Unit)? = when {
        vkTrack != null -> vkTrack.release?.let { album -> { openVkDestination(VkDestination.Release(album)) } }
        yandexPath != null -> yandexTrack?.album?.let { album -> { openYandexRelease(album) } }
        else -> currentAlbum?.let { album -> { openLibrary(album) } }
    }

    LaunchedEffect(state.notice, state.error) {
        if (state.notice != null || state.error != null) {
            delay(if (state.error == null) 4_000 else 6_000)
            model.dismissError()
        }
    }

    val animated = state.appearance.animations && motionEnabled &&
        (fullscreen || !state.desktop.game || androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused)
    var keyboardFocus by remember { mutableStateOf(false) }
    val inputMode = Modifier.trackInputMode { keyboardFocus = it }
    val hue = cover?.hue.takeIf { state.appearance.albumColors }
    val accent = if (state.appearance.albumColors && cover != null && hue == null) 0x808080
        else state.appearance.activeCustomAccentRgb
    CompositionLocalProvider(
        LocalKeyboardFocus provides keyboardFocus,
        LocalPlayerAction provides { command ->
            if (fullscreen) onExitFullscreen()
            when (command) {
                "eq" -> { selectPage(Page.Settings); settingsStart = SettingsSection.EQUALIZER }
                "playlists" -> openLibrary(LibraryDestination.Section(LibraryTab.Playlists))
                else -> {
                    stage = if (command == "queue") Stage.Queue else Stage.Lyrics
                    playerOnly = !windowUsesDock
                }
            }
        },
        LocalQuickSearch provides onQuickSearch,
        LocalOpenJournal provides { route ->
            push(PageEntry(Page.Stats, "journal-" + nextRoute++, returnToPlayer = playerOnly, journal = route))
            playerOnly = false
        },
        org.toneshelf.library.LocalReadingStyle provides state.shelf.reading,
        LocalArtworkRevision provides state.artworkRevision,
        LocalArtworkQuality provides state.appearance.artworkQuality,
        LocalDownloadedPaths provides state.downloadedPaths,
        LocalPixelMotion provides animated,
    ) {
        val journal = LocalOpenJournal.current
        LaunchedEffect(quickTargets, page) {
            quickTargets.collect { target ->
                when (target) {
                    is QuickTarget.Library -> openLibrary(target.destination)
                    is QuickTarget.Settings -> if (target.section != SettingsSection.MUSIC_INTEGRATIONS || !model.links.blockService()) {
                        selectPage(Page.Settings)
                        settingsStart = target.section
                    }
                    is QuickTarget.Player -> { stage = target.stage; playerOnly = !windowUsesDock }
                    is QuickTarget.Journal -> journal(target.route)
                    QuickTarget.Fullscreen -> Unit
                }
            }
        }
        if (fullscreen) {
            PixelTheme(true, hue, accent) {
                Box(Modifier.fillMaxSize().then(inputMode)) {
                    ImmersivePlayer(
                        state, model, cover, onExitFullscreen, openCurrentAlbum, currentArtists, openCurrentArtist,
                    )
                    if (state.appearance.scene.brand) AppBrand(logo, fullscreen = true)
                    PlayerNotice(state, model)
                }
            }
            return@CompositionLocalProvider
        }
        PixelTheme(state.dark, hue, accent) {
        if (preparing) {
            PreparePlayerEffects(state, model, cover)
        }
        Surface(
            Modifier.fillMaxSize().then(inputMode).onPreviewKeyEvent {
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
                val compact = maxWidth < if (connectedMusic.isNotEmpty()) 1080.dp else 900.dp
                val expansion by animateFloatAsState(
                    if (playerOnly) 1f else 0f, spatialMotion(animated), label = "Expand player",
                )
                val showStage = wide || playerOnly || expansion > .01f
                val dockSide by animateFloatAsState(
                    if (state.appearance.playerOnLeft) 1f else 0f, spatialMotion(animated), label = "Side of player",
                )
                val dockScale by animateFloatAsState(
                    state.appearance.playerHeightPercent / 100f,
                    spatialMotion(animated), label = "Dock height",
                )
                Column(Modifier.fillMaxSize().padding(horizontal = if (maxWidth < 750.dp) 15.dp else 24.dp)) {
                    Header(
                        page.page, ::selectPage, compact, playerOnly, { playerOnly = !playerOnly }, onEnterFullscreen,
                        miniVisible, toggleMini,
                        state.busy, state.serverBusy, state.serverSyncError, state.serverNeedsLogin, {
                            if (state.serverNeedsLogin) {
                                selectPage(Page.Settings)
                                settingsStart = SettingsSection.LIBRARY
                            } else model.retryServerSync()
                        }, logo, onMinimizeToTray, connectedMusic, ::openMusicServices, ::leaveMusicServices,
                    )
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(bottom = 12.dp).clipToBounds()) {
                        val stageSpace = maxWidth
                        val stageHeight = maxHeight
                        val dockedWidth = (stageSpace * .33f).coerceIn(310.dp, 438.dp)
                        val fullWidth = stageSpace.coerceAtMost(1130.dp)
                        val startWidth = if (wide) dockedWidth else (fullWidth * .92f)
                        val factor = expansion.coerceIn(-.035f, 1.035f)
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
                                .width(pageWidth).fillMaxHeight()
                                // Exercise the same GPU layer used when fading Home behind the expanding player.
                                .then(if (preparing && state.appearance.animations) Modifier.graphicsLayer {
                                    alpha = .99f
                                } else Modifier),
                            enter = routeEnter(animated), exit = routeExit(animated),
                        ) {
                            AnimatedContent(
                                page, modifier = Modifier.fillMaxSize(),
                                transitionSpec = {
                                    routeEnter(animated) togetherWith routeExit(animated)
                                },
                                label = "Page",
                                contentKey = { it.key },
                            ) { selected ->
                                pageState.SaveableStateProvider(selected.key) {
                                    Box(Modifier.fillMaxSize().clipToBounds()) {
                                        if (linked && selected.page.isMusicService) {
                                            androidx.compose.material3.Text(model.links.serviceNotice, Modifier.padding(24.dp))
                                        } else when (selected.page) {
                                            Page.Home -> HomePage(state, model, { selectPage(Page.Library) }, { selectPage(Page.Settings) }, { editTrack = it },
                                                openLibrary = ::openLibrary, onHeroArtworkReady = onInitialArtworkReady.takeUnless { motionEnabled })
                                            Page.Search -> SearchPage(state, model, searchFocus, { editTrack = it }, ::openLibrary)
                                            Page.Library -> LibraryPage(state, model, { editTrack = it }, selected.library, ::openLibrary, ::back)
                                            Page.Stats -> if (selected.journal != null) {
                                                JournalPage(selected.journal, state, model, ::back, journalSource) { journalSource = it }
                                            } else ListeningInsightsPage(state, model, ::openLibrary)
                                            Page.YandexMusic -> YandexMusicPage(
                                                model, state, requireNotNull(selected.yandexMemory), selected.yandexRelease,
                                                ::back, ::openYandexRelease,
                                            )
                                            Page.VkMusic -> {
                                                if (selected.vkOwner == vkProfile?.handle) {
                                                    VkMusicPage(vkMusic, model, state, selected.vkDestination, ::openVkDestination, ::back) {
                                                        selectPage(Page.Settings)
                                                        settingsStart = SettingsSection.MUSIC_INTEGRATIONS
                                                    }
                                                }
                                            }
                                            Page.Settings -> SettingsPage(state, model, updates, onInstallerStarted,
                                                resetKey = settingsReset, initialSection = settingsStart,
                                                vkMusic = vkMusic, openVkMusic = { selectPage(Page.VkMusic) },
                                                openYandexMusic = { selectPage(Page.YandexMusic) },
                                                openOfflinePlaylist = { openLibrary(LibraryDestination.OfflinePlaylist(it)) })
                                        }
                                    }
                                }
                            }
                        }
                        ContentVisibility(
                            showStage,
                            modifier = Modifier.offset(x = panelX, y = panelY).width(panelWidth).height(panelHeight),
                            enter = routeEnter(animated), exit = routeExit(animated),
                        ) {
                            PlayerStage(
                                state, model, cover, stage, { stage = it }, { editTrack = it },
                                openAlbum = openCurrentAlbum,
                                artists = currentArtists,
                                openArtist = openCurrentArtist,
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
                            openAlbum = openCurrentAlbum,
                            artists = currentArtists,
                            openArtist = openCurrentArtist,
                        )
                    }
                }
                PlayerNotice(state, model)
            }
        }
            DesktopLinkDialog(model.links, library = { selectPage(Page.Library) }, devices = {
                if (page.page != Page.Settings) {
                    selectPage(Page.Settings)
                    settingsStart = SettingsSection.DEVICES
                }
            })
            editTrack?.let { track -> TrackEditor(track, model) { editTrack = null } }
            updateNotice?.takeIf { showUpdateNotice && state.notifyUpdatesAtStartup }?.let { release ->
                AlertDialog(
                    onDismissRequest = updates::dismissNotice,
                    icon = { PixelIcon(Glyph.Download, null) },
                    title = {
                        pixelplayer.desktop.ui.MenuPresence()
                         Text(tr("Доступна версия {0}", release.version)) },
                    text = { Text(tr(if (updates.usesWindowsInstaller) {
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

@Composable
internal fun AppBrand(logo: Painter?, compact: Boolean = false, fullscreen: Boolean = false) {
    Row(
        if (fullscreen) Modifier.padding(start = 24.dp, top = 18.dp) else Modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        if (logo != null) {
            Image(logo, contentDescription = null, modifier = Modifier.size(if (fullscreen) 42.dp else 37.dp))
        }
        if (!compact) {
            Text(BuildInfo.NAME, color = MaterialTheme.colorScheme.onSurface,
                style = if (fullscreen) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Header(
    activePage: Page,
    onPage: (Page) -> Unit,
    compact: Boolean,
    playerOnly: Boolean,
    openPlayer: () -> Unit,
    openFullscreen: () -> Unit,
    miniVisible: Boolean,
    toggleMini: () -> Unit,
    busy: Boolean,
    serverBusy: Boolean,
    serverError: String?,
    serverNeedsLogin: Boolean,
    retryServer: () -> Unit,
    logo: Painter?,
    onMinimizeToTray: (() -> Unit)?,
    connectedMusic: List<Page>,
    openMusicServices: () -> Unit,
    leaveMusicServices: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalPixelMotion.current
    val selectPage by rememberUpdatedState(onPage)
    Row(Modifier.fillMaxWidth().height(if (compact) 60.dp else 68.dp), verticalAlignment = Alignment.CenterVertically) {
        AppBrand(logo, compact = compact)
        val musicMode = activePage.isMusicService
        val backSpace = 108.dp
        val navigationSize = tween<IntSize>(300, easing = FastOutSlowInEasing)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(
                visible = musicMode,
                enter = if (motion) expandHorizontally(navigationSize, expandFrom = Alignment.End) +
                    fadeIn(tween(160, delayMillis = 65)) else EnterTransition.None,
                exit = if (motion) shrinkHorizontally(navigationSize, shrinkTowards = Alignment.End) +
                    fadeOut(tween(105)) else ExitTransition.None,
            ) {
                Box(Modifier.width(backSpace).padding(end = 8.dp), contentAlignment = Alignment.CenterEnd) {
                    MusicServicesBack(leaveMusicServices, enabled = musicMode)
                }
            }
            Box(Modifier.background(colors.surfaceContainer, CircleShape)) {
                AnimatedContent(
                    targetState = musicMode,
                    modifier = Modifier.clip(CircleShape),
                    contentAlignment = Alignment.Center,
                    transitionSpec = {
                        if (motion) {
                            val direction = if (targetState) 1 else -1
                            val revealDelay = if (targetState) 70 else 145
                            val revealDuration = 300 - revealDelay
                            val enter = fadeIn(tween(revealDuration, delayMillis = revealDelay)) +
                                slideInHorizontally(tween(revealDuration, delayMillis = revealDelay, easing = FastOutSlowInEasing)) {
                                    direction * it.coerceAtMost(72) / 8
                                }
                            val exit = fadeOut(tween(110)) +
                                slideOutHorizontally(tween(210, easing = FastOutSlowInEasing)) { -direction * it.coerceAtMost(84) / 7 }
                            (enter togetherWith exit).using(SizeTransform { _, _ -> navigationSize })
                        } else {
                            (EnterTransition.None togetherWith ExitTransition.None).using(null)
                        }
                    },
                    label = "Music service navigation",
                ) { serviceTabs ->
                    val interactive = serviceTabs == musicMode
                    Row(
                        Modifier.padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        if (serviceTabs) {
                            connectedMusic.forEach { service ->
                                key(service) {
                                    HeaderTab(service.label, service.glyph, activePage == service && !playerOnly,
                                        compact = compact, enabled = interactive) { selectPage(service) }
                                }
                            }
                        } else {
                            Page.entries.filterNot(Page::isMusicService).forEach { page ->
                                if (page == Page.Settings && connectedMusic.isNotEmpty()) {
                                    HeaderTab(tr("Музыкальные сервисы"), Glyph.Music, selected = false, compact = compact,
                                        enabled = interactive, onClick = openMusicServices)
                                }
                                key(page) {
                                    HeaderTab(page.label, page.glyph, activePage == page && !playerOnly, compact,
                                        enabled = interactive) { selectPage(page) }
                                }
                            }
                        }
                    }
                }
            }
            AnimatedVisibility(
                visible = musicMode,
                enter = if (motion) expandHorizontally(navigationSize, expandFrom = Alignment.Start) else EnterTransition.None,
                exit = if (motion) shrinkHorizontally(navigationSize, shrinkTowards = Alignment.Start) else ExitTransition.None,
            ) { Spacer(Modifier.width(if (compact) 0.dp else backSpace)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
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
            val miniLabel = if (miniVisible) tr("Закрыть мини-плеер") else tr("Плавающий мини-плеер")
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
                tooltip = { PlainTooltip { Text(miniLabel) } },
                state = rememberTooltipState(),
            ) {
                ToolIcon(Glyph.MiniWindow, miniLabel, Modifier.size(40.dp),
                    tint = if (miniVisible) colors.primary else colors.onSurface, onClick = toggleMini)
            }
            ToolIcon(
                if (playerOnly) Glyph.Close else Glyph.Music,
                if (playerOnly) tr("Свернуть плеер") else tr("Развернуть плеер"),
                Modifier.size(40.dp),
                onClick = openPlayer,
            )
            val fullscreenLabel = tr("На весь экран (F11)")
            TooltipBox(
                positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
                tooltip = { PlainTooltip { Text(fullscreenLabel) } },
                state = rememberTooltipState(),
            ) {
                ToolIcon(Glyph.Fullscreen, fullscreenLabel, Modifier.size(40.dp), onClick = openFullscreen)
            }
        }
    }
}

@Composable
private fun HeaderTab(
    label: String, glyph: Glyph, selected: Boolean, compact: Boolean,
    enabled: Boolean, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalPixelMotion.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused = interaction.keyboardFocused()
    val pressed by interaction.collectIsPressedAsState()
    val container by animateColorAsState(
        when {
            selected && enabled && (pressed || focused) -> lerp(colors.primary, colors.onPrimary, .14f)
            selected -> colors.primary
            enabled && (pressed || focused) -> colors.surfaceContainerHighest
            enabled && hovered -> colors.secondaryContainer
            else -> colors.surfaceContainer.copy(alpha = 0f)
        },
        animationSpec = if (motion) tween(150) else snap(), label = "Navigation fill",
    )
    val color by animateColorAsState(
        if (selected) colors.onPrimary else colors.onSurfaceVariant,
        animationSpec = if (motion) tween(150) else snap(), label = "Navigation label",
    )
    val action = if (enabled) {
        Modifier.semantics { this.selected = selected }
            .clickable(interactionSource = interaction, indication = null, role = Role.Tab,
                onClickLabel = label, onClick = onClick)
    } else Modifier.clearAndSetSemantics {}
    Box(Modifier.height(40.dp).clip(CircleShape).then(action)) {
        Row(
            Modifier.fillMaxHeight().background(container).padding(horizontal = if (compact) 11.dp else 13.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            val iconSize = if (glyph == Glyph.VkMusic || glyph == Glyph.YandexMusic) 20.dp else 17.dp
            PixelIcon(glyph, if (compact) label else null, Modifier.size(iconSize), color)
            if (!compact) Text(label, color = color, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun MusicServicesBack(onClick: () -> Unit, enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalPixelMotion.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused = interaction.keyboardFocused()
    val pressed by interaction.collectIsPressedAsState()
    val backLabel = tr("Назад")
    val fill by animateColorAsState(
        if (enabled && (hovered || focused || pressed)) colors.secondary else colors.secondaryContainer,
        if (motion) tween(150) else snap(), label = "Navigation back fill",
    )
    val tint by animateColorAsState(
        if (enabled && (hovered || focused || pressed)) colors.onSecondary else colors.onSecondaryContainer,
        if (motion) tween(150) else snap(), label = "Navigation back label",
    )
    val action = if (enabled) {
        Modifier.clickable(interactionSource = interaction, indication = null, role = Role.Button,
            onClickLabel = backLabel, onClick = onClick)
    } else Modifier.clearAndSetSemantics {}
    Row(Modifier.height(44.dp).clip(CircleShape).background(fill).then(action).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
        PixelIcon(Glyph.Back, null, Modifier.size(20.dp), tint)
        Text(backLabel, color = tint, style = MaterialTheme.typography.labelLarge, maxLines = 1)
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
    val source = remember { MutableInteractionSource() }
    val focused = source.keyboardFocused()
    val hovered by source.collectIsHoveredAsState()
    val size by animateDpAsState(if (enabled && (hovered || focused)) 25.dp else 22.dp,
        spatialMotion(LocalPixelMotion.current), label = "Tool icon")
    IconButton(onClick, modifier,
        enabled = enabled, interactionSource = source) {
        PixelIcon(icon, label, Modifier.size(size), tint = if (enabled) tint else tint.copy(alpha = .35f))
    }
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
    val motion = LocalPixelMotion.current
    val source = remember { MutableInteractionSource() }
    val hover by source.collectIsHoveredAsState()
    val focus = source.keyboardFocused()
    val tint by animateColorAsState(if (selected) colors.onPrimary else colors.onSurfaceVariant,
        spatialMotion(motion), label = "Chip label")
    val fill by animateColorAsState(when {
        selected && focus -> lerp(colors.primary, colors.onPrimary, .12f)
        selected -> colors.primary
        focus -> colors.surfaceContainerHighest
        hover -> colors.secondaryContainer
        else -> colors.surfaceContainerHigh
    }, spatialMotion(motion), label = "Chip surface")
    val corner by animateDpAsState(if (selected || hover || focus) 22.dp else 12.dp,
        spatialMotion(motion), label = "Chip shape")
    val shape = RoundedCornerShape(corner)
    Row(
        Modifier.height(if (compact) 34.dp else 40.dp).clip(shape).background(fill)
            .clickable(interactionSource = source, indication = LocalIndication.current, role = Role.Button,
                onClickLabel = label, onClick = onClick).padding(horizontal = if (compact) 12.dp else 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        icon?.let { PixelIcon(it, null, Modifier.size(17.dp), tint) }
        Text(label, color = tint, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun ScreenTitle(title: String, glyph: Glyph, detail: String? = null, action: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val colors = MaterialTheme.colorScheme
        Box(Modifier.size(48.dp).clip(Blossom).background(colors.primaryContainer), Alignment.Center) {
            PixelIcon(glyph, null, Modifier.size(24.dp), colors.onPrimaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = if (detail == null) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineSmall,
                color = colors.onBackground)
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
        if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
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
    extension: String? = null,
): Path? {
    val parent = Frame.getFrames().firstOrNull { it.isActive }
    fun output(file: java.io.File, native: Boolean): Path? {
        val selected = if (save && extension != null && !file.name.endsWith(".$extension", ignoreCase = true))
            java.io.File(file.parentFile, "${file.name}.$extension") else file
        if (save && (!native || selected != file) && selected.exists() &&
            javax.swing.JOptionPane.showConfirmDialog(parent, tr("Заменить файл «{0}»?", selected.name), title, javax.swing.JOptionPane.YES_NO_OPTION)
            != javax.swing.JOptionPane.YES_OPTION
        ) return null
        return selected.toPath()
    }
    if (Platform.isLinux()) {
        val selection = chooseLinuxPath(parent, title, mode == JFileChooser.DIRECTORIES_ONLY, save, defaultName, filter)
        if (selection.isSuccess) return selection.getOrNull()?.let { output(it.toFile(), native = true) }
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
    return output(chooser.selectedFile, native = false)
}

internal fun formatClock(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000
    return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)
    else "%d:%02d".format(seconds / 60, seconds % 60)
}
