package pixelplayer.desktop.library

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import pixelplayer.desktop.SongMoment

class PersonalCollectionTest {
    private val now = LocalDate.of(2026, 4, 20)
    private val a = Track("pixelplayer:server-track:aaa", "A", "Aster", genre = "Pop")
    private val b = Track("B.wav", "B", "Delta")
    private val c = Track("C.wav", "C", "River")
    private val d = Track("D.wav", "D", "Day")
    private fun event(t: Track, month: Int, day: Int, hour: Int = 12, skip: Boolean = false): Listen {
        val date = LocalDate.of(2026, month, day).atTime(hour, 30)
        return Listen(t, 1, 20000, !skip, skip, date)
    }
    private val journal = ListeningJournal(listOf(event(a, 1, 2, 1), event(a, 2, 1), event(a, 2, 4), event(b, 3, 5),
        event(b, 3, 6), event(b, 3, 7), event(b, 3, 8, skip = true), event(c, 4, 1)), now)

    @Test fun erasFollowChangesOfTopArtistsAndPreserveMonthsAndTotals() {
        val eras = journal.eras()
        assertEquals(3, eras.size)
        assertEquals(YearMonth.of(2026, 1), eras.last().start)
        assertEquals(YearMonth.of(2026, 2), eras.last().end)
        assertEquals(listOf(a), eras.last().tracks)
        assertEquals(listOf("Aster"), eras.last().discoveries)
        assertEquals(journal.all.time, eras.sumOf { it.time })
        assertTrue(ListeningJournal(emptyList()).eras().isEmpty())
    }

    @Test fun rulesIntersectAndOnlyAdmitPersonalTracks() {
        val today = now.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val seen = listOf(a,b,c,d).associate { it.path to today }
        val collection = SmartCollection((listOf(a,b,c,d) + Track("service.wav", "S")).associateBy { it.path },
            seen, setOf(a.path), journal)
        assertEquals(listOf(d), collection.tracks(SmartRule("test", recent = true, unheard = true)))
        assertEquals(listOf(a), collection.tracks(SmartRule("test", seldomSkipped = true)))
        assertEquals(setOf(a, b), collection.tracks(SmartRule("test", forgotten = true)).toSet())
        assertEquals(listOf(a), collection.tracks(SmartRule("test", artist = "st", genre = "p", night = true, favorites = true)))
        assertFalse(SmartRule("test", night = true, unheard = true).valid())
    }

    @Test fun bookmarksRejectStreamingUrlsAndDegenerateSegments() {
        val bookmark = SongMoment(a.path, 10, "intro", "A", "Aster", 510)
        assertEquals(510, bookmark.section()?.endMs)
        assertFalse(bookmark.copy(path = "https://example.test/stream").valid())
        assertFalse(bookmark.copy(endMs = 509).valid())
        assertFalse(bookmark.copy(atMs = -1).valid())
    }
}
