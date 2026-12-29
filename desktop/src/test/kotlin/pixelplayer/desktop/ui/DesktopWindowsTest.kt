package pixelplayer.desktop.ui

import kotlinx.serialization.json.Json
import pixelplayer.desktop.DesktopSettings
import pixelplayer.desktop.LyricBackground
import androidx.compose.ui.graphics.Color
import pixelplayer.desktop.SceneSettings
import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopWindowsTest {
    @Test fun verticalResizePreservesPreferredWidthOnANarrowMonitor() {
        val settings = DesktopSettings(lyricWidth = 1600f)
        val fitted = lyricBounds(settings, listOf(Rectangle(1366, 1080)))
        val resized = fitted.dragOverlayEdge(0, -1, 0, -43, DesktopSettings.lyricWidths, DesktopSettings.lyricHeights)
        assertEquals(1366, fitted.width)
        val saved = settings.resizedLyrics(fitted, resized)
        assertEquals(1600f, saved.lyricWidth)
        assertEquals(151f, saved.lyricHeight)
        assertEquals(1600, lyricBounds(saved, listOf(Rectangle(1920, 1080))).width)
    }

    @Test fun lyricsResizeAndResetWithoutMovingTheSavedPositionOrChangingTheFont() {
        val settings = DesktopSettings(lyricX = -1200, lyricY = 500, lyricFont = 30f, lyricOpacity = .4f)
        val rect = lyricBounds(settings, listOf(Rectangle(-1920, 0, 1920, 1080)))
        assertEquals(Rectangle(-1200, 500, 820, 108), rect)
        val resized = rect.dragOverlayEdge(1, 1, 1200, 500, DesktopSettings.lyricWidths, DesktopSettings.lyricHeights)
        assertEquals(Rectangle(-1200, 500, 1600, 540), resized)
        assertEquals(settings, settings.copy(lyricWidth = 1600f, lyricHeight = 540f).resetLyricSize())
    }

    @Test fun lyricSizeAndCustomBackgroundAreIndependentOfTheFontAndTheme() {
        val settings = Json.decodeFromString<DesktopSettings>("""{"lyricHeight":152,"lyricBackground":"CUSTOM","lyricColor":16777215}""")
        val screen = listOf(Rectangle(0, 0, 1920, 1080))
        assertEquals(152, lyricBounds(settings.copy(lyricFont = 48f), screen).height)
        assertEquals(Color.Black, lyricInk(settings))
        assertEquals(Color.White, lyricInk(settings.copy(lyricColor = 0)))
        assertEquals(Color.White, lyricInk(settings.copy(lyricBackground = LyricBackground.TINT)))
        assertEquals(60f, settings.copy(lyricHeight = -30f).normalized().lyricHeight)
        assertEquals(108f, Json.decodeFromString<DesktopSettings>("{}").lyricHeight)
    }

    @Test fun wheelZoomKeepsOtherOptionsAndTheSliderLimits() {
        val scene = SceneSettings(title = false, textLeft = true)
        assertEquals(scene.copy(artworkScale = 1.05f), scene.zoomed(-1f))
        assertEquals(.55f, scene.copy(artworkScale = .55f).zoomed(1f).artworkScale)
        assertEquals(1.15f, scene.copy(artworkScale = 1.14f).zoomed(-1f).artworkScale)
        assertEquals(pixelplayer.desktop.ArtworkShape.entries.toList(), coverShapeChoices().map { it.first })
    }

    @Test fun gameBudgetLimitsVisualFramesOnBothFastAndSlowDisplays() {
        for (rate in listOf(60, 120, 144, 240)) for (limit in listOf(24, 30, 45, 60, 90, 120, 144)) {
            var next = 0L
            var frames = 0
            repeat(rate * 5) { i ->
                val now = 1_000_000_000L + i * 1_000_000_000L / rate
                val deadline = nextVisualFrame(now, next, 1_000_000_000L / limit)
                if (deadline != next) frames++
                next = deadline
            }
            assertEquals(minOf(rate, limit) * 5, frames, "$rate Hz / $limit FPS")
        }
    }

    @Test fun longLyricsFollowTimedWordsOrTheLineDuration() {
        val line = pixelplayer.desktop.library.LyricLine(1000L, "A B C D E", listOf(
            pixelplayer.desktop.library.LyricWord(1000, "A", 0, 1700),
            pixelplayer.desktop.library.LyricWord(2000, "D", 6, 2500)))
        assertEquals(0, overlayLine(line, 5000, 1900, 5) { it / 2 })
        assertEquals(3, overlayLine(line, 5000, 2100, 5) { it / 2 })
        assertEquals(4, overlayLine(line.copy(words = emptyList()), 5000, 4400, 5) { 0 })
    }

    @Test fun lyricsFollowTheSelectedScreenAndStayReachableAfterDisconnect() {
        val home = Rectangle(0, 0, 1366, 738)
        val second = Rectangle(-1920, -180, 1920, 1080)
        val settings = DesktopSettings(lyricX = -1600, lyricY = 500, lyricWidth = 1550f)
        assertTrue(second.contains(lyricBounds(settings, listOf(home, second))))
        assertTrue(home.contains(lyricBounds(settings, listOf(home))))
        assertTrue(home.contains(lyricBounds(DesktopSettings(), listOf(home))))
    }

    @Test fun savedOptionsHaveSafeBounds() {
        assertEquals(1f, Json.decodeFromString<SceneSettings>("{}").artworkScale)
        assertEquals(.55f, SceneSettings(artworkScale = -.3f).normalized().artworkScale)
        assertEquals(1f, SceneSettings(intensity = Float.NaN).normalized().intensity)
        assertEquals(15, DesktopSettings(gameFps = 0).normalized().gameFps)
    }
}
