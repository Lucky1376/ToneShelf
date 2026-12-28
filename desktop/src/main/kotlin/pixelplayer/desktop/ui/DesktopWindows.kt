package pixelplayer.desktop.ui

import androidx.compose.animation.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.LocalAwtWindow
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.*
import com.sun.jna.Platform
import java.awt.Canvas
import java.awt.Container
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.util.concurrent.TimeUnit
import javax.swing.RootPaneContainer
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import pixelplayer.desktop.*
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.displayTitle
import pixelplayer.desktop.library.LyricLine
import pixelplayer.desktop.platform.Hyprland
import pixelplayer.desktop.platform.X11Display
import pixelplayer.desktop.platform.linuxWayland
import pixelplayer.desktop.platform.setLyricClickThrough

internal data class Display(val id: String, val bounds: Rectangle)

// Lay out the canvas before X11 exposes the new area, including intermediate drag sizes.
internal fun java.awt.Window.prepareWindowGrowth(width: Int, height: Int) {
    if (!isShowing || (width <= this.width && height <= this.height)) return
    val root = (this as? RootPaneContainer)?.rootPane ?: return
    root.setSize(width, height)
    root.validate()
}

private fun Container.renderCanvas(): Canvas? = components.firstNotNullOfOrNull {
    when (it) {
        is Canvas -> it
        is Container -> it.renderCanvas()
        else -> null
    }
}

@Composable
internal fun LinuxResizeBackground(window: java.awt.Window, color: Color) {
    if (!Platform.isLinux() || window.toolkit.javaClass.name != "sun.awt.X11.XToolkit") return
    val argb = if (window.isOpaque) color.toArgb() else 0
    LaunchedEffect(window, argb) {
        delay(100) // Skip intermediate colors during an animated theme change.
        val canvas = window.renderCanvas()?.takeIf { it.isDisplayable } ?: return@LaunchedEffect
        runCatching { X11Display().use { it.setResizeBackground(canvas, argb) } }
    }
}

// Some X11 servers advertise transparency but reject Compose's drop target on a transparent window.
private val linuxTransparency by lazy {
    if (GraphicsEnvironment.isHeadless()) return@lazy false
    val probe = java.awt.Window(null as java.awt.Window?)
    try {
        probe.background = java.awt.Color(0, true)
        probe.dropTarget = java.awt.dnd.DropTarget()
        probe.pack()
        true
    } catch (_: RuntimeException) {
        false
    } finally {
        probe.dispose()
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.overlayFallback(color: Color) =
    if (Platform.isLinux() && LocalAwtWindow.current?.isOpaque == true) background(color) else this

// Bracket Compose's native window creation. Other windows can be restored in the same AWT event.
@Composable
internal fun WindowRenderDefault(name: String, value: String?, content: @Composable () -> Unit) {
    if (value == null) return content()
    val properties = System.getProperties()
    var added = false
    DisposableEffect(name, value) {
        added = properties.putIfAbsent(name, value) == null
        onDispose {}
    }
    content()
    DisposableEffect(name, value) {
        if (added) properties.remove(name, value)
        onDispose {}
    }
}

private fun attachedDisplays() = runCatching {
    val env = GraphicsEnvironment.getLocalGraphicsEnvironment()
    env.screenDevices.sortedByDescending { it == env.defaultScreenDevice }
        .map { Display(it.getIDstring(), it.defaultConfiguration.bounds) }
        .filter { it.bounds.width > 0 && it.bounds.height > 0 }
}.getOrDefault(emptyList())

@Composable
private fun rememberDisplays(): List<Display> {
    val displays by produceState(remember { attachedDisplays() }) {
        while (true) {
            delay(3000)
            value = attachedDisplays()
        }
    }
    return displays
}

@Composable
internal fun DesktopWindows(model: PlayerModel, icon: Painter?, fullscreen: Boolean, owner: java.awt.Window?) {
    val desktop by remember(model) { model.state.map { it.desktop }.distinctUntilChanged() }
        .collectAsState(model.state.value.desktop)
    val presenting by remember(model) { model.state.map { it.presenting }.distinctUntilChanged() }
        .collectAsState(model.state.value.presenting)
    val lyrics by remember(model) { model.state.map { it.lyricWindow }.distinctUntilChanged() }
        .collectAsState(model.state.value.lyricWindow)
    LaunchedEffect(model, desktop.autoDisplay, desktop.displayId) {
        if (desktop.autoDisplay && desktop.displayId != null) {
            model.state.first { it.audio.playing }
            model.present(true)
        }
    }
    if (presenting || lyrics) {
        val displays = rememberDisplays()
        val screen = displays.find { it.id == desktop.displayId }
        if (presenting) {
            if (screen == null) LaunchedEffect(Unit) { model.displayUnavailable() }
            else if (!fullscreen) key(screen) {
                // Only one OpenGL window should drive Skiko's shared vsync on XWayland.
                val secondary = linuxWayland && displays.size > 1 && System.getProperty("skiko.vsync.enabled") == null
                WindowRenderDefault("skiko.vsync.enabled", if (secondary) "false" else null) {
                    PresentationWindow(model, icon, screen.bounds, displays.size > 1, paceFrames = secondary && owner == null)
                }
            }
        }
        if (lyrics && displays.isNotEmpty()) LyricWindow(model, icon, desktop, displays, owner)
    }
}

@Composable
internal fun DesktopWindowOptions(state: PlayerState, model: PlayerModel) {
    val settings = state.desktop
    val displays = rememberDisplays()
    val selected = displays.find { it.id == settings.displayId }
    val target = selected ?: displays.getOrNull(1) ?: displays.firstOrNull()
    val outputs by produceState(emptyMap<java.awt.Point, String>(), displays) {
        if (Hyprland.available) value = Hyprland.outputs()
    }
    Spacer(Modifier.height(9.dp))
    SettingsCard(tr("Второй экран")) {
        Text(tr("Отдельный плеер на выбранном мониторе. Esc закроет его."),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (displays.isNotEmpty()) {
            OptionRow(displays.mapIndexed { i, d ->
                d.id to tr("Экран {0} · {1} × {2}", outputs[d.bounds.location] ?: (i + 1).toString(),
                    d.bounds.width.toString(), d.bounds.height.toString())
            }, target?.id) { id -> model.setDesktop(settings.copy(displayId = id)) }
        }
        SettingsSwitch(tr("Открывать при запуске музыки"), tr("Один раз после начала воспроизведения."),
            settings.autoDisplay && selected != null) {
            model.setDesktop(settings.copy(autoDisplay = it, displayId = target?.id))
        }
        FilledTonalButton({
            if (!state.presenting) model.setDesktop(settings.copy(displayId = target?.id))
            model.present(!state.presenting)
        }, enabled = target != null || state.presenting) {
            PixelIcon(Glyph.Display, null, Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (state.presenting) tr("Закрыть второй экран") else tr("Открыть второй экран"))
        }
    }
    Spacer(Modifier.height(9.dp))
    SettingsCard(tr("Текст поверх окон")) {
        SettingsSwitch(tr("Показывать строку песни"), tr("Перетащи строку мышью на любой монитор."),
            state.lyricWindow, model::showLyricWindow)
        if (Platform.isWindows()) SettingsSwitch(tr("Пропускать нажатия"),
            tr("Мышь управляет окном под текстом. Выключи здесь, чтобы снова перетаскивать строку."), settings.clickThrough) {
            model.setDesktop(settings.copy(clickThrough = it))
        }
        GeometrySlider(tr("Размер текста"), settings.lyricFont, 16f..48f, " sp") {
            model.setDesktop(settings.copy(lyricFont = it))
        }
        GeometrySlider(tr("Ширина окна"), settings.lyricWidth, DesktopSettings.lyricWidths, " dp") {
            model.setDesktop(settings.copy(lyricWidth = it))
        }
        GeometrySlider(tr("Высота окна"), settings.lyricHeight, DesktopSettings.lyricHeights, " dp") {
            model.setDesktop(settings.copy(lyricHeight = it))
        }
        if (Platform.isLinux() && settings != settings.resetLyricSize()) {
            TextButton({ model.setDesktop(settings.resetLyricSize()) }) {
                Text(tr("Сбросить размеры окна"))
            }
        }
        Text(tr("Фон строки"), style = MaterialTheme.typography.titleSmall)
        OptionRow(listOf(LyricBackground.COVER to tr("Обложка"), LyricBackground.TINT to tr("Цвет обложки"),
            LyricBackground.CUSTOM to tr("Свой цвет")), settings.lyricBackground) {
            model.setDesktop(settings.copy(lyricBackground = it))
        }
        if (settings.lyricBackground == LyricBackground.CUSTOM) AccentPalette(settings.lyricColor) {
            model.setDesktop(settings.copy(lyricColor = it))
        }
        GeometrySlider(tr("Непрозрачность фона"), settings.lyricOpacity * 100f, 0f..100f, "%") {
            model.setDesktop(settings.copy(lyricOpacity = it / 100f))
        }
        if (settings.lyricBackground == LyricBackground.COVER) GeometrySlider(tr("Размытие обложки"), settings.lyricBlur, 0f..32f, " dp") {
            model.setDesktop(settings.copy(lyricBlur = it))
        }
        TextButton({ model.setDesktop(settings.copy(lyricX = null, lyricY = null)) }) {
            Text(tr("Вернуть строку вниз экрана"))
        }
    }
    Spacer(Modifier.height(9.dp))
    SettingsCard(tr("Игровой режим")) {
        SettingsSwitch(tr("Снизить нагрузку"), tr("Ограничить частоту эффектов F11 и отключить фоновую анимацию плеера."),
            settings.game) { model.setDesktop(settings.copy(game = it)) }
        if (settings.game) OptionRow(listOf(24, 30, 45, 60, 90, 120, 144).map { it to "$it FPS" }, settings.gameFps) {
            model.setDesktop(settings.copy(gameFps = it))
        }
    }
}

@Composable
private fun PresentationWindow(
    model: PlayerModel, icon: Painter?, screen: Rectangle, multipleDisplays: Boolean, paceFrames: Boolean,
) {
    val title = "ToneShelf · " + tr("Второй экран")
    // X11 expands a 1px AWT frame to 800px. Use Hyprland's minimum until the output is assigned.
    var placed by remember { mutableStateOf(!Hyprland.available) }
    val bounds = rememberWindowState(position = WindowPosition.Absolute(screen.x.dp, screen.y.dp),
        width = if (placed) screen.width.dp else 20.dp, height = if (placed) screen.height.dp else 20.dp)
    val close = { model.present(false) }
    Window(onCloseRequest = close, icon = icon, title = title, state = bounds,
        undecorated = true, resizable = false, onPreviewKeyEvent = {
            if (it.type == KeyEventType.KeyDown && it.key == Key.F11) { close(); true } else false
        }, onKeyEvent = {
            // A newly placed Linux window may receive keys before its player has focus.
            if (Platform.isLinux() && it.type == KeyEventType.KeyDown && it.key == Key.Escape) { close(); true } else false
        }) {
        if (Platform.isLinux()) LaunchedEffect(window) {
            while (!window.isShowing) delay(16)
            if (!Hyprland.present(title, screen)) {
                if (Hyprland.available && multipleDisplays) {
                    model.displayUnavailable()
                    return@LaunchedEffect
                }
                window.bounds = screen
                bounds.placement = WindowPlacement.Fullscreen
            }
            placed = true
        }
        if (!placed) return@Window
        val state by model.displayState.collectAsState(model.state.value)
        val options = state.appearance
        val motion = options.animations && !bounds.isMinimized
        // The shared clock stops in the tray. Pace the remaining animation without remapping the window.
        if (paceFrames && motion && state.audio.playing) LaunchedEffect(window) {
            val hz = window.graphicsConfiguration.device.displayMode.refreshRate.coerceIn(60, 240)
            val period = 1_000_000_000L / hz
            var next = 0L
            while (true) withFrameNanos {
                val remaining = next - System.nanoTime()
                if (remaining in 1..period) TimeUnit.NANOSECONDS.sleep(remaining)
                next = System.nanoTime() + period
            }
        }
        val cover = rememberArtwork(model, state.current, revision = state.artworkRevision,
            quality = ArtworkQuality.ORIGINAL, size = ArtworkSize.HERO)
        var keyboard by remember { mutableStateOf(false) }
        CompositionLocalProvider(LocalPixelMotion provides motion,
            LocalKeyboardFocus provides keyboard, LocalDownloadedPaths provides state.downloadedPaths) {
            PixelTheme(true, cover?.hue.takeIf { options.albumColors },
                if (options.albumColors && cover != null && cover.hue == null) 0x808080 else options.activeCustomAccentRgb) {
                Box(Modifier.fillMaxSize().onPreviewKeyEvent {
                    if (it.key == Key.Tab) keyboard = true
                    false
                }.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) keyboard = false
                    }
                }) {
                    ImmersivePlayer(state, model, cover, close, null, emptyList(), {})
                    if (options.scene.brand) AppBrand(icon, fullscreen = true)
                }
            }
        }
    }
}

internal fun DesktopSettings.resetLyricSize(): DesktopSettings {
    val defaults = DesktopSettings()
    return copy(lyricWidth = defaults.lyricWidth, lyricHeight = defaults.lyricHeight)
}

// A narrow monitor can temporarily constrain the axis the user left alone.
internal fun DesktopSettings.resizedLyrics(from: Rectangle, to: Rectangle) = copy(
    lyricX = to.x, lyricY = to.y,
    lyricWidth = if (from.width == to.width) lyricWidth else to.width.toFloat(),
    lyricHeight = if (from.height == to.height) lyricHeight else to.height.toFloat(),
)

internal fun lyricBounds(settings: DesktopSettings, screens: List<Rectangle>): Rectangle {
    val w = settings.lyricWidth.roundToInt()
    val h = settings.lyricHeight.roundToInt()
    val home = screens.first()
    val wanted = Rectangle(settings.lyricX ?: (home.x + (home.width - w) / 2),
        settings.lyricY ?: (home.y + home.height - h - 64), w, h)
    val target = screens.maxBy { screen ->
        val overlap = screen.intersection(wanted)
        overlap.width.coerceAtLeast(0).toLong() * overlap.height.coerceAtLeast(0)
    }
    return floatingBounds(wanted, listOf(target), w.coerceAtMost(target.width), h.coerceAtMost(target.height))
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun OverlayWindow(
    owner: java.awt.Window?, state: WindowState, title: String, icon: Painter?, onCloseRequest: () -> Unit,
    visible: Boolean = true, clickThrough: Boolean = false, resizable: Boolean = !clickThrough && !Platform.isLinux(),
    onPreviewKeyEvent: (KeyEvent) -> Boolean = { false },
    content: @Composable WindowScope.() -> Unit,
) {
    // X11 recreates the native peer when a translucent window crosses displays, freezing Compose.
    val transparent = !Platform.isLinux() || (linuxTransparency && rememberDisplays().size == 1)
    // On XWayland even opaque overlays can flash black when two OpenGL windows redraw together.
    val software = Platform.isLinux() && (transparent || linuxWayland)
    key(transparent, owner) {
        WindowRenderDefault("skiko.renderApi", if (software) "SOFTWARE" else null) {
            // XWayland keeps a modeless child above its owner. A hidden owner would hide the overlay in the tray.
            if (owner != null) {
                val dialog = remember(state) {
                    object : DialogState {
                        override var size by state::size
                        override var position by state::position
                    }
                }
                CompositionLocalProvider(LocalAwtWindow provides owner) {
                    DialogWindow(onCloseRequest, dialog, visible, title, icon, decoration = WindowDecoration.Undecorated(),
                        transparent = transparent, resizable = false, alwaysOnTop = true,
                        modalityType = DialogModalityType.Modeless, onPreviewKeyEvent = onPreviewKeyEvent, content = content)
                }
            } else {
                Window(onCloseRequest, state, visible, title, icon, undecorated = true, transparent = transparent,
                    resizable = resizable, alwaysOnTop = true, focusable = !clickThrough,
                    onPreviewKeyEvent = onPreviewKeyEvent, content = content)
            }
        }
    }
}

@Composable
private fun LyricWindow(model: PlayerModel, icon: Painter?, settings: DesktopSettings, displays: List<Display>, owner: java.awt.Window?) {
    val screens = remember(displays) { usableScreens().ifEmpty { displays.map { it.bounds } } }
    val fit = lyricBounds(settings, screens)
    val bounds = rememberWindowState(position = WindowPosition.Absolute(fit.x.dp, fit.y.dp),
        width = fit.width.dp, height = fit.height.dp)
    LaunchedEffect(screens, settings.lyricWidth, settings.lyricHeight, settings.lyricX == null) {
        val requested = androidx.compose.ui.unit.DpSize(fit.width.dp, fit.height.dp)
        bounds.size = requested
        bounds.position = WindowPosition.Absolute(fit.x.dp, fit.y.dp)
        snapshotFlow { bounds.position to bounds.size }.collectLatest { (position, size) ->
            if (position !is WindowPosition.Absolute || (Platform.isLinux() && size != requested)) return@collectLatest
            delay(150)
            val current = model.state.value.desktop
            val moved = current.copy(lyricX = position.x.value.roundToInt(), lyricY = position.y.value.roundToInt())
            val next = if (size == requested) moved else moved.copy(
                lyricWidth = size.width.value, lyricHeight = size.height.value).normalized()
            model.setDesktop(next)
            if (size != requested && next.lyricWidth == current.lyricWidth && next.lyricHeight == current.lyricHeight)
                bounds.size = requested
        }
    }
    val close = { model.showLyricWindow(false) }
    val clickThrough = Platform.isWindows() && settings.clickThrough
    OverlayWindow(owner, bounds, tr("Текст поверх окон"), icon, close, clickThrough = clickThrough,
        onPreviewKeyEvent = {
            if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) { close(); true } else false
        }) {
        LaunchedEffect(window) {
            window.minimumSize = java.awt.Dimension(DesktopSettings.lyricWidths.start.toInt(), DesktopSettings.lyricHeights.start.toInt())
        }
        LaunchedEffect(window, clickThrough) {
            if (!clickThrough) return@LaunchedEffect
            while (!window.isDisplayable) delay(25)
            if (!setLyricClickThrough(window, true)) {
                model.lyricPassThroughUnavailable()
                return@LaunchedEffect
            }
            try { kotlinx.coroutines.awaitCancellation() }
            finally { if (window.isDisplayable) setLyricClickThrough(window, false) }
        }
        val state by model.displayState.collectAsState(model.state.value)
        val cover = if (settings.lyricBackground == LyricBackground.CUSTOM) null else
            rememberArtwork(model, state.current, revision = state.artworkRevision, quality = ArtworkQuality.ORIGINAL,
                size = if (settings.lyricBackground == LyricBackground.TINT) ArtworkSize.HERO else ArtworkSize.CARD)
        CompositionLocalProvider(LocalPixelMotion provides (state.appearance.animations && !state.desktop.game && !bounds.isMinimized)) {
            PixelTheme(true, cover?.hue, if (cover != null && cover.hue == null) 0x808080 else null) {
                LinuxResizeBackground(window, MaterialTheme.colorScheme.surface)
                Box(Modifier.background(overlayHitArea).overlayFallback(MaterialTheme.colorScheme.surface)) {
                    WindowDraggableArea { FloatingLyrics(state, model, cover) }
                    if (!clickThrough) ToolIcon(Glyph.Close, tr("Закрыть"),
                        Modifier.align(Alignment.TopEnd).padding(8.dp).size(32.dp), tint = lyricInk(settings), onClick = close)
                    if (Platform.isLinux()) LinuxOverlayResizeHandles(window, DesktopSettings.lyricWidths, DesktopSettings.lyricHeights) { from, to ->
                        model.setDesktop(model.state.value.desktop.resizedLyrics(from, to))
                    }
                }
            }
        }
    }
}

internal fun lyricInk(settings: DesktopSettings) = if (settings.lyricBackground == LyricBackground.CUSTOM &&
    Color(settings.lyricColor or 0xff000000.toInt()).luminance() > .36f && settings.lyricOpacity > .45f) Color.Black else Color.White

@Composable
internal fun FloatingLyrics(state: PlayerState, model: PlayerModel, cover: CoverData?) {
    val settings = state.desktop
    val timeline = rememberLyricTimeline(state, model)
    val index = timeline.active.value
    val line = index?.let(timeline.rows::getOrNull)
    val end = index?.let { timeline.rows.getOrNull(it + 1)?.timeMs }
        ?: (state.audio.durationMs.takeIf { it > 0 } ?: state.current?.durationMs ?: 0L) - state.lyricsOffsetMs
    val motion = LocalPixelMotion.current && state.playback.lyricsMotion
    val opacity = settings.lyricOpacity
    val ink = lyricInk(settings)
    BoxWithConstraints(Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)), contentAlignment = Alignment.Center) {
        if (opacity > 0f) Box(Modifier.matchParentSize().alpha(opacity)) {
            when (settings.lyricBackground) {
                LyricBackground.COVER -> {
                    if (cover != null) Image(cover.image, null, Modifier.matchParentSize().blur(settings.lyricBlur.dp),
                        contentScale = ContentScale.Crop)
                    Spacer(Modifier.matchParentSize().background(Color.Black.copy(alpha = .64f)))
                }
                LyricBackground.TINT -> Spacer(Modifier.matchParentSize().background(MaterialTheme.colorScheme.primaryContainer))
                LyricBackground.CUSTOM -> Spacer(Modifier.matchParentSize().background(Color(settings.lyricColor or 0xff000000.toInt())))
            }
        }
        val font = settings.lyricFont
        val lineHeight = with(LocalDensity.current) { (font * 1.22f).sp.toDp() }
        val lines = ((maxHeight - 8.dp) / lineHeight).toInt().coerceAtLeast(1)
        val style = MaterialTheme.typography.titleLarge.copy(fontSize = font.sp, lineHeight = (font * 1.22f).sp,
            shadow = androidx.compose.ui.graphics.Shadow(if (ink == Color.White) Color.Black else Color.White.copy(alpha = .5f),
                blurRadius = 6f), textAlign = TextAlign.Center)
        AnimatedContent(line, Modifier.padding(horizontal = 42.dp), contentAlignment = Alignment.Center,
            transitionSpec = { routeEnter(motion) togetherWith routeExit(motion) }, label = "Desktop lyrics") { active ->
            if (active == null || active.text.isBlank()) {
                Text(state.current?.displayTitle() ?: tr("Пока тишина"), color = ink, style = style, maxLines = lines,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            } else {
                val scroll = rememberScrollState()
                val height = lineHeight * lines
                var layout by remember(active) { mutableStateOf<TextLayoutResult?>(null) }
                val page by remember(active, end, layout, timeline, lines) {
                    derivedStateOf {
                        val text = layout ?: return@derivedStateOf 0
                        if (text.lineCount <= lines) return@derivedStateOf 0
                        val now = (timeline.position?.value ?: 0L) - state.lyricsOffsetMs
                        val lineIndex = overlayLine(active, end, now, text.lineCount) { text.getLineForOffset(it) }
                        text.getLineTop((lineIndex / lines) * lines).roundToInt()
                    }
                }
                LaunchedEffect(page, scroll.maxValue) { scroll.scrollTo(page) }
                Box(Modifier.fillMaxWidth().heightIn(max = height).verticalScroll(scroll, enabled = false)) {
                    TimedLyricText(active, timeline.position, state.lyricsOffsetMs, ink, motion,
                        Modifier.fillMaxWidth(), style) { layout = it }
                }
            }
        }
    }
}

internal fun overlayLine(line: LyricLine, end: Long, now: Long, count: Int, lineForOffset: (Int) -> Int): Int {
    val word = line.words.lastOrNull { it.timeMs <= now }
    if (word != null) return lineForOffset(word.startIndex.coerceIn(0, line.text.length))
    val start = line.timeMs ?: return 0
    if (end <= start || line.words.isNotEmpty()) return 0
    return ((now - start).toDouble() / (end - start) * count).toInt().coerceIn(0, count - 1)
}
