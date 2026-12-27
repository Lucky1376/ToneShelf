package pixelplayer.desktop.ui

import java.awt.image.BufferedImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import pixelplayer.desktop.library.parseLyrics

class PlayerVisualsTest {
    @Test
    fun `artist sorting uses displayed credits and keeps duplicate playlist entries`() {
        val a = pixelplayer.desktop.library.Track("a", "One", artist = "A;B")
        val b = a.copy(path = "b", title = "Two", artist = "a, b")
        val c = a.copy(path = "c", title = "Three", artist = "Z")
        val songs = listOf(c, b, a, b)
        assertEquals(listOf(a, b, b, c), songs.sortedTracks(LibrarySort.Artist, false))
        assertEquals(listOf(c, b, b, a), songs.sortedTracks(LibrarySort.Artist, true))
    }

    @Test
    fun `compact and expanded lyrics share timing through offsets and backward seeks`() {
        val lines = parseLyrics("[00:01.00]<00:01.00>A <00:01.50>B\n[00:02.00]C\n[00:02.00]D")
        val clock = androidx.compose.runtime.mutableLongStateOf(1_249L)
        val timeline = LyricTimeline(lines, clock, 250L)
        assertNull(timeline.active.value)
        clock.longValue = 1_250L
        assertEquals(0, timeline.active.value)
        clock.longValue = 2_250L
        assertEquals(2, timeline.active.value)
        clock.longValue = 1_810L
        assertEquals(0, timeline.active.value)
        assertNull(LyricTimeline(emptyList(), null, 0).active.value)
    }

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
            [00:25.00]Third line
            [00:35.00]
            [00:38.00]Last line
        """.trimIndent())
        val rows = timedLyricsWithInstrumentalRows(lyrics, start = -800L, end = 46_200L)
        val timestamps = rows.map { assertNotNull(it.timeMs) }
        assertEquals(listOf(-800L, 9_500L, 35_000L), rows.filter { it.text.isEmpty() }.map { it.timeMs })
        assertEquals("", rows[lyricIndex(timestamps, -800L)].text)
        assertEquals("First line", rows[lyricIndex(timestamps, 5_000L)].text)
        assertEquals("", rows[lyricIndex(timestamps, 9_500L)].text)
        assertEquals("Second line", rows[lyricIndex(timestamps, 24_999L)].text)
        assertEquals("Last line", rows[lyricIndex(timestamps, 38_000L)].text)
        assertEquals(lyrics, timedLyricsWithInstrumentalRows(lyrics, start = 4_800L, end = null).filterNot { it.timeMs == 9_500L })
    }

    @Test
    fun `line-only lyrics get notes in a long gap and after the last line`() {
        val lyrics = parseLyrics("""
            [00:15.980]First line
            [00:48.570]Second line
            [01:11.590]Third line
            [01:14.090]Last line
        """.trimIndent())
        val rows = timedLyricsWithInstrumentalRows(lyrics, start = 0L, end = 123_000L)
        val timestamps = rows.map { assertNotNull(it.timeMs) }
        assertEquals(listOf(0L, 19_980L, 52_570L, 78_090L), rows.filter { it.text.isEmpty() }.map { it.timeMs })
        assertEquals("First line", rows[lyricIndex(timestamps, 19_979L)].text)
        assertEquals("", rows[lyricIndex(timestamps, 25_000L)].text)
        assertEquals("Second line", rows[lyricIndex(timestamps, 48_570L)].text)
        assertEquals("Last line", rows[lyricIndex(timestamps, 78_089L)].text)
        assertEquals("", rows[lyricIndex(timestamps, 90_000L)].text)
        assertEquals("Last line", timedLyricsWithInstrumentalRows(lyrics, start = 0L, end = null).last().text)
    }

    @Test
    fun `sparse red details on white artwork do not select a red palette`() {
        val drawing = BufferedImage(36, 36, BufferedImage.TYPE_INT_RGB)
        for (x in 0..35) for (y in 0..35) drawing.setRGB(x, y, if (y == 0) 0xFF2244 else 0xFAFAFA)
        assertNull(artworkHue(drawing))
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
