package com.lostf1sh.pixelplayeross.presentation.components

import com.lostf1sh.pixelplayeross.data.model.BackgroundVocals
import com.lostf1sh.pixelplayeross.data.model.SyncedLine
import com.lostf1sh.pixelplayeross.data.model.SyncedWord
import org.junit.Assert.assertEquals
import org.junit.Test

class TimedLyricsRowsTest {
    @Test
    fun insertsIntroLongPauseAndOutroButKeepsShortPause() {
        val lines = listOf(
            SyncedLine(3_000, "First"),
            SyncedLine(20_000, "Second"),
            SyncedLine(23_000, "Third"),
        )

        val rows = timedLyricsWithInstrumentalRows(lines, offsetMs = 500, durationMs = 40_000)

        assertEquals(listOf(500, 7_000, 27_000), rows.filter { it.line.isBlank() }.map { it.time })
        assertEquals(lines, rows.filter { it.line.isNotBlank() })
    }

    @Test
    fun usesLastWordAndRespectsExtendedBackingVocals() {
        val lines = listOf(
            SyncedLine(0, "Solo", words = listOf(SyncedWord(3_000, "Solo"))),
            SyncedLine(12_000, "Duet", words = listOf(SyncedWord(12_000, "Duet")),
                background = BackgroundVocals("ah", listOf(SyncedWord(12_500, "ah", endTime = 19_500)))),
            SyncedLine(25_000, "Last"),
        )

        val rows = timedLyricsWithInstrumentalRows(lines, offsetMs = 0, durationMs = 0)

        assertEquals(listOf(5_500, 19_500), rows.filter { it.line.isBlank() }.map { it.time })
    }

    @Test
    fun preservesExplicitBreakAndDoesNotInventLyrics() {
        val lines = listOf(SyncedLine(0, "First"), SyncedLine(17_000, ""), SyncedLine(22_000, "Last"))
        assertEquals(lines, timedLyricsWithInstrumentalRows(lines, offsetMs = -500, durationMs = 0))
        assertEquals(emptyList<SyncedLine>(), timedLyricsWithInstrumentalRows(emptyList(), 0, 60_000))
    }
}
