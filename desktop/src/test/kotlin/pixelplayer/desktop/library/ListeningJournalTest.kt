package pixelplayer.desktop.library

import java.nio.file.Path
import java.sql.DriverManager
import java.time.LocalDate
import java.time.ZoneId
import org.junit.jupiter.api.io.TempDir
import kotlin.test.*

class ListeningJournalTest {
    private val today = LocalDate.of(2026, 12, 27)
    private val a = Track("a", "One", "Aria, Night", "Moon")
    private val b = Track("b", "Two", "Aria", "Moon")
    private fun at(day: LocalDate, hour: Int = 12) = day.atTime(hour, 5).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun listen(track: Track, day: LocalDate, hour: Int = 12) = Listen(track, at(day, hour), 90_000, true, false)

    @Test fun daysKeepOrderWhileRankingsCountCollaborationsAndSkips() {
        val events = listOf(listen(a, today.minusYears(1)), listen(a, today.minusDays(200)), listen(b, today.minusDays(1), 2),
            listen(b, today), listen(b, today).copy(counted = false, skipped = true))
        val journal = ListeningJournal(events, today)
        assertEquals(2, journal.all.longestRun)
        assertEquals(2, journal.all.currentRun(today))
        assertEquals(0, journal.all.currentRun(today.plusDays(2)))
        assertEquals(4, journal.all.plays)
        assertEquals(450_000, journal.all.time)
        assertEquals(listOf(4, 2), journal.all.artists.map { it.plays })
        assertEquals(today.minusYears(1), journal.debuts["night"])
        assertEquals(today.minusYears(1).atTime(12, 5), journal.all.artists.first().firstAt)
        assertEquals("Night", journal.neighbours(journal.all.artists.first(), 8).single().name)
        assertEquals(1, journal.all.albums.single().skips)
        assertEquals(b, journal.all.mostSkipped.single().track)
        assertEquals(listOf(b, b), journal.all.days[today]?.map { it.track })
        assertEquals(3, journal.report(2026, 12).events.size)
        assertEquals(1, journal.report(2025).plays)
        assertEquals(a, journal.memories.first { it.kind == MemoryKind.ANNIVERSARY }.tracks.single())
        assertEquals(listOf(b), journal.memories.first { it.kind == MemoryKind.NIGHT }.tracks)
        assertTrue(ListeningJournal(emptyList()).memories.isEmpty())
    }

    @Test fun forgottenTracksMustBeOldAndHaveRepeatedPlays() {
        val journal = ListeningJournal(listOf(listen(b, today.minusDays(150)), listen(a, today.minusDays(100)),
            listen(a, today.minusDays(100)), listen(b, today.minusDays(99))), today)
        assertEquals(listOf(a), journal.memories.first { it.kind == MemoryKind.FORGOTTEN }.tracks)
    }

    @Test fun releaseKeysStayConsistentWithTheLibraryEvenIfOnlyTheGuestWasPlayed() {
        val lead = a.copy(path = "album/first.mp3", albumArtist = "Aria, Night")
        val guest = b.copy(path = "album/second.mp3", artist = "Night")
        val keys = groupLibrary(listOf(lead, guest)).albumByPath
        val journal = ListeningJournal(listOf(listen(guest, today)), today, keys)
        assertEquals(keys.getValue(lead.path), journal.report(today.year).albums.single().album)
    }

    @Test fun everyReportExcludesCurrentAndLegacyServices(@TempDir dir: Path) {
        val server = b.copy(path = "pixelplayer:server-track:local-key")
        val services = listOf("https://api.music.yandex.net/tracks/1", "http://127.0.0.1:8080/vk1",
            "https://aac.saavncdn.com/example", "pixelplayer:vk-track:1", "pixelplayer:jio-track:1",
            "music/song [VK -10_12] (2).mp3", "music/song [VK 10_12].flac", "music/from-service.m4a")
        MusicLibrary(dir).use { db ->
            db.setServiceDownloads(setOf(services.last()))
            services.forEach { db.recordListening(it, 9999, false, at(today), skipped = true, metadata = a.copy(path = it)) }
            assertTrue(db.listeningHistory().isEmpty())
            db.recordListening(a.path, 2000, true, at(today), metadata = a)
            db.recordListening(server.path, 3000, true, at(today), metadata = server)
        }
        DriverManager.getConnection("jdbc:sqlite:${dir.resolve("library.sqlite")}").use { legacy ->
            legacy.createStatement().use { sql ->
                sql.executeQuery("SELECT COUNT(*) FROM listening").use { assertTrue(it.next()); assertEquals(2, it.getInt(1)) }
            }
            legacy.prepareStatement("INSERT INTO listening(path, at_ms, duration, completed) VALUES (?, ?, 9999, 1)").use { sql ->
                services.forEach {
                    sql.setString(1, it)
                    sql.setLong(2, at(today))
                    sql.executeUpdate()
                }
            }
        }
        MusicLibrary(dir).use { db ->
            db.setServiceDownloads(setOf(services.last()))
            val journal = ListeningJournal(db.listeningHistory(), today)
            assertEquals(5000L, journal.report(today.year, today.monthValue).time)
            assertEquals(listOf(a, server), journal.all.events.map { it.track })
            assertEquals(listOf(server, a), db.listeningStats().map { it.track })
            assertEquals(5000L, db.listeningDays(0).single().listenedMs)
            assertEquals(setOf(a, server), db.recentTracks().toSet())
            db.setServiceDownloads(emptySet())
            assertEquals(2, db.listeningHistory().size)
        }
        MusicLibrary(dir).use { db ->
            assertEquals(2, db.listeningHistory().size)
            db.backup(dir.resolve("old-plays.sqlite"))
        }
        MusicLibrary(dir.resolve("restored")).use { db ->
            db.restore(dir.resolve("old-plays.sqlite"))
            assertEquals(5000L, db.listeningStats().sumOf { it.listenedMs })
            val concert = "music/live [VK Fest].flac"
            db.recordListening(concert, 3000, true, at(today), metadata = a.copy(path = concert))
            assertEquals(concert, db.recentTracks().first().path)
        }
    }

    @Test fun recentUsesTheLatestOccurrenceAndSkipsRepeatsBeforeTheLimit(@TempDir dir: Path) {
        MusicLibrary(dir).use { db ->
            val songs = (1..15).map { a.copy(path = "file-$it") }
            songs.forEach { db.recordListening(it.path, 10_000L, true, at(today.minusDays(4)), metadata = it) }
            repeat(20) { db.recordListening(songs.first().path, 1000, false, at(today)) }
            assertEquals(listOf(songs.first()) + songs.takeLast(11).reversed(), db.recentTracks())
            assertEquals(20_000L, db.listeningStats(at(today)).single().listenedMs)
            assertEquals(15, db.listeningStats().size)
        }
    }

    @Test fun skipsAreExplicitAndSurviveNewAndOldBackups(@TempDir dir: Path) {
        val file = dir.resolve("backup.sqlite")
        MusicLibrary(dir.resolve("first")).use { db ->
            db.recordListening(a.path, 10_000, false, at(today), metadata = a)
            db.recordListening(b.path, 9_000, false, at(today), skipped = true, metadata = b)
            db.recordListening(a.path, 40_000, true, at(today), skipped = true)
            db.backup(file)
        }
        MusicLibrary(dir.resolve("second")).use { db ->
            db.restore(file)
            val rows = db.listeningHistory()
            assertEquals(listOf(a, b, a), rows.map { it.track })
            assertEquals(listOf(false, true, false), rows.map { it.skipped })
            DriverManager.getConnection("jdbc:sqlite:$file").use { legacy ->
                legacy.createStatement().use { it.execute("DROP TABLE listening_flags") }
            }
            db.restore(file)
            assertFalse(db.listeningHistory().any { it.skipped })
            assertEquals(3, db.listeningHistory().size)
        }
    }

    @Test fun newYearSplitsSecondsButOnlyCountsStarts(@TempDir dir: Path) {
        val midnight = today.withDayOfYear(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val first = Listen(a, midnight - 60_000, 120_000, true, false)
        val second = Listen(a, midnight + 60_000, 120_000, true, false)
        val journal = ListeningJournal(listOf(first, second), today)
        assertEquals(2, journal.all.plays)
        assertEquals(1, journal.report(2025).plays)
        assertEquals(1, journal.report(2026).plays)
        assertEquals(180_000L, journal.report(2026).time)
        MusicLibrary(dir).use { db ->
            db.recordListening(a.path, first.listenedMs, true, first.atMs, metadata = a)
            assertEquals(listOf(60_000L, 60_000L), db.listeningDays(0).map { it.listenedMs })
            assertEquals(listOf(1L, 0L), db.listeningDays(0).map { it.plays })
            assertEquals(0L, db.listeningStats(midnight).single().playCount)
            assertEquals(60_000L, db.listeningStats(midnight).single().listenedMs)
        }
    }

}
