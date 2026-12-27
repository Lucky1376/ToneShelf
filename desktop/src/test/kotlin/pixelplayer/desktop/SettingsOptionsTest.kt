package pixelplayer.desktop

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsOptionsTest {
    @Test
    fun `first launch and reset use the new appearance without rewriting older profiles`(@org.junit.jupiter.api.io.TempDir dir: java.nio.file.Path) {
        val store = PreferencesStore(dir.resolve("preferences.json"))
        val fresh = store.read()
        val look = fresh.appearance
        assertEquals(AppearanceSettings.Default, look)
        assertEquals(null, fresh.theme)
        assertEquals(ArtworkShape.ROUNDED, look.artworkShape)
        assertEquals(50f, look.artworkCornerRadiusDp)
        assertEquals(115f, look.playerHeightPercent)
        assertEquals(80f, look.dockHeightDp)
        assertEquals(5f, look.seekThicknessDp)
        assertEquals(MinimizeBehavior.TRAY, look.minimizeBehavior)
        assertEquals(PlayerAlignment.CENTER, look.playerAlignment)
        assertTrue(look.fileInfo && look.wavySeek && look.animations && look.albumColors && !look.playerOnLeft)
        store.write(fresh)
        assertEquals(look, store.read().appearance)
        store.write(Preferences(appearance = AppearanceSettings(animations = false)))
        assertEquals(AppearanceSettings(animations = false), store.read().appearance)
    }

    @Test
    fun `search finds settings by names used in the controls`() {
        assertTrue(SettingsSection.APPEARANCE.matches("ФОРМА обложки"))
        assertTrue(SettingsSection.APPEARANCE.matches("Второй монитор"))
        assertTrue(SettingsSection.APPEARANCE.matches("текст поверх окон"))
        assertTrue(SettingsSection.APPEARANCE.matches("игровой FPS"))
        val windows = com.sun.jna.Platform.isWindows()
        assertEquals(windows, SettingsSection.APPEARANCE.matches("Пропускать нажатия"))
        for (term in listOf("Звук по устройствам", "Отдельное звучание", "Устройство вывода", "Профили звука")) {
            assertEquals(windows, SettingsSection.EQUALIZER.matches(term), term)
        }
        assertTrue(SettingsSection.LYRICS.matches("автопрокрутка"))
        assertTrue(SettingsSection.LIBRARY.matches("jellyfin"))
        assertTrue(SettingsSection.PLAYBACK.matches("ТАЙМЕР СНА"))
        assertFalse(SettingsSection.LIBRARY.matches("таймер сна"))
    }

    @Test
    fun `unsupported seek steps imported from a backup use the default`() {
        assertEquals(5, PlaybackSettings(seekStepSeconds = -1).normalized().seekStepSeconds)
        assertEquals(15, PlaybackSettings(seekStepSeconds = 15).normalized().seekStepSeconds)
    }

    @Test
    fun `legacy lyrics size migrates while new numeric sizes stay within slider bounds`() {
        val legacy = Json.decodeFromString<PlaybackSettings>("""{"lyricsSize":"LARGE"}""")
        assertEquals(36f, legacy.lyricsFontSizeSp)
        assertEquals(.6f, legacy.lyricsInactiveOpacity)
        assertEquals(.1f, legacy.copy(lyricsInactiveOpacity = -2f).normalized().lyricsInactiveOpacity)
        assertEquals(1f, legacy.copy(lyricsInactiveOpacity = 2f).normalized().lyricsInactiveOpacity)
        assertEquals(.6f, legacy.copy(lyricsInactiveOpacity = Float.NaN).normalized().lyricsInactiveOpacity)
        assertEquals(42f, legacy.copy(lyricsFontSizeSp = 57f).normalized().lyricsFontSizeSp)
        assertEquals(23f, legacy.copy(lyricsFontSizeSp = 23f).normalized().lyricsFontSizeSp)
    }

    @Test
    fun `lyric blur distance preserves old profiles and stays within the slider range`() {
        val legacy = Json.decodeFromString<PlaybackSettings>("""{"lyricsDistanceBlur":true}""")
        assertEquals(2, legacy.lyricsBlurNearLines)
        assertEquals(0, legacy.copy(lyricsBlurNearLines = -2).normalized().lyricsBlurNearLines)
        assertEquals(8, legacy.copy(lyricsBlurNearLines = 12).normalized().lyricsBlurNearLines)
    }

    @Test
    fun `appearance backups restore defaults and keep geometry within player bounds`() {
        val saved = Json.decodeFromString<AppearanceSettings>("""{"artworkShape":"BLOSSOM","artworkPetalCount":51,"dockHeightDp":500}""").normalized()
        assertEquals(ArtworkShape.BLOSSOM, saved.artworkShape)
        assertEquals(16, saved.artworkPetalCount)
        assertEquals(120f, saved.dockHeightDp)
        assertEquals(28f, saved.artworkCornerRadiusDp)
        assertFalse(saved.artistAlbumCoverFallback)
    }
}
