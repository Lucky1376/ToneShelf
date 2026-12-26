package pixelplayer.desktop.ui

import pixelplayer.desktop.library.AlbumGroup
import pixelplayer.desktop.library.AlbumKey
import pixelplayer.desktop.library.ArtistGroup
import pixelplayer.desktop.library.LibraryQuery
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.displayArtist

internal enum class ReleaseKind { Single, Ep, Album }
internal enum class ReleasePlayback { Start, Resume, Pause }

internal data class ArtistRelease(
    val album: AlbumGroup,
    val year: Int?,
    val genre: String,
    val tracks: List<Track>,
) {
    val kind: ReleaseKind
        get() = when (album.tracks.size) {
            1 -> ReleaseKind.Single
            in 2..4 -> ReleaseKind.Ep
            else -> ReleaseKind.Album
        }

    val canExpand: Boolean get() = tracks.size > 1

    fun playback(currentPath: String?, playing: Boolean): ReleasePlayback = when {
        currentPath == null || album.tracks.none { it.path == currentPath } -> ReleasePlayback.Start
        playing -> ReleasePlayback.Pause
        else -> ReleasePlayback.Resume
    }
}

internal data class ArtistReleaseYear(val year: Int?, val releases: List<ArtistRelease>)

internal fun Track.releaseYear(): Int? = year.trim().take(4).toIntOrNull()?.takeIf { it in 1000..9999 }

private fun <T : Comparable<T>> List<T>.mostCommon(): T? =
    groupingBy { it }.eachCount().entries
        .maxWithOrNull(compareBy<Map.Entry<T, Int>> { it.value }.thenByDescending { it.key })?.key

internal fun artistDiscography(artist: ArtistGroup, albums: Map<AlbumKey, AlbumGroup>): List<ArtistRelease> {
    val creditedPaths = artist.tracks.mapTo(hashSetOf(), Track::path)
    return artist.releaseKeys.mapNotNull { key ->
        val album = albums[key] ?: return@mapNotNull null
        ArtistRelease(
            album,
            album.tracks.mapNotNull(Track::releaseYear).mostCommon(),
            album.tracks.mapNotNull { it.genre.trim().takeIf(String::isNotEmpty) }.mostCommon().orEmpty(),
            album.tracks.filter { it.path in creditedPaths },
        )
    }
}

internal fun filterArtistDiscography(
    releases: List<ArtistRelease>, query: LibraryQuery, sort: LibrarySort, descending: Boolean,
): List<ArtistReleaseYear> {
    val matching = releases.mapNotNull { release ->
        val (album, year, genre, tracks) = release
        if (!query.active || query.matches(album.title, album.artist, year?.toString().orEmpty(), genre)) {
            release
        } else {
            val matchedTracks = tracks.filter { track ->
                query.matches(track.title, track.displayArtist(), album.title, album.artist, album.tracks.firstOrNull()?.albumArtist.orEmpty(),
                    year?.toString().orEmpty(), track.genre)
            }
            if (matchedTracks.isEmpty()) null else release.copy(tracks = matchedTracks)
        }
    }.groupBy(ArtistRelease::year)

    val newestFirst = sort != LibrarySort.Date || descending
    val years = matching.keys.filterNotNull().sorted().let { if (newestFirst) it.asReversed() else it }
    val sections = if (null in matching) years + listOf(null) else years
    val byTitle = compareBy(String.CASE_INSENSITIVE_ORDER) { release: ArtistRelease -> release.album.title }
        .thenBy { it.album.artist }
    val order = when (sort) {
        LibrarySort.Count -> compareBy<ArtistRelease> { it.album.tracks.size }.then(byTitle)
        LibrarySort.Duration -> compareBy<ArtistRelease> { it.album.tracks.sumOf(Track::durationMs) }.then(byTitle)
        else -> byTitle
    }
    return sections.map { year ->
        val reverseReleases = sort != LibrarySort.Date && descending
        ArtistReleaseYear(year, matching.getValue(year).sortedWith(if (reverseReleases) order.reversed() else order))
    }
}
