package pixelplayer.desktop.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlinx.serialization.json.Json
import pixelplayer.desktop.AppearanceSettings
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccentThemeTest {
    @Test
    fun independentLineAndHeadingChoicesKeepTheBaseStyleIntact() {
        val base = androidx.compose.ui.text.TextStyle(fontSize = 20.sp, lineHeight = 24.sp)
        val design = org.toneshelf.library.ReadingStyle(
            title = "narrow", active = org.toneshelf.library.LineType("wide", 120, 600, 2)
        )
        assertEquals(24.sp, design.active.style(base).fontSize)
        assertEquals(600, design.active.style(base).fontWeight?.weight)
        assertEquals(base, design.other.style(base))
        assertTrue(design.active.style(base).fontFamily != org.toneshelf.library.readingFace(design.title))
        assertEquals(31.sp, design.active.copy(size = 10000).style(base).fontSize)
    }
    @Test
    fun `hex picker accepts complete RGB values and rejects partial or invalid input`() {
        assertEquals(0x10ABDF, parseAccentHex("#10abdf"))
        assertEquals(0xABCDEF, parseAccentHex("abcdef"))
        assertNull(parseAccentHex("#abc"))
        assertNull(parseAccentHex("10ABDFZZ"))
        assertNull(parseAccentHex("zzzzzz"))
        assertNull(parseAccentHex("-FFFFF"))
    }

    @Test
    fun `legacy profile keeps album color choice and a new RGB value round trips`() {
        val legacy = Json.decodeFromString<AppearanceSettings>("""{"albumColors":false}""").normalized()
        assertFalse(legacy.albumColors)
        assertNull(legacy.customAccentRgb)
        val chosen = legacy.copy(customAccentRgb = 0x2266CC)
        assertEquals(chosen, Json.decodeFromString<AppearanceSettings>(Json.encodeToString(chosen)).normalized())
        assertNull(legacy.copy(customAccentRgb = -1).normalized().customAccentRgb)
        assertNull(legacy.copy(customAccentRgb = 0x1000000).normalized().customAccentRgb)
    }

    @Test
    fun `custom hues and grayscale seeds produce readable light and dark accents`() {
        val seeds = listOf(0xFFFF00, 0x00FF00, 0x0000FF, 0xFF0000, 0x000000, 0xFFFFFF, 0x777777)
        for (dark in listOf(false, true)) {
            for (rgb in seeds) {
                val scheme = pixelColorScheme(dark, coverHue = 195f, customAccentRgb = rgb)
                assertTrue(contrast(scheme.primary, scheme.onPrimary) >= 4.5, "primary roles for $rgb in dark=$dark")
                assertTrue(contrast(scheme.primaryContainer, scheme.onPrimaryContainer) >= 4.5, "container roles for $rgb in dark=$dark")
            }
            val gray = pixelColorScheme(dark, coverHue = null, customAccentRgb = 0x777777).primary
            assertEquals(gray.red, gray.green, .001f)
            assertEquals(gray.red, gray.blue, .001f)
        }
    }

    private fun contrast(first: Color, second: Color): Float {
        val a = first.luminance()
        val b = second.luminance()
        return (maxOf(a, b) + .05f) / (minOf(a, b) + .05f)
    }
}
