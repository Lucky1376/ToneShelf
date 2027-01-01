package pixelplayer.desktop.library

import org.toneshelf.library.MusicTerms

internal data class LibrarySearchResults(
    val tracks: List<Track> = emptyList(),
    val albums: List<AlbumGroup> = emptyList(),
    val artists: List<ArtistGroup> = emptyList(),
)

internal class LibraryQuery(text: String) {
    private val terms = MusicTerms(text)
    val active get() = terms.active
    fun matches(vararg fields: String) = terms.matches(*fields)
    fun touches(text: String) = terms.touches(text)
    fun rank(title: String) = terms.rank(title)

    fun matches(track: Track): Boolean = !active || matches(track.title, track.artist, track.album, track.albumArtist, track.genre)
}

internal fun searchLibrary(
    query: String,
    tracks: List<Track>,
    groups: LibraryGroups = groupLibrary(tracks),
    checkCancellation: () -> Unit = {},
): LibrarySearchResults {
    val terms = LibraryQuery(query)
    if (!terms.active) return LibrarySearchResults()
    val seen = HashSet<String>(tracks.size)
    val paths = hashSetOf<String>()
    val matchingTracks = tracks.filter {
        checkCancellation()
        seen.add(it.path) && terms.matches(it) && paths.add(it.path)
    }
    return LibrarySearchResults(
        tracks = matchingTracks.sortedBy { terms.rank(it.title) },
        albums = groups.albums.filter { album ->
            checkCancellation()
            terms.matches(album.title, album.artist) ||
                (terms.touches(album.title) || terms.touches(album.artist)) && album.tracks.any { it.path in paths }
        }.sortedBy { terms.rank(it.title) },
        artists = groups.artists.filter { artist ->
            checkCancellation()
            terms.matches(artist.name) || terms.touches(artist.name) && artist.tracks.any { it.path in paths }
        }.sortedBy { terms.rank(it.name) },
    )
}
