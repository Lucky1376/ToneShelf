package pixelplayer.desktop.library

import java.util.Locale
import java.time.LocalDate
import kotlin.math.ln
import kotlin.random.Random

internal class DailyMixCatalog(local: List<Track>, server: List<Track>) {
    private val localCopies = matchCopies(local, server)
    val tracks = if (server.isEmpty()) local.distinctBy(Track::path)
        else (local + localCopies.values).distinctBy(Track::path)

    fun representative(track: Track): Track = localCopies[track.path] ?: track
}

private fun matchCopies(local: List<Track>, server: List<Track>): Map<String, Track> {
    if (server.isEmpty()) return emptyMap()
    val byRecording = local.filter { it.durationMs > 0 }.groupBy(Track::mixRecording)
    return server.associate { track ->
        val localCopy = track.takeIf { it.durationMs > 0 && it.album.isNotBlank() && it.artist.isNotBlank() }
            ?.let { remote -> byRecording[remote.mixRecording()]?.singleOrNull { candidate ->
                kotlin.math.abs(candidate.durationMs - remote.durationMs) <= 2_000 &&
                    (candidate.number == 0 || remote.number == 0 || candidate.number == remote.number) &&
                    (candidate.disc == 0 || remote.disc == 0 || candidate.disc == remote.disc)
            } }
        track.path to (localCopy ?: track)
    }
}

private fun Track.mixRecording() = listOf(title, artist, album).map { it.trim().lowercase(Locale.ROOT) }

internal fun dailyMix(
    tracks: List<Track>, favorites: Set<String>, history: List<TrackStats>, recent: List<Track>, day: LocalDate,
): List<Track> {
    val engagement = history.associateBy(TrackStats::path)
    val recentPaths = recent.mapTo(hashSetOf(), Track::path)
    val seeds = tracks.filter { it.path in favorites } + history.take(24).map(TrackStats::track)
    val artists = seeds.flatMap(Track::artistCredits).mapTo(hashSetOf()) { it.lowercase(Locale.ROOT) }
    val genres = seeds.mapNotNullTo(hashSetOf()) { it.genre.normalizedGenre() }
    val random = Random(day.toEpochDay())
    val ranked = tracks.distinctBy(Track::path).sortedBy(Track::path).map { track ->
        val stats = engagement[track.path]
        val score = (if (track.path in favorites) 2.0 else 0.0) +
            (if (artists.isNotEmpty() && track.artistCredits().any { it.lowercase(Locale.ROOT) in artists }) 1.4 else 0.0) +
            (if (genres.isNotEmpty() && track.genre.normalizedGenre() in genres) 1.0 else 0.0) +
            ln(1.0 + (stats?.playCount ?: 0L)) * 0.55 +
            ln(1.0 + (stats?.listenedMs ?: 0L) / 60_000.0) * 0.3 -
            (if (track.path in recentPaths) 2.0 else 0.0) +
            random.nextDouble(2.4)
        track to score
    }.sortedByDescending { it.second }.map { it.first }.toMutableList()
    val mix = mutableListOf<Track>()
    val artistCounts = mutableMapOf<String, Int>()
    val limit = minOf(30, ranked.size)
    repeat(limit) {
        val previousArtists = mix.takeLast(3).map(Track::mixArtist).toSet()
        val index = ranked.indexOfFirst { item ->
            val artist = item.mixArtist()
            artist.isBlank() || (artist !in previousArtists && artistCounts.getOrDefault(artist, 0) < 3)
        }.takeIf { it >= 0 } ?: ranked.indexOfFirst { it.mixArtist() !in previousArtists }.coerceAtLeast(0)
        val picked = ranked.removeAt(index)
        mix += picked
        val artist = picked.mixArtist()
        artistCounts[artist] = artistCounts.getOrDefault(artist, 0) + 1
    }
    return mix
}

private fun Track.mixArtist() = artistCredits().firstOrNull().orEmpty().lowercase(Locale.ROOT)

internal fun suggestHomeTracks(
    tracks: List<Track>,
    favoritePaths: Set<String>,
    recent: List<Track>,
    current: Track?,
): List<Track> {
    val seeds = tracks.filter { it.path in favoritePaths }.take(24) + recent.take(12)
    if (seeds.isEmpty()) return emptyList()
    val artists = seeds.flatMap(Track::artistCredits).mapTo(hashSetOf()) { it.lowercase(Locale.ROOT) }
    val genres = seeds.mapNotNullTo(hashSetOf()) { it.genre.normalizedGenre() }
    val played = recent.mapTo(hashSetOf(), Track::path)
    return tracks.asSequence()
        .filter { it.path != current?.path && it.path !in favoritePaths && it.path !in played }
        .distinctBy(Track::path)
        .map { song ->
            val artistMatch = song.artistCredits().any { it.lowercase(Locale.ROOT) in artists }
            val genreMatch = song.genre.normalizedGenre() in genres
            song to (if (artistMatch) 2 else 0) + (if (genreMatch) 1 else 0)
        }
        .filter { it.second > 0 }
        .sortedByDescending { it.second }
        .take(8)
        .map { it.first }
        .toList()
}

private fun String.normalizedGenre() = trim().lowercase(Locale.ROOT).takeIf(String::isNotBlank)
