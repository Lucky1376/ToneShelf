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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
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
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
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
import pixelplayer.desktop.platform.setLyricClickThrough

internal data class Display(val id: String, val bounds: Rectangle)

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

internal fun Modifier.overlayFallback(color: Color) =
    if (Platform.isLinux() && !linuxTransparency) background(color) else this

@Composable
internal fun overlayTransparency(): Boolean {
    if (!Platform.isLinux()) return true
    if (!linuxTransparency) return false
    // Transparent OpenGL layers can be invisible on X11. Limit software rendering to overlay creation.
    DisposableEffect(Unit) {
        val properties = System.getProperties()
        if (properties.putIfAbsent("skiko.renderApi", "SOFTWARE") == null) {
            java.awt.EventQueue.invokeLater { properties.remove("skiko.renderApi", "SOFTWARE") }
        }
        onDispose {}
    }
    return true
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
internal fun DesktopWindows(model: PlayerModel, icon: Painter?, fullscreen: Boolean) {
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
            else if (!fullscreen) key(screen) { PresentationWindow(model, icon, screen.bounds) }
        }
        if (lyrics && displays.isNotEmpty()) LyricWindow(model, icon, desktop, displays)
    }
}

@Composable
internal fun DesktopWindowOptions(state: PlayerState, model: PlayerModel) {
    val settings = state.desktop
    val displays = rememberDisplays()
    val selected = displays.find { it.id == settings.displayId }
    val target = selected ?: displays.getOrNull(1) ?: displays.firstOrNull()
    Spacer(Modifier.height(9.dp))
    SettingsCard(tr("Второй экран")) {
        Text(tr("Отдельный плеер на выбранном мониторе. Esc закроет его."),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (displays.isNotEmpty()) {
            OptionRow(displays.mapIndexed { i, d ->
                d.id to tr("Экран {0} · {1} × {2}", i + 1, d.bounds.width.toString(), d.bounds.height.toString())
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
        GeometrySlider(tr("Ширина окна"), settings.lyricWidth, 320f..1600f, " dp") {
            model.setDesktop(settings.copy(lyricWidth = it))
        }
        GeometrySlider(tr("Высота окна"), settings.lyricHeight, 60f..540f, " dp") {
            model.setDesktop(settings.copy(lyricHeight = it))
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
private fun PresentationWindow(model: PlayerModel, icon: Painter?, screen: Rectangle) {
    val bounds = rememberWindowState(position = WindowPosition.Absolute(screen.x.dp, screen.y.dp),
        width = screen.width.dp, height = screen.height.dp)
    val close = { model.present(false) }
    // A borderless window keeps the selected screen independent of the main window's placement.
    Window(onCloseRequest = close, icon = icon, title = "ToneShelf · " + tr("Второй экран"), state = bounds,
        undecorated = true, resizable = false, onPreviewKeyEvent = {
            if (it.type == KeyEventType.KeyDown && it.key == Key.F11) { close(); true } else false
        }) {
        val state by model.displayState.collectAsState(model.state.value)
        val options = state.appearance
        val cover = rememberArtwork(model, state.current, revision = state.artworkRevision,
            quality = ArtworkQuality.ORIGINAL, size = ArtworkSize.HERO)
        var keyboard by remember { mutableStateOf(false) }
        CompositionLocalProvider(LocalPixelMotion provides (options.animations && !bounds.isMinimized),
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

@Composable
private fun LyricWindow(model: PlayerModel, icon: Painter?, settings: DesktopSettings, displays: List<Display>) {
    val screens = remember(displays) { usableScreens().ifEmpty { displays.map { it.bounds } } }
    val fit = lyricBounds(settings, screens)
    val bounds = rememberWindowState(position = WindowPosition.Absolute(fit.x.dp, fit.y.dp),
        width = fit.width.dp, height = fit.height.dp)
    LaunchedEffect(screens, settings.lyricWidth, settings.lyricHeight, settings.lyricX == null) {
        val requested = androidx.compose.ui.unit.DpSize(fit.width.dp, fit.height.dp)
        bounds.size = requested
        bounds.position = WindowPosition.Absolute(fit.x.dp, fit.y.dp)
        snapshotFlow { bounds.position to bounds.size }.collectLatest { (position, size) ->
            if (position !is WindowPosition.Absolute) return@collectLatest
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
    Window(onCloseRequest = close, state = bounds, icon = icon, title = tr("Текст поверх окон"),
        transparent = overlayTransparency(), undecorated = true, resizable = !clickThrough, alwaysOnTop = true,
        focusable = !clickThrough, onPreviewKeyEvent = {
            if (it.type == KeyEventType.KeyDown && it.key == Key.Escape) { close(); true } else false
        }) {
        LaunchedEffect(window) { window.minimumSize = java.awt.Dimension(320, 60) }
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
                Box(Modifier.background(overlayHitArea).overlayFallback(MaterialTheme.colorScheme.surface)) {
                    WindowDraggableArea { FloatingLyrics(state, model, cover) }
                    if (!clickThrough) ToolIcon(Glyph.Close, tr("Закрыть"),
                        Modifier.align(Alignment.TopEnd).padding(8.dp).size(32.dp), tint = lyricInk(settings), onClick = close)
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
