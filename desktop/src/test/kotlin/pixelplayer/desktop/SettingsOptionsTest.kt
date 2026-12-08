package pixelplayer.desktop

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsOptionsTest {
    @Test
    fun `search finds settings by names used in the controls`() {
        assertTrue(SettingsSection.APPEARANCE.matches("ФОРМА обложки"))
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
