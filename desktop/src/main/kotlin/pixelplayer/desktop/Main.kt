package pixelplayer.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import pixelplayer.desktop.ui.PixelPlayerApp
import pixelplayer.desktop.ui.DesktopTitleBar
import pixelplayer.desktop.ui.PixelTheme
import pixelplayer.desktop.ui.warmInitialCovers
import pixelplayer.desktop.platform.WindowsMediaSession
import pixelplayer.desktop.platform.WindowsTray
import pixelplayer.desktop.platform.WindowsWindowChrome
import java.awt.Dimension
import java.awt.Frame
import java.awt.event.WindowEvent
import kotlin.io.path.Path
import javax.imageio.ImageIO
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import pixelplayer.desktop.i18n.useAppLanguage

fun main(args: Array<String>) {
    val profile = args.firstOrNull { it.startsWith("--profile=") }?.substringAfter("=")?.let(::Path)
        ?: defaultProfile(Path(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home")))
    val absoluteProfile = profile.toAbsolutePath().normalize()
    val initialInput = args.firstOrNull { !it.startsWith("--") }?.let(::Path)
    val startup = PreferencesStore(absoluteProfile.resolve("preferences.json")).read()
    useAppLanguage(startup.language)
    val geometryStore = WindowGeometryStore(absoluteProfile.resolve("window.json"))
    val saved = geometryStore.load()
    application {
    val model = remember { PlayerModel(absoluteProfile, initialInput) }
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
    var windowChrome by remember { mutableStateOf<WindowsWindowChrome?>(null) }
    var drawTitleBar by remember { mutableStateOf(false) }
    var maximizeHovered by remember { mutableStateOf(false) }
    var hiddenToTray by remember { mutableStateOf(false) }
    var tray by remember { mutableStateOf<WindowsTray?>(null) }
    val minimizeBehavior by remember(model) {
        model.state.map { it.appearance.minimizeBehavior }.distinctUntilChanged()
    }.collectAsState(startup.appearance.minimizeBehavior)
    LaunchedEffect(windowState.isMinimized, minimizeBehavior, tray) {
        if (windowState.isMinimized && !hiddenToTray && minimizeBehavior == MinimizeBehavior.TRAY) {
            hiddenToTray = tray?.show() == true
        }
    }
    val fullscreen = windowState.placement == WindowPlacement.Fullscreen
    fun setFullscreen(enabled: Boolean) {
        windowChrome?.fullscreen = enabled
        if (enabled) {
            beforeFullscreen = windowState.placement
            windowState.placement = WindowPlacement.Fullscreen
        } else {
            windowState.placement = beforeFullscreen
        }
    }
    SideEffect { windowChrome?.fullscreen = fullscreen }
    var showSplash by remember { mutableStateOf(true) }
    var splashEntranceDone by remember { mutableStateOf(false) }
    var coversReady by remember { mutableStateOf(false) }
    var contentLaidOut by remember { mutableStateOf(false) }
    var contentReady by remember { mutableStateOf(false) }
    val modelReady by model.startupReady.collectAsState()
    LaunchedEffect(modelReady) {
        if (!modelReady) return@LaunchedEffect
        withTimeoutOrNull(1600) { warmInitialCovers(model) }
        coversReady = true
    }
    LaunchedEffect(contentLaidOut) {
        if (!contentLaidOut) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        contentReady = true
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
            if (it.type == KeyEventType.KeyDown && it.key == Key.F11 && !it.isAltPressed && !it.isCtrlPressed) {
                setFullscreen(windowState.placement != WindowPlacement.Fullscreen)
                true
            } else if (it.type == KeyEventType.KeyDown && it.key == Key.Escape &&
                windowState.placement == WindowPlacement.Fullscreen
            ) {
                setFullscreen(false)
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
        DisposableEffect(window) {
            window.minimumSize = Dimension(MIN_WINDOW_WIDTH, MIN_WINDOW_HEIGHT)
            val media = WindowsMediaSession(model, window)
            val chrome = WindowsWindowChrome(window,
                onInstalled = { drawTitleBar = it },
                onCaptionHover = { maximizeHovered = it },
                onNavigate = { navigationEvents.tryEmit(it) },
            )
            windowChrome = chrome
            val windowTray = WindowsTray(iconImage, BuildInfo.NAME, restore = {
                if (hiddenToTray) {
                    hiddenToTray = false
                    windowState.isMinimized = false
                    window.extendedState = window.extendedState and Frame.ICONIFIED.inv()
                    window.isVisible = true
                    window.toFront()
                    window.requestFocus()
                    tray?.close()
                }
            }, exit = { window.dispatchEvent(WindowEvent(window, WindowEvent.WINDOW_CLOSING)) })
            tray = windowTray
            onDispose {
                windowTray.close()
                chrome.close()
                media.close()
            }
        }
        Column(Modifier.fillMaxSize()) {
            if (drawTitleBar && !fullscreen) {
                val maximized = windowState.placement == WindowPlacement.Maximized
                DesktopTitleBar(maximized, maximizeHovered,
                    onMinimize = { windowState.isMinimized = true },
                    onMaximize = { windowState.placement = if (maximized) WindowPlacement.Floating else WindowPlacement.Maximized },
                    onClose = { window.dispatchEvent(WindowEvent(window, WindowEvent.WINDOW_CLOSING)) },
                )
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                if (modelReady && coversReady && splashEntranceDone) {
                    Box(Modifier.fillMaxSize().onGloballyPositioned { contentLaidOut = true }) {
                        PixelPlayerApp(model, fullscreen = fullscreen, onExitFullscreen = { setFullscreen(false) }, logo = icon,
                            navigationEvents = navigationEvents)
                    }
                }
                if (showSplash) PixelTheme(startup.theme, null, startup.appearance.activeCustomAccentRgb) {
                    DesktopSplash(startup.theme, startup.appearance.animations, contentReady,
                        onEntranceFinished = { splashEntranceDone = true }, onFinished = { showSplash = false })
                }
            }
        }
    }
    }
}
