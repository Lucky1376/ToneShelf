package pixelplayer.desktop.ui

import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import pixelplayer.desktop.library.parseLyrics

class PlayerVisualsTest {
    @Test
    fun `lyric position stays silent before intro and selects last duplicate`() {
        val timestamps = listOf(1_000L, 3_000L, 3_000L, 6_000L)
        assertEquals(-1, lyricIndex(timestamps, 999L))
        assertEquals(0, lyricIndex(timestamps, 1_000L))
        assertEquals(2, lyricIndex(timestamps, 3_000L))
        assertEquals(3, lyricIndex(timestamps, 12_000L))
        assertEquals(-1, lyricIndex(emptyList(), 1_000L))
    }

    @Test
    fun `instrumental notes respect the offset, marked breaks and timed words`() {
        val lyrics = parseLyrics("""
            [00:05.00]<00:05.00>First <00:07.00>line
            [00:16.00]Second line
            [00:31.00]Third line
            [00:35.00]
            [00:38.00]Last line
        """.trimIndent())
        val rows = timedLyricsWithInstrumentalRows(lyrics, start = -800L)
        val timestamps = rows.map { assertNotNull(it.timeMs) }
        assertEquals(listOf(-800L, 9_500L, 35_000L), rows.filter { it.text.isEmpty() }.map { it.timeMs })
        assertEquals("", rows[lyricIndex(timestamps, -800L)].text)
        assertEquals("First line", rows[lyricIndex(timestamps, 5_000L)].text)
        assertEquals("", rows[lyricIndex(timestamps, 9_500L)].text)
        assertEquals("Second line", rows[lyricIndex(timestamps, 30_999L)].text)
        assertEquals("Last line", rows[lyricIndex(timestamps, 38_000L)].text)
        assertEquals(lyrics, timedLyricsWithInstrumentalRows(lyrics, start = 4_800L).filterNot { it.timeMs == 9_500L })
    }

    @Test
    fun `color extraction ignores transparent pixels and honors a saturated cover`() {
        val empty = BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB)
        assertNull(artworkHue(empty))
        for (x in 0..3) for (y in 0..3) empty.setRGB(x, y, 0xFF1749CC.toInt())
        val hue = assertNotNull(artworkHue(empty))
        assertEquals(223f, hue, 4f)
    }
}
