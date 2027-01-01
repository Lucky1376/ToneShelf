package pixelplayer.desktop.library

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

internal data class Listen(
    val track: Track,
    val atMs: Long,
    val listenedMs: Long,
    val counted: Boolean,
    val skipped: Boolean,
    val local: LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(atMs), ZoneId.systemDefault()),
    val source: String = "",
    val device: String = "",
) {
    val date: LocalDate get() = local.toLocalDate()
}

internal inline fun splitListeningDays(start: Long, length: Long, zone: ZoneId, visit: (Long, Long, LocalDate) -> Unit) {
    var cursor = start
    val end = start + length
    while (cursor < end) {
        val day = Instant.ofEpochMilli(cursor).atZone(zone).toLocalDate()
        val next = minOf(end, day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
        if (next <= cursor) return
        visit(cursor, next - cursor, day)
        cursor = next
    }
}

internal fun List<Listen>.byListeningDay(): List<Listen> {
    val zone = ZoneId.systemDefault()
    val slices = ArrayList<Listen>(size)
    var split = false
    for (event in this) {
        if (event.listenedMs <= 0L) slices += event
        splitListeningDays(event.atMs, event.listenedMs, zone) { start, length, _ ->
            if (length == event.listenedMs) slices += event else {
                split = true
                slices += event.copy(atMs = start, listenedMs = length,
                    counted = event.counted && start == event.atMs, skipped = event.skipped && start == event.atMs,
                    local = LocalDateTime.ofInstant(Instant.ofEpochMilli(start), zone))
            }
        }
    }
    if (split) slices.sortBy { it.atMs }
    return slices
}

internal data class TrackHistory(
    val track: Track,
    val firstAt: LocalDateTime,
    val last: LocalDate,
    val time: Long,
    val plays: Int,
    val skips: Int,
) {
    val credits = track.artistCredits().ifEmpty { splitArtistCredits(track.albumArtist) }.associateBy { it.lowercase(Locale.ROOT) }
}

internal data class ListeningGroup(
    val name: String, val songs: List<TrackHistory>, val album: AlbumKey? = null,
) {
    val time = songs.sumOf { it.time }
    val plays = songs.sumOf { it.plays }
    val skips = songs.sumOf { it.skips }
    val firstAt = songs.minOf { it.firstAt }
    val first = firstAt.toLocalDate()
    val last = songs.maxOf { it.last }
    val key = name.lowercase(Locale.ROOT)
    val cover = songs.first().track
}

// Entries arrive in playback order, with equal timestamps ordered by their database id.
internal class ListeningReport(val events: List<Listen>, private val albumKeys: Map<String, AlbumKey>) {
    val days = events.groupBy { it.date }
    val totals = days.mapValues { (_, rows) -> rows.sumOf { it.listenedMs } }
    val time = totals.values.sum()
    val plays = events.count { it.counted }
    val peak = totals.maxByOrNull { it.value }?.key
    val songs = events.groupBy { it.track.path }.values.map { plays ->
        TrackHistory(plays.first().track, plays.first().local, plays.last().date, plays.sumOf { it.listenedMs },
            plays.count { it.counted }, plays.count { it.skipped })
    }.sortedByDescending { it.time }
    val mostSkipped = songs.filter { it.skips > 0 }.sortedByDescending { it.skips }
    val artists = buildMap<String, MutableList<TrackHistory>> {
        songs.forEach { song -> song.credits.keys.forEach { getOrPut(it) { mutableListOf() }.add(song) } }
    }.map { (key, rows) -> ListeningGroup(rows.first().credits.getValue(key), rows) }.sortedByDescending { it.time }
    val albums = songs.groupBy { albumKeys.getValue(it.track.path) }.mapNotNull { (key, rows) ->
        if (key.title.isEmpty()) null else ListeningGroup(rows.first().track.album, rows, key)
    }.sortedByDescending { it.time }
    val longestRun: Int
    val latestRun: Int

    init {
        var previous: LocalDate? = null
        var run = 0
        var best = 0
        for (day in days.keys) {
            run = if (previous?.plusDays(1) == day) run + 1 else 1
            previous = day
            best = maxOf(best, run)
        }
        longestRun = best
        latestRun = run
    }

    fun currentRun(today: LocalDate) = if (events.lastOrNull()?.date in listOf(today, today.minusDays(1))) latestRun else 0
}

internal enum class MemoryKind { ANNIVERSARY, YEAR_AGO, FORGOTTEN, SUMMER, NIGHT, RETURN, FIRST, PEAK }
internal data class MusicMemory(val kind: MemoryKind, val tracks: List<Track>, val date: LocalDate? = null)

internal data class MusicEra(val start: YearMonth, val end: YearMonth, val artists: List<String>,
                            val discoveries: List<String>, val time: Long, val tracks: List<Track>)

internal class ListeningJournal(
    events: List<Listen>, val today: LocalDate = LocalDate.now(), libraryAlbums: Map<String, AlbumKey> = emptyMap(),
) {
    private val albumKeys = events.asSequence().map { it.track }.distinctBy { it.path }.toList().let { songs ->
        val missing = songs.filterNot { it.path in libraryAlbums }
        val past = resolveAlbumKeys(missing)
        songs.associate { it.path to (libraryAlbums[it.path] ?: past.getValue(it.path)) }
    }
    val all = ListeningReport(events.byListeningDay(), albumKeys)
    val devices = events.associate { it.source to it.device }
    fun fromDevice(id: String) = ListeningJournal(all.events.filter { it.source == id }, today, albumKeys)
    val months = all.days.keys.map { YearMonth.from(it) }.distinct().asReversed()
    val years = months.map { it.year }.distinct()
    val debuts = all.artists.associate { it.key to it.first }

    // Consecutive months stay together while they share leading artists, for up to a season.
    fun eras(): List<MusicEra> {
        val groups = mutableListOf<MutableList<Listen>>()
        var leaders = emptySet<String>()
        for ((month, events) in all.events.groupBy { YearMonth.from(it.date) }) {
            val totals = mutableMapOf<String, Long>()
            for (event in events) for (artist in event.track.artistCredits()) {
                val key = artist.lowercase(Locale.ROOT)
                totals[key] = (totals[key] ?: 0L) + event.listenedMs
            }
            val top = totals.entries.sortedByDescending { it.value }.take(3).map { it.key }.toSet()
            val last = groups.lastOrNull()
            if (last == null || YearMonth.from(last.last().date).plusMonths(1) != month ||
                YearMonth.from(last.first().date).plusMonths(3) <= month ||
                (top.isNotEmpty() && leaders.isNotEmpty() && top.none { it in leaders })) {
                groups.add(events.toMutableList())
            } else last.addAll(events)
            leaders = top
        }
        return groups.asReversed().map { events ->
            val report = ListeningReport(events, albumKeys)
            val first = events.first().date
            val discoveries = report.artists.filter { debuts[it.key] == it.first }.map { it.name }
            MusicEra(YearMonth.from(first), YearMonth.from(events.last().date),
                report.artists.take(3).map { it.name }, discoveries, report.time, report.songs.map { it.track })
        }
    }

    fun neighbours(center: ListeningGroup, limit: Int): List<ListeningGroup> {
        val partners = center.songs.flatMap { it.credits.keys }.groupingBy { it }.eachCount()
        val others = all.artists.filter { it.key != center.key }
        val related = others.filter { it.key in partners }.sortedByDescending { partners[it.key] }
        return (related + others.asSequence().filterNot { it.key in partners }.take(limit)).take(limit)
    }

    fun report(year: Int, month: Int? = null) = ListeningReport(all.events.filter {
        it.date.year == year && (month == null || it.date.monthValue == month)
    }, albumKeys)

    val memories = buildList<MusicMemory> {
        fun addMix(kind: MemoryKind, songs: List<Track>, date: LocalDate? = null) {
            val selection = songs.distinctBy(Track::path).take(30)
            if (selection.isNotEmpty() && none { it.tracks == selection }) add(MusicMemory(kind, selection, date))
        }
        fun ranked(entries: List<Listen>) = entries.groupBy { it.track.path }.values
            .sortedByDescending { items -> items.sumOf { it.listenedMs } }.map { it.first().track }
        val anniversary = today.minusYears(1)
        addMix(MemoryKind.ANNIVERSARY, all.days[anniversary].orEmpty().map { it.track }, anniversary)
        addMix(MemoryKind.FORGOTTEN, all.songs.filter { it.plays >= 2 && it.last <= today.minusDays(100) }.map { it.track })
        val summer = if (today.monthValue >= 9) today.year else today.year - 1
        addMix(MemoryKind.SUMMER, ranked(all.events.filter { it.date.year == summer && it.date.monthValue in 6..8 }),
            LocalDate.of(summer, 6, 1))
        addMix(MemoryKind.NIGHT, ranked(all.events.filter { it.local.hour in 0..5 }))
        addMix(MemoryKind.YEAR_AGO, ranked(all.events.filter {
            it.date.year == anniversary.year && it.date.monthValue == anniversary.monthValue
        }), anniversary)
        val veterans = all.artists.filter { it.plays >= 4 && it.last <= today.minusDays(30) }.take(8)
        addMix(MemoryKind.RETURN, veterans.flatMap { it.songs.take(3) }.map { it.track })
        all.peak?.let { addMix(MemoryKind.PEAK, all.days.getValue(it).map { play -> play.track }, it) }
        all.events.firstOrNull()?.let { addMix(MemoryKind.FIRST, all.events.take(24).map { play -> play.track }, it.date) }
    }
}
