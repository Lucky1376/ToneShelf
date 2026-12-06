package pixelplayer.desktop.library

import java.util.Locale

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
