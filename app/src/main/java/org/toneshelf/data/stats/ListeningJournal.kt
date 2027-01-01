package org.toneshelf.data.stats

import org.toneshelf.data.model.Song
import org.toneshelf.data.stats.PlaybackStatsRepository.PlaybackEvent
import org.toneshelf.utils.GenreParser
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

internal data class JournalPlay(
    val id: String, val start: Long, val end: Long, val date: LocalDate,
    val sessionStart: Long = start, val sessionEnd: Long = end,
    val source: String = "", val device: String = "", val counted: Boolean = true
) {
    val duration get() = end - start
}

internal data class PlaysGroup(val label: String, val plays: List<JournalPlay>) {
    val duration = plays.sumOf { it.duration }
    val count = plays.count { it.counted }
}

internal data class JournalPeriod(
    val plays: List<JournalPlay>,
    val duration: Long,
    val previous: Long,
    val days: Map<LocalDate, List<JournalPlay>>,
    val streak: List<LocalDate>,
    val tracks: List<PlaysGroup>,
    val artists: List<PlaysGroup>,
    val albums: List<PlaysGroup>,
    val genres: List<PlaysGroup>,
    val discovery: PlaysGroup?,
    val skips: List<PlaysGroup>
)

// Spans are ordered by start. Don't count two simultaneous players twice during crossfades.
internal fun listenedTime(plays: List<JournalPlay>): Long {
    var end = 0L
    var total = 0L
    for (play in plays) {
        total += (play.end - maxOf(end, play.start)).coerceAtLeast(0L)
        end = maxOf(end, play.end)
    }
    return total
}

internal fun bestRun(days: Collection<LocalDate>): List<LocalDate> {
    val ordered = days.sorted()
    var start = 0
    var longest = 0
    var best = 0
    ordered.forEachIndexed { index, date ->
        if (index > 0 && ordered[index - 1].plusDays(1) != date) start = index
        if (index - start + 1 > longest) {
            longest = index - start + 1
            best = start
        }
    }
    return ordered.subList(best, best + longest)
}

/** A snapshot for one visit. Reading history never starts a network scan. */
internal class ListeningJournal(
    private val events: List<PlaybackEvent>,
    val songs: Map<String, Song>,
    private val zone: ZoneId = ZoneId.systemDefault()
) {
    val devices = events.associate { it.source.orEmpty() to it.device.orEmpty() }
    fun fromDevice(id: String) = ListeningJournal(events.filter { it.source.orEmpty() == id }, songs, zone)
    private val skipLog = mutableListOf<JournalPlay>()
    private val heard = mutableMapOf<String, LocalDate>()
    private val artistNames = mutableMapOf<String, List<String>>()
    private fun artists(id: String): List<String> = artistNames.getOrPut(id) {
        val song = songs[id] ?: return@getOrPut emptyList()
        song.artists.map { it.name }.ifEmpty { listOf(song.artist) }
            .map { it.trim() }.filter { it.isNotBlank() && it != "<unknown>" }.distinctBy { it.lowercase(Locale.ROOT) }
    }
    private fun date(time: Long) = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()
    private val entries = buildList {
        for (event in events.sortedBy { it.startTimestamp ?: (it.timestamp - it.durationMs) }) {
            if (!personalSongId(event.songId) || songs[event.songId]?.isPersonalTrack() == false) continue
            val end = event.endTimestamp ?: event.timestamp
            if (event.skipped == true) {
                skipLog += JournalPlay(event.songId, end, end, date(end), source = event.source.orEmpty(), device = event.device.orEmpty())
                if (event.durationMs == 0L) continue
            }
            var start = event.startTimestamp ?: (end - event.durationMs).coerceAtLeast(0L)
            if (start >= end || start < 0L || end - start > 7 * 86_400_000L) continue
            val sessionStart = start
            val first = date(start)
            for (name in artists(event.songId)) heard.putIfAbsent(name.lowercase(Locale.ROOT), first)
            // Split at local midnight so a song crossing a day, DST or year boundary keeps its real time.
            while (start < end) {
                val day = date(start)
                val stop = minOf(end, day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
                if (stop <= start) break
                add(JournalPlay(event.songId, start, stop, day, sessionStart, end, event.source.orEmpty(), event.device.orEmpty(),
                    start == sessionStart && (event.counted ?: (event.skipped != true))))
                start = stop
            }
        }
    }.sortedBy { it.start }

    val months = (entries.asSequence() + skipLog.asSequence()).map { YearMonth.from(it.date) }.distinct().sorted().toList()

    fun period(month: YearMonth, yearly: Boolean): JournalPeriod {
        val first = if (yearly) month.atDay(1).withDayOfYear(1) else month.atDay(1)
        val count = if (yearly) 12L else 1L
        val next = first.plusMonths(count)
        val previous = first.minusMonths(count)
        fun inside(p: JournalPlay) = p.date >= first && p.date < next
        val slices = entries.filter(::inside)
        val days = slices.groupBy { it.date }
        val cutoff = next.atStartOfDay(zone).toInstant().toEpochMilli()
        // Calendar cells contain day slices. A listen across midnight still counts once in Wrapped.
        val plays = slices.mapNotNull { item ->
            when {
                item.start > item.sessionStart && item.date != first -> null
                item.end < item.sessionEnd -> item.copy(end = minOf(item.sessionEnd, cutoff))
                else -> item
            }
        }
        val known = plays.filter { it.id in songs }
        fun group(labels: (Song) -> List<String>): List<PlaysGroup> {
            val groups = linkedMapOf<String, MutableList<JournalPlay>>()
            val names = mutableMapOf<String, String>()
            for (play in known) for (label in labels(songs.getValue(play.id))) {
                val key = label.trim().lowercase(Locale.ROOT)
                if (key.isEmpty() || key == "<unknown>") continue
                names.putIfAbsent(key, label)
                groups.getOrPut(key) { mutableListOf() }.add(play)
            }
            return groups.map { PlaysGroup(names.getValue(it.key), it.value) }.sortedByDescending { it.duration }
        }
        fun bySong(list: List<JournalPlay>) = list.groupBy { it.id }
            .mapNotNull { (id, items) -> songs[id]?.let { PlaysGroup(it.title, items) } }
            .sortedWith(compareByDescending<PlaysGroup> { it.plays.size }.thenByDescending { it.duration })
        val artists = group { artists(it.id) }
        return JournalPeriod(
            plays, listenedTime(plays), listenedTime(entries.filter { it.date >= previous && it.date < first }),
            days, bestRun(days.keys), bySong(known.filter { it.counted }), artists,
            group { song ->
                if (song.album.isBlank() || song.album == "<unknown>") emptyList()
                else listOf(song.album + " · " + (song.albumArtist?.ifBlank { null } ?: song.artist))
            },
            group { GenreParser.split(it.genre).filterNot(GenreParser::isSourcePlaceholder) },
            artists.filter { (heard[it.label.lowercase(Locale.ROOT)] ?: LocalDate.MIN) >= first }
                .minByOrNull { it.plays.first().start },
            bySong(skipLog.filter(::inside))
        )
    }
}
