package pixelplayer.desktop.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import pixelplayer.desktop.online.LyricsSearchResult
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LrcTimingTest {
    @Test
    fun `word ranges retain untimed text spaces offsets and closing timestamps`() {
        val line = parseLyrics("[offset:100]\n[00:02.000] intro <00:02.100> One <00:02.500>two<00:03.000>").single()
        assertEquals("intro  One two", line.text)
        assertEquals(listOf(2_200L, 2_600L), line.words.map { it.timeMs })
        assertEquals(listOf(2_600L, 3_100L), line.words.map { it.endMs })
        assertEquals(listOf("One", "two"), line.words.map {
            line.text.substring(it.startIndex, it.startIndex + it.text.length)
        })
        assertTrue(parseLyrics("[00:02]line only").single().words.isEmpty())
        assertTrue(parseLyrics("[00:02]<00:02>   <00:03>").single().words.isEmpty())
    }
    @Test
    fun `editing repeated line preserves metadata and shifts only its inline markers`() {
        val source = "[ar:Example]\r\n[offset:100]\r\n[00:02.000][00:04.000]<00:02.100>First <00:02.500>line\r\n[00:08.000]Next"
        val row = editableLrcRows(source).first()
        val changed = editLrcTime(source, row, 2_500)
        assertTrue(changed.startsWith("[ar:Example]\r\n[offset:100]\r\n"))
        assertTrue("[00:04.000]<00:02.100>First <00:02.500>line" in changed)
        assertTrue("[00:02.400]<00:02.500>First <00:02.900>line" in changed)
        assertEquals(listOf(2_500L, 4_100L, 8_100L), editableLrcRows(changed).map { it.timeMs })
        assertEquals(listOf(2_600L, 3_000L), parseLyrics(changed).first().words.map { it.timeMs })
    }

    @Test
    fun `search badges distinguish enhanced lyrics from line-only alternatives`() {
        val result = LyricsSearchResult(1, "Song", "Artist", "", null, "Plain", "[00:02]line", false)
        assertFalse(result.hasWordTiming)
        assertFalse(result.copy(synced = null).hasWordTiming)
        assertTrue(result.copy(synced = "[00:02]<00:02>One <00:03>line").hasWordTiming)
    }

    @Test
    fun `validation rejects invalid timestamp fields and plain lyrics`() {
        assertEquals(62_300L, parseLrcEditorTime("1:02.3"))
        assertEquals("01:02.300", formatLrcEditorTime(62_300L))
        assertNull(parseLrcEditorTime("00:60.000"))
        assertTrue(editableLrcRows("plain lyrics").isEmpty())
    }
}
