package pixelplayer.desktop.library

import java.text.Normalizer
import java.util.Locale

internal data class LibrarySearchResults(
    val tracks: List<Track> = emptyList(),
    val albums: List<AlbumGroup> = emptyList(),
    val artists: List<ArtistGroup> = emptyList(),
)

private val searchToken = Regex("""[\p{L}\p{M}\p{N}]+""")

private fun foldSearch(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
    .lowercase(Locale.ROOT).replace('ё', 'е')

internal class LibraryQuery(text: String) {
    private val tokens = searchToken.findAll(foldSearch(text)).map { it.value }.distinct().toList()
    val active: Boolean get() = tokens.isNotEmpty()

    fun matches(vararg fields: String): Boolean {
        val folded = fields.map(::foldSearch)
        return tokens.all { token -> folded.any { token in it } }
    }

    fun touches(text: String): Boolean {
        val field = foldSearch(text)
        return tokens.any { it in field }
    }

    fun matches(track: Track): Boolean = matches(track.title, track.artist, track.album, track.albumArtist, track.genre)
}

internal fun searchLibrary(
    query: String,
    tracks: List<Track>,
    groups: LibraryGroups = groupLibrary(tracks),
): LibrarySearchResults {
    val terms = LibraryQuery(query)
    if (!terms.active) return LibrarySearchResults()
    val matchingTracks = tracks.distinctBy(Track::path).filter(terms::matches)
    val paths = matchingTracks.mapTo(hashSetOf(), Track::path)
    return LibrarySearchResults(
        tracks = matchingTracks,
        albums = groups.albums.filter { album ->
            terms.matches(album.title, album.artist) ||
                (terms.touches(album.title) || terms.touches(album.artist)) && album.tracks.any { it.path in paths }
        },
        artists = groups.artists.filter { artist ->
            terms.matches(artist.name) || terms.touches(artist.name) && artist.tracks.any { it.path in paths }
        },
    )
}
