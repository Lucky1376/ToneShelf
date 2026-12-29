package pixelplayer.desktop

import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.io.TempDir
import kotlin.test.*

class PlayerStyleTest {
    @Test fun onlyVisualSettingsRoundTrip(@TempDir dir: Path) {
        val theme = AppearanceSettings.Default.copy(visualizer = Visualizer.BLOOM, realWaveform = true, albumColors = false,
            customAccentRgb = 0xffc162, artworkQuality = ArtworkQuality.ORIGINAL, miniWidthDp = 518f)
        val source = PlayerState(dark = true, appearance = theme, folders = listOf("private-folder"),
            playback = PlaybackSettings(lyricsBlur = true, lyricsInactiveOpacity = .32f, seekStepSeconds = 30))
        val preset = PlayerStyle.capture("  Сумерки ", source)
        val file = dir.resolve("tone.json")
        preset.write(file)
        val text = Files.readString(file)
        for (hidden in listOf("private-folder", "seekStepSeconds", "artworkQuality", "minimizeBehavior", "volume")) {
            assertFalse(hidden in text)
        }
        val imported = PlayerStyle.read(file)
        assertEquals(preset, imported)
        assertEquals("Сумерки", imported.name)
        val profile = PreferencesStore(dir.resolve("preferences.json"))
        assertTrue(profile.read().styles.isEmpty())
        profile.write(Preferences(styles = listOf(imported)))
        assertEquals(preset, profile.read().styles.single())
        val original = PlayerState(volume = .41f, dark = false, appearance = AppearanceSettings(artworkQuality = ArtworkQuality.ECONOMY),
            playback = PlaybackSettings(rememberPosition = false, seekStepSeconds = 10))
        val result = imported.applyTo(original)
        assertEquals(original.volume, result.volume)
        assertTrue(result.playback.lyricsBlur && result.dark == true)
        assertEquals(10, result.playback.seekStepSeconds)
        assertFalse(result.playback.rememberPosition)
        assertEquals(518f, result.appearance.miniWidthDp)
        assertEquals(Visualizer.BLOOM, result.appearance.visualizer)
        assertEquals(ArtworkQuality.ECONOMY, result.appearance.artworkQuality)
        assertEquals(MinimizeBehavior.TASKBAR, result.appearance.minimizeBehavior)
        assertTrue(SettingsSection.APPEARANCE.matches("Визуализатор"))
    }

    @Test fun badFilesCannotDestroyAnEarlierExport(@TempDir dir: Path) {
        val path = dir.resolve("style.json")
        Files.writeString(path, "{}")
        assertFails { PlayerStyle.read(path) }
        assertFails { writeExport(path) { Files.writeString(it, "partial"); error("broken") } }
        assertEquals("{}", Files.readString(path))
        Files.writeString(path, "x".repeat(32_769))
        assertFails { PlayerStyle.read(path) }
        val normalized = AppearanceSettings(miniOpacity = 0f, miniWidthDp = Float.NaN, beatStrength = 12f).normalized()
        assertEquals(.45f, normalized.miniOpacity)
        assertEquals(390f, normalized.miniWidthDp)
        assertEquals(1f, normalized.beatStrength)
        assertFalse(validStyleName("a\nb"))
    }
}
