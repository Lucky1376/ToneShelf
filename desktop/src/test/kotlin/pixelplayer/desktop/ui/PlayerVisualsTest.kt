package pixelplayer.desktop.ui

import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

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
    fun `color extraction ignores transparent pixels and honors a saturated cover`() {
        val empty = BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB)
        assertNull(artworkHue(empty))
        for (x in 0..3) for (y in 0..3) empty.setRGB(x, y, 0xFF1749CC.toInt())
        val hue = assertNotNull(artworkHue(empty))
        assertEquals(223f, hue, 4f)
    }
}
