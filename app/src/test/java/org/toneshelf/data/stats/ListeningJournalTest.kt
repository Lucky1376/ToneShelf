package org.toneshelf.data.stats

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.toneshelf.data.DailyMixManager
import org.toneshelf.data.model.Song
import org.toneshelf.connect.isLinkSource
import org.toneshelf.data.playlist.LibraryRule
import org.toneshelf.data.stats.PlaybackStatsRepository.PlaybackEvent
import org.toneshelf.presentation.viewmodel.earlySkip
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

class ListeningJournalTest {
    private val t = Instant.parse("2026-03-01T00:00:00Z").toEpochMilli()
    private val march = YearMonth.of(2026, 3)
    private fun song(id: String) = Song.emptySong().copy(id = id, title = "Song $id", artist = "A", album = "B",
        contentUriString = "content://media/external/audio/media/$id", path = "/Music/$id", genre = "Rock", dateAdded = t)
    private fun journal(events: List<PlaybackEvent>, vararg songs: Song) =
        ListeningJournal(events, songs.associateBy { it.id }, ZoneOffset.UTC)

    @Test fun linkedHistorySeparatesDevicesAndKeepsTimeBeforeASkip() {
        val history = journal(listOf(
            PlaybackEvent("1", t + 10_000, 10_000),
            PlaybackEvent("1", t + 30_000, 15_000, source = "desk", device = "PC", skipped = true, counted = false),
            PlaybackEvent("1", t + 55_000, 20_000, source = "desk", device = "PC")
        ), song("1"))
        assertThat(history.devices.keys).containsExactly("", "desk")
        assertThat(history.period(march, false).duration).isEqualTo(45_000L)
        assertThat(history.fromDevice("desk").period(march, true).duration).isEqualTo(35_000L)
        assertThat(history.fromDevice("").period(march, false).duration).isEqualTo(10_000L)
        assertThat(history.fromDevice("desk").period(march, false).skips).hasSize(1)
        assertThat(history.fromDevice("desk").period(march, false).tracks.single().plays).hasSize(1)
    }

    @Test fun sourcesAndOfflineDownloads() {
        val ids = listOf("vk:1:42", "yandex:56", "jiosaavn:2", "future-service:7")
        val audio = ids.map(::song) + listOf(
            song("1"), song("-11").copy(contentUriString = "navidrome://track"),
            song("-12").copy(contentUriString = "jellyfin://track"),
            song("2").copy(path = "/storage/emulated/0/Music/ToneShelf/VK/audio.mp3"),
            song("3").copy(path = "/Music/ToneShelf/JioSaavn/file.m4a"),
            song("4").copy(contentUriString = "toneshelf-yandex://track/4"))
        val table = journal(audio.mapIndexed { i, song -> PlaybackEvent(song.id, t + (i + 1) * 10000L, 5000) },
            *audio.toTypedArray()).period(march, false)
        assertThat(table.plays.map { it.id }).containsExactly("1", "-11", "-12").inOrder()
        assertThat(table.duration).isEqualTo(15000)
        assertThat(audio.filter { it.isLinkSource() }.map { it.id }).containsExactly("1", "2", "3")
        assertThat(song("12").copy(contentUriString = "toneshelf-vk://track/12").isLinkSource()).isFalse()
        assertThat(song("5").copy(path = "/Music/ToneShelf/Soulseek/song.flac").isLinkSource()).isTrue()
        assertThat(song("6").copy(contentUriString = "jiosaavn://stream/test").isLinkSource()).isFalse()
        assertThat(table.skips).isEmpty()
    }

    @Test fun chronologicalRepeatsMissingFilesAndSkips() {
        val data = journal(listOf(PlaybackEvent("1", t + 60_000, 10_000), PlaybackEvent("1", t + 10_000, 8_000),
            PlaybackEvent("missing", t + 31_000, 8_000), PlaybackEvent("1", t + 90_000, 0, skipped = true),
            PlaybackEvent("vk:private", t + 100_000, 0, skipped = true)), song("1"))
        val period = data.period(march, false)
        assertThat(period.days.getValue(march.atDay(1)).map { it.id }).containsExactly("1", "missing", "1").inOrder()
        assertThat(period.skips.single().plays.size).isEqualTo(1)
        assertThat(period.tracks.single().plays.size).isEqualTo(2)
        assertThat(period.duration).isEqualTo(26_000)
        assertThat(period.genres.single().label).isEqualTo("Rock")
    }

    @Test fun overlapMidnightAndFirstEncounter() {
        val data = journal(listOf(
            PlaybackEvent("1", t + 8_000, 12_000), PlaybackEvent("2", t + 10_000, 6_000),
            PlaybackEvent("3", t + 22_000, 8_000)),
            song("1"), song("2"), song("3").copy(artist = "New"))
        val month = data.period(march, false)
        assertThat(month.duration).isEqualTo(18_000)
        assertThat(month.plays.first().counted).isFalse()
        assertThat(month.artists.single { it.label != "New" }.count).isEqualTo(1)
        assertThat(month.previous).isEqualTo(4_000)
        assertThat(month.discovery?.label).isEqualTo("New")
        val year = data.period(march, true)
        assertThat(year.duration).isEqualTo(22_000)
        assertThat(year.plays.map { it.id }).containsExactly("1", "2", "3").inOrder()
        assertThat(year.tracks.single { it.label == "Song 1" }.duration).isEqualTo(12_000)
        assertThat(year.days.getValue(march.atDay(1)).first().duration).isEqualTo(8_000)
        assertThat(year.streak.size).isEqualTo(2)
        assertThat(bestRun(listOf(LocalDate.of(2026,3,7), march.atDay(1), march.atDay(2))))
            .containsExactly(march.atDay(1), march.atDay(2)).inOrder()
    }

    @Test fun noHistoryAndSkipBoundaries() {
        assertThat(journal(emptyList()).period(march, false).days).isEmpty()
        assertThat(earlySkip(999, 100000)).isFalse()
        assertThat(earlySkip(1000, 100000)).isTrue()
        assertThat(earlySkip(30000, 100000)).isFalse()
        assertThat(earlySkip(5000, 10000)).isFalse()
        assertThat(earlySkip(4500, 10000)).isTrue()
    }

    @Test fun compoundRulesRoundTripAndRefresh() {
        val cutoff = t - TimeUnit.DAYS.toMillis(60)
        val filters = LibraryRule(genre = "Rock", favorites = true, quietDays = 60)
        val songs = listOf(song("old"), song("new"), song("other").copy(genre = "Jazz"), song("unheard"))
        val stats = mapOf("old" to DailyMixManager.SongEngagementStats(1, 10000, cutoff - 1),
            "new" to DailyMixManager.SongEngagementStats(2, 40000, cutoff + 1))
        assertThat(LibraryRule.decode(filters.encode())).isEqualTo(filters)
        assertThat(LibraryRule.decode("SMART:top_played")).isNull()
        assertThat(LibraryRule.decode(filters.copy(source = -1).encode())).isNull()
        assertThat(filters.select(songs, setOf("old", "new", "other"), stats, t).map { it.id }).containsExactly("old")
        assertThat(LibraryRule(neverPlayed = true, addedDays = 30).select(songs, emptySet(), stats, t)
            .map { it.id }).containsExactly("other", "unheard")
    }
}
