package pixelplayer.desktop.ui

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import java.awt.Frame
import java.awt.MouseInfo
import java.awt.Rectangle
import kotlinx.coroutines.delay
import pixelplayer.desktop.ArtworkQuality
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.SettingsSection
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.platform.activateWindow
import pixelplayer.desktop.usableScreens

internal sealed interface QuickTarget {
    data class Library(val destination: LibraryDestination) : QuickTarget
    data class Player(val stage: Stage) : QuickTarget
    data class Settings(val section: SettingsSection?) : QuickTarget
    data class Journal(val route: JournalRoute) : QuickTarget
    data object Fullscreen : QuickTarget
}

internal fun searchWindowBounds(area: Rectangle): Rectangle {
    val width = minOf(610, area.width)
    val height = minOf(520, area.height)
    return Rectangle(area.x + (area.width - width) / 2, area.y + (area.height - height) / 2, width, height)
}

@Composable
internal fun QuickSearchWindow(
    model: PlayerModel, frame: Frame, icon: Painter?, fullscreen: Boolean, toggleMini: () -> Unit,
    navigate: (QuickTarget) -> Unit, close: () -> Unit,
) {
    val area = remember {
        val screens = usableScreens()
        val at = if (frame.isActive) java.awt.Point(frame.x + frame.width / 2, frame.y + frame.height / 2)
            else MouseInfo.getPointerInfo()?.location
        searchWindowBounds(screens.firstOrNull { at != null && it.contains(at) } ?: screens.firstOrNull() ?: frame.bounds)
    }
    val bounds = rememberWindowState(position = WindowPosition.Absolute(area.x.dp, area.y.dp),
        width = area.width.dp, height = area.height.dp)
    Window(close, state = bounds, title = "ToneShelf · " + tr("Быстрый поиск"), icon = icon,
        undecorated = true, transparent = overlayTransparency(), resizable = false, alwaysOnTop = true) {
        LaunchedEffect(window) {
            while (!window.isShowing) delay(16)
            activateWindow(window)
        }
        var active by remember { mutableStateOf(false) }
        val focused = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(focused) {
            if (focused) active = true else if (active) close()
        }
        val state by model.displayState.collectAsState(model.state.value)
        val look = state.appearance
        val art = if (look.albumColors) rememberArtwork(model, state.current, revision = state.artworkRevision,
            size = ArtworkSize.HERO, quality = ArtworkQuality.ORIGINAL) else null
        CompositionLocalProvider(LocalArtworkRevision provides state.artworkRevision,
            LocalArtworkQuality provides look.artworkQuality, LocalPixelMotion provides (look.animations && !state.desktop.game)) {
            PixelTheme(if (fullscreen) true else state.dark, art?.hue,
                if (art != null && art.hue == null) 0x808080 else look.activeCustomAccentRgb) {
                QuickSearchPanel(state, model, toggleMini, navigate, close)
            }
        }
    }
}

@Composable
internal fun QuickSearchPanel(
    state: PlayerState, model: PlayerModel, toggleMini: () -> Unit, navigate: (QuickTarget) -> Unit, close: () -> Unit,
) {
    fun library(destination: LibraryDestination) = navigate(QuickTarget.Library(destination))
    val action = tr("Действие")
    val commands = buildList {
        if (state.current != null) {
            add(QuickHit(if (state.audio.playing) tr("Пауза") else tr("Продолжить"), action,
                if (state.audio.playing) Glyph.Pause else Glyph.Play, action = model::togglePlayback))
            add(QuickHit(tr("Текст"), action, Glyph.Lyrics) {
                navigate(QuickTarget.Player(Stage.Lyrics))
            })
            add(QuickHit(tr("Очередь"), action, Glyph.Queue) {
                navigate(QuickTarget.Player(Stage.Queue))
            })
            add(QuickHit(tr("На весь экран (F11)"), action, Glyph.Fullscreen,
                action = { navigate(QuickTarget.Fullscreen) }))
            add(QuickHit(tr("Плавающий мини-плеер"), action, Glyph.MiniWindow, action = toggleMini))
            add(QuickHit(tr("Плавающая строка"), if (state.lyricWindow) tr("Скрыть") else tr("Показать"), Glyph.Lyrics) {
                model.showLyricWindow(!model.state.value.lyricWindow)
            })
        }
        add(QuickHit(tr("Игровой режим"), if (state.desktop.game) tr("Выключить") else tr("Включить"), Glyph.Display) {
            val desktop = model.state.value.desktop
            model.setDesktop(desktop.copy(game = !desktop.game))
        })
        add(QuickHit(tr("Музыкальные эпохи"), tr("Статистика"), Glyph.Spectrum) {
            navigate(QuickTarget.Journal(JournalRoute.Eras))
        })
        add(QuickHit("ToneShelf Wrapped", tr("Статистика"), Glyph.Stats) {
            navigate(QuickTarget.Journal(JournalRoute.Wrapped))
        })
        for (tab in LibraryTab.entries) if (tab != LibraryTab.Server || state.serverLabel != null) {
            add(QuickHit(tab.label, tr("Медиатека"), tab.glyph) { library(LibraryDestination.Section(tab)) })
        }
        add(QuickHit(tr("Настройки"), action, Glyph.Settings) { navigate(QuickTarget.Settings(null)) })
    }
    QuickSearch(state, model, commands, ::library, { navigate(QuickTarget.Settings(it)) }, close)
}
