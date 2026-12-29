package pixelplayer.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.sun.jna.Platform
import pixelplayer.desktop.audio.DecodeResources
import pixelplayer.desktop.audio.FfmpegDecoder
import pixelplayer.desktop.audio.PCM_CHUNK_BYTES
import pixelplayer.desktop.ui.PixelPlayerApp
import pixelplayer.desktop.ui.handleQuickSearchKey
import pixelplayer.desktop.ui.QuickSearchWindow
import pixelplayer.desktop.ui.QuickTarget
import pixelplayer.desktop.platform.WindowsSearchShortcut
import pixelplayer.desktop.platform.listenForLinuxSearch
import pixelplayer.desktop.ui.FloatingPlayerWindow
import pixelplayer.desktop.ui.LinuxResizeBackground
import pixelplayer.desktop.ui.prepareWindowGrowth
import pixelplayer.desktop.ui.DesktopWindows
import pixelplayer.desktop.ui.DesktopTitleBar
import pixelplayer.desktop.ui.PixelTheme
import pixelplayer.desktop.ui.pixelColorScheme
import pixelplayer.desktop.platform.WindowsMediaSession
import pixelplayer.desktop.platform.LinuxMediaSession
import pixelplayer.desktop.platform.LinuxTray
import pixelplayer.desktop.platform.SingleInstance
import pixelplayer.desktop.platform.TrayColors
import pixelplayer.desktop.platform.WindowsTray
import pixelplayer.desktop.platform.allowWindowActivation
import pixelplayer.desktop.platform.activateWindow
import pixelplayer.desktop.platform.WindowsWindowChrome
import java.awt.Color
import java.awt.Dimension
import java.awt.Frame
import java.awt.event.WindowEvent
import java.nio.file.Files
import java.nio.file.Path as FilePath
import javax.swing.JOptionPane
import kotlin.io.path.Path
import javax.imageio.ImageIO
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.i18n.useAppLanguage
import pixelplayer.desktop.update.GithubUpdateSource
import pixelplayer.desktop.update.LinuxUpdatePackage
import pixelplayer.desktop.update.UpdateController
import pixelplayer.desktop.update.UpdateSource
import pixelplayer.desktop.update.loadUpdatePreview

fun main(args: Array<String>) {
    val linuxPackage = if (Platform.isLinux()) {
        LinuxUpdatePackage.detect(System.getProperty("toneshelf.package"), System.getProperty("os.arch"))
    } else null
    if (args.firstOrNull() == "--smoke-test") {
        require(args.size in 2..3) { "Usage: ToneShelf --smoke-test <audio-file> [package-format]" }
        args.getOrNull(2)?.let { expected ->
            val detected = linuxPackage?.format?.id
            check(detected == expected) { "Expected Linux package format $expected, found $detected" }
        }
        DecodeResources().use { resources ->
            FfmpegDecoder().open(Path(args[1]).toAbsolutePath().toString(), 0, resources).use { audio ->
                val pcm = ByteArray(PCM_CHUNK_BYTES)
                check(audio.durationMs > 0 && audio.read(pcm, pcm.size) > 0) { "No audio decoded" }
            }
        }
        return
    }
    val profileOverride = args.firstOrNull { it.startsWith("--profile=") }?.substringAfter("=")?.let(::Path)
    val home = Path(System.getProperty("user.home"))
    val dataHome = System.getenv("LOCALAPPDATA")?.let(::Path) ?: home
    val defaultPath = if (Platform.isLinux()) linuxProfile(System.getenv("XDG_DATA_HOME"), home)
        else dataHome.resolve(BuildInfo.NAME)
    val profile = (profileOverride ?: defaultPath).toAbsolutePath().normalize()
    val initialInput = args.firstOrNull { !it.startsWith("--") }?.let(::Path)
    when (val instance = SingleInstance.open(profile, initialInput, ::allowWindowActivation)) {
        SingleInstance.Activated -> return
        SingleInstance.Unreachable -> {
            useAppLanguage(PreferencesStore(profile.resolve("preferences.json")).read().language)
            JOptionPane.showMessageDialog(null, tr("ToneShelf уже открыт."), BuildInfo.NAME, JOptionPane.INFORMATION_MESSAGE)
        }
        is SingleInstance.Primary -> {
            val restart = instance.use {
                if (profileOverride == null && Platform.isWindows()) defaultProfile(dataHome)
                runPlayer(profile, initialInput, instance, linuxPackage)
            }
            if (restart != null) {
                try {
                    restart.start()
                } catch (_: java.io.IOException) {
                    JOptionPane.showMessageDialog(
                        null,
                        tr("Не удалось запустить новый AppImage.") + "\n" + restart.command().first(),
                        BuildInfo.NAME,
                        JOptionPane.ERROR_MESSAGE,
                    )
                }
            }
        }
    }
}

private fun runPlayer(
    absoluteProfile: FilePath,
    initialInput: FilePath?,
    instance: SingleInstance.Primary,
    linuxPackage: LinuxUpdatePackage?,
): ProcessBuilder? {
    val startup = PreferencesStore(absoluteProfile.resolve("preferences.json")).read()
    useAppLanguage(startup.language)
    val geometryStore = WindowGeometryStore(absoluteProfile.resolve("window.json"))
    val saved = geometryStore.load()
    var restart: ProcessBuilder? = null
    application(exitProcessOnExit = false) {
    val model = remember { PlayerModel(absoluteProfile, initialInput) }
    val updateScope = rememberCoroutineScope()
    val updatePreview = remember { if (Platform.isWindows()) loadUpdatePreview() else null }
    val updates = remember(updateScope, updatePreview) {
        val windowsPortableZip = Platform.isWindows() && System.getProperty("toneshelf.package") == "zip"
        val github = GithubUpdateSource(absoluteProfile.resolve("updates"), linuxPackage, windowsPortableZip)
        val source = if (updatePreview == null) github else object : UpdateSource by github {
            override suspend fun latest(currentVersion: String) = updatePreview
        }
        UpdateController(updateScope, source, BuildInfo.version, linuxPackage?.format, absoluteProfile, windowsPortableZip)
    }
    LaunchedEffect(updates) {
        model.startupReady.first { it }
        delay(1_200)
        if (Platform.isWindows() || linuxPackage != null) {
            if (updatePreview != null) updates.check()
            else if (model.state.value.notifyUpdatesAtStartup) updates.check(atStartup = true)
        }
    }
    val placement = remember { runCatching { WindowPlacement.valueOf(saved.placement) }.getOrDefault(WindowPlacement.Floating) }
    val windowState = rememberWindowState(
        placement = placement,
        position = if (saved.x != null && saved.y != null) WindowPosition.Absolute(saved.x.dp, saved.y.dp)
            else WindowPosition.Aligned(Alignment.Center),
        width = saved.width.dp,
        height = saved.height.dp,
    )
    var beforeFullscreen by remember { mutableStateOf(WindowPlacement.Floating) }
    val navigationEvents = remember { MutableSharedFlow<Int>(extraBufferCapacity = 8) }
    val quickSearch = remember { mutableStateOf(false) }
    val quickTargets = remember { MutableSharedFlow<QuickTarget>(extraBufferCapacity = 1) }
    var mainFrame by remember { mutableStateOf<Frame?>(null) }
    var windowChrome by remember { mutableStateOf<WindowsWindowChrome?>(null) }
    var drawTitleBar by remember { mutableStateOf(false) }
    var maximizeHovered by remember { mutableStateOf(false) }
    var hiddenToTray by remember { mutableStateOf(false) }
    var miniOwner by remember { mutableStateOf<Frame?>(null) }
    var minimizeToTrayRequested by remember { mutableStateOf(false) }
    var tray by remember { mutableStateOf<WindowsTray?>(null) }
    var linuxTray by remember { mutableStateOf<LinuxTray?>(null) }
    val minimizeBehavior by remember(model) {
        model.state.map { it.appearance.minimizeBehavior }.distinctUntilChanged()
    }.collectAsState(startup.appearance.minimizeBehavior)
    val chromeAppearance by remember(model) {
        model.state.map { it.dark to it.appearance.activeCustomAccentRgb }.distinctUntilChanged()
    }.collectAsState(startup.theme to startup.appearance.activeCustomAccentRgb)
    val dark = chromeAppearance.first ?: isSystemInDarkTheme()
    val chromeColors = remember(dark, chromeAppearance.second) { pixelColorScheme(dark, null, chromeAppearance.second) }
    val trayColors = remember(chromeColors) {
        TrayColors(
            surface = Color(chromeColors.surfaceContainerHigh.toArgb(), true),
            border = Color(chromeColors.outlineVariant.toArgb(), true),
            text = Color(chromeColors.onSurface.toArgb(), true),
            hover = Color(chromeColors.surfaceContainerHighest.toArgb(), true),
            primary = Color(chromeColors.primary.toArgb(), true),
            error = Color(chromeColors.error.toArgb(), true),
        )
    }
    SideEffect {
        windowChrome?.setPalette(
            chromeColors.surfaceContainer.luminance() < .5f,
            chromeColors.surfaceContainer.toArgb(), chromeColors.outlineVariant.toArgb(), chromeColors.onSurface.toArgb(),
        )
        tray?.colors = trayColors
    }
    LaunchedEffect(windowState.isMinimized, minimizeToTrayRequested, minimizeBehavior, tray, linuxTray) {
        if ((windowState.isMinimized || minimizeToTrayRequested) && !hiddenToTray && minimizeBehavior == MinimizeBehavior.TRAY) {
            val registered = linuxTray?.show() ?: (tray?.show() == true)
            hiddenToTray = registered
            if (minimizeToTrayRequested && !registered) windowState.isMinimized = true
        }
        minimizeToTrayRequested = false
    }
    val fullscreen = windowState.placement == WindowPlacement.Fullscreen
    val mainVisible = !hiddenToTray && !windowState.isMinimized
    fun setFullscreen(enabled: Boolean) {
        windowChrome?.fullscreen = enabled
        if (enabled) {
            beforeFullscreen = windowState.placement
            if (Platform.isLinux()) mainFrame?.let { frame ->
                val screen = frame.graphicsConfiguration.bounds
                frame.prepareWindowGrowth(screen.width, screen.height)
            }
            windowState.placement = WindowPlacement.Fullscreen
        } else {
            windowState.placement = beforeFullscreen
        }
    }
    SideEffect { windowChrome?.fullscreen = fullscreen }
    var showSplash by remember { mutableStateOf(true) }
    var coversReady by remember { mutableStateOf(false) }
    var uiReady by remember { mutableStateOf(false) }
    val modelReady by model.startupReady.collectAsState()
    val shortcut by remember(model) {
        model.state.map { state -> state.desktop.searchShortcut.takeIf { state.desktop.globalSearch } }.distinctUntilChanged()
    }.collectAsState(null)
    if (modelReady && !showSplash && Platform.isWindows()) {
        DisposableEffect(shortcut) {
            model.setSearchShortcutStatus(false)
            val registration = shortcut?.let {
                WindowsSearchShortcut(it, { quickSearch.value = !quickSearch.value }, { model.setSearchShortcutStatus(true) })
            }
            onDispose { registration?.close() }
        }
    } else if (modelReady && !showSplash && Platform.isLinux()) {
        LaunchedEffect(model) {
            snapshotFlow { shortcut }.collectLatest { chord ->
                model.setSearchShortcutStatus(false)
                if (chord == null) return@collectLatest
                try {
                    listenForLinuxSearch(chord, { model.setSearchShortcutStatus(false, it) }) {
                        quickSearch.value = !quickSearch.value
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    model.setSearchShortcutStatus(true)
                } catch (_: LinkageError) {
                    model.setSearchShortcutStatus(true)
                }
            }
        }
    }
    LaunchedEffect(modelReady, coversReady) {
        if (!modelReady || coversReady) return@LaunchedEffect
        delay(750)
        coversReady = true
    }
    val geometry = remember { java.util.concurrent.atomic.AtomicReference(saved) }
    LaunchedEffect(windowState) {
        snapshotFlow {
            val mode = windowState.placement
            val position = windowState.position as? WindowPosition.Absolute
            val size = windowState.size
            if (mode == WindowPlacement.Floating && position != null &&
                size.width.value.isFinite() && size.height.value.isFinite() &&
                size.width.value >= MIN_WINDOW_WIDTH && size.height.value >= MIN_WINDOW_HEIGHT
            ) {
                WindowGeometry(position.x.value.roundToInt(), position.y.value.roundToInt(),
                    size.width.value.roundToInt(), size.height.value.roundToInt(), mode.name)
            } else geometry.get().copy(placement = mode.name)
        }.collectLatest { value ->
            geometry.set(value)
            delay(550)
            withContext(Dispatchers.IO) { runCatching { geometryStore.save(value) } }
        }
    }
    val iconImage = remember {
        object {}.javaClass.getResourceAsStream("/branding/icon.png")?.use {
            ImageIO.read(it)
        }
    }
    val icon = remember(iconImage) { iconImage?.let { BitmapPainter(it.toComposeImageBitmap()) } }
    DisposableEffect(model) {
        onDispose { model.close() }
    }
    fun restoreFrame(frame: Frame) {
        minimizeToTrayRequested = false
        hiddenToTray = false
        windowState.isMinimized = false
        frame.extendedState = frame.extendedState and Frame.ICONIFIED.inv()
        frame.isVisible = true
        activateWindow(frame)
        tray?.close()
        linuxTray?.close()
    }
    Window(
        title = BuildInfo.NAME,
        state = windowState,
        icon = icon,
        visible = !hiddenToTray,
        onCloseRequest = {
            runCatching { geometryStore.save(geometry.get()) }
            exitApplication()
        },
        onPreviewKeyEvent = {
            if (!showSplash && handleQuickSearchKey(it, quickSearch, model.state.value.desktop.searchShortcut)) true
            else if (it.type == KeyEventType.KeyDown && it.key == Key.F11 && !it.isAltPressed && !it.isCtrlPressed) {
                setFullscreen(windowState.placement != WindowPlacement.Fullscreen)
                true
            } else if (it.type == KeyEventType.KeyDown && it.key == Key.Escape &&
                windowState.placement == WindowPlacement.Fullscreen
            ) {
                setFullscreen(false)
                true
            } else if (Platform.isLinux() && it.type == KeyEventType.KeyDown && it.key == Key.Escape &&
                model.state.value.presenting
            ) {
                // Presenting on another monitor can leave focus in the main window.
                model.present(false)
                true
            } else if (it.type == KeyEventType.KeyDown && it.isCtrlPressed && it.key == Key.M &&
                linuxTray != null && minimizeBehavior == MinimizeBehavior.TRAY) {
                minimizeToTrayRequested = true
                true
            } else {
                false
            }
        },
        onKeyEvent = {
            if (it.type != KeyEventType.KeyDown || it.isAltPressed || it.isCtrlPressed ||
                it.isShiftPressed || it.isMetaPressed || model.state.value.current == null
            ) false
            else when (it.key) {
                Key.DirectionLeft -> { model.seekByStep(-1); true }
                Key.DirectionRight -> { model.seekByStep(1); true }
                else -> false
            }
        },
    ) {
        fun restoreWindow() = restoreFrame(window)
        LinuxResizeBackground(window, chromeColors.surface)
        if (Platform.isLinux() && placement == WindowPlacement.Floating) {
            LaunchedEffect(window) {
                // X11 only reports the real frame insets after mapping the window.
                while (!window.isShowing) delay(16)
                if (window.insets.top > 0 && window.extendedState == Frame.NORMAL)
                    window.setSize(saved.width, saved.height)
            }
        }
        LaunchedEffect(window) {
            for (activation in instance.activations) {
                restoreWindow()
                if (activation.input == null) {
                    model.showAlreadyOpenNotice()
                } else {
                    model.startupReady.first { it }
                    val directory = withContext(Dispatchers.IO) { Files.isDirectory(activation.input) }
                    if (directory) model.addFolder(activation.input) else model.openFile(activation.input)
                }
            }
        }
        DisposableEffect(window) {
            mainFrame = window
            window.minimumSize = Dimension(MIN_WINDOW_WIDTH, MIN_WINDOW_HEIGHT)
            fun quitWindow() = window.dispatchEvent(WindowEvent(window, WindowEvent.WINDOW_CLOSING))
            val windowsMedia = if (Platform.isWindows()) WindowsMediaSession(model, window) else null
            val chrome = if (Platform.isWindows()) WindowsWindowChrome(window,
                onInstalled = { drawTitleBar = it },
                onCaptionHover = { maximizeHovered = it },
                onNavigate = { navigationEvents.tryEmit(it) },
            ) else null
            val linuxMedia = if (Platform.isLinux()) LinuxMediaSession(model, raise = ::restoreWindow, quit = ::quitWindow) else null
            windowChrome = chrome
            val windowTray = if (Platform.isWindows()) WindowsTray(iconImage, BuildInfo.NAME, trayColors,
                restore = ::restoreWindow, exit = ::quitWindow) else null
            val linuxWindowTray = if (Platform.isLinux()) LinuxTray(iconImage, restore = ::restoreWindow,
                exit = ::quitWindow) else null
            tray = windowTray
            linuxTray = linuxWindowTray
            onDispose {
                mainFrame = null
                windowTray?.close()
                linuxWindowTray?.close()
                chrome?.close()
                windowsMedia?.close()
                linuxMedia?.close()
            }
        }
        Column(Modifier.fillMaxSize()) {
            if (drawTitleBar && !fullscreen) {
                val maximized = windowState.placement == WindowPlacement.Maximized
                DesktopTitleBar(maximized, maximizeHovered, chromeColors,
                    onMinimize = { windowState.isMinimized = true },
                    onMaximize = { windowState.placement = if (maximized) WindowPlacement.Floating else WindowPlacement.Maximized },
                    onClose = { window.dispatchEvent(WindowEvent(window, WindowEvent.WINDOW_CLOSING)) },
                )
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                if (modelReady) {
                    Box(Modifier.fillMaxSize()) {
                        PixelPlayerApp(model, updates, absoluteProfile,
                            onInstallerStarted = { preparedRestart ->
                                restart = preparedRestart
                                runCatching { geometryStore.save(geometry.get()) }
                                exitApplication()
                            },
                            fullscreen = fullscreen, showUpdateNotice = mainVisible,
                            onEnterFullscreen = { setFullscreen(true) },
                            miniVisible = miniOwner != null, toggleMini = { miniOwner = if (miniOwner == null) window else null },
                            onExitFullscreen = { setFullscreen(false) }, logo = icon,
                            onMinimizeToTray = if (linuxTray != null && minimizeBehavior == MinimizeBehavior.TRAY) {
                                { minimizeToTrayRequested = true }
                            } else null,
                            navigationEvents = navigationEvents, onQuickSearch = { quickSearch.value = true },
                            quickTargets = quickTargets, motionEnabled = !showSplash && mainVisible,
                            onStartupPrepared = { uiReady = true }, onInitialArtworkReady = { coversReady = true })
                    }
                }
                if (showSplash) PixelTheme(startup.theme, null, startup.appearance.activeCustomAccentRgb) {
                    DesktopSplash(startup.theme, startup.appearance.animations, coversReady && uiReady,
                        onFinished = { showSplash = false })
                }
            }
        }
    }
    val overlayOwner = mainFrame.takeIf { Platform.isLinux() && mainVisible }
    if (modelReady && !showSplash) DesktopWindows(model, icon, fullscreen && mainVisible, overlayOwner)
    if (quickSearch.value && modelReady && !showSplash) mainFrame?.let { frame ->
        QuickSearchWindow(model, frame, icon, fullscreen,
            toggleMini = { miniOwner = if (miniOwner == null) frame else null },
            navigate = { target ->
                restoreFrame(frame)
                if (target == QuickTarget.Fullscreen) setFullscreen(!fullscreen)
                else {
                    if (fullscreen) setFullscreen(false)
                    quickTargets.tryEmit(target)
                }
            },
            close = { quickSearch.value = false })
    }
    miniOwner?.let { frame ->
        FloatingPlayerWindow(model, icon, frame.bounds, overlayOwner, visible = !fullscreen || !mainVisible,
            restore = { miniOwner = null; restoreFrame(frame) }, close = { miniOwner = null })
    }
    }
    return restart
}
