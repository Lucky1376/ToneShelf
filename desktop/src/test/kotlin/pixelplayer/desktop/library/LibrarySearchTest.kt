package pixelplayer.desktop.library

import kotlin.test.Test
import kotlin.test.assertEquals

class LibrarySearchTest {
    @Test
    fun `single term searches all fields with normalization and first path wins`() {
        val song = Track("local", "Test", albumArtist = "Ёлка", genre = "ＳＴＵＤＩＯ")
        val copy = song.copy(title = "Duplicate")
        val tracks = listOf(song, copy)
        assertEquals(listOf(song), searchLibrary("елка", tracks).tracks)
        assertEquals(listOf(song), searchLibrary("studio", tracks).tracks)
        assertEquals(emptyList(), searchLibrary("duplicate", tracks).tracks)
        assertEquals(listOf(song), searchLibrary("studio ёлка", tracks).tracks)
    }

    @Test
    fun missingAlbumArtistJoinsUnambiguousReleaseAndSearchCrossesFields() {
        val songs = (1..8).map { number ->
            Track("music/2DWRLD/$number.flac", "Track $number", artist = "MIDIX;Lirin;Chuyko",
                album = "2DWRLD", albumArtist = if (number == 7) "" else "MIDIX;Lirin;Chuyko", disc = 1, number = number)
        }
        val unrelated = Track("other/2DWRLD/1.flac", "Track 1", "Other", "2DWRLD", albumArtist = "Other")
        val groups = groupLibrary(songs + unrelated)
        assertEquals(2, groups.albums.size)
        assertEquals(1, songs.map { groups.albumByPath[it.path] }.distinct().size)
        assertEquals(songs, groups.albums.single { it.tracks.size == 8 }.tracks)
        val results = searchLibrary("midix 2d", songs + unrelated, groups)
        assertEquals(songs, results.tracks)
        assertEquals(listOf("2DWRLD"), results.albums.map { it.title })
        assertEquals(listOf("MIDIX"), results.artists.map { it.name })
        val unicode = songs.first().copy(path = "other", title = "トラック")
        assertEquals(listOf(unicode), searchLibrary("2d トラック", songs + unicode, groups).tracks)
    }

    @Test
    fun ambiguousAlbumArtistsRemainSeparate() {
        val a = Track("one/a.flac", "First", "Singer;North", "Same", albumArtist = "North")
        val b = Track("two/b.flac", "Second", "Singer;South", "Same", albumArtist = "South")
        val unknown = Track("three/c.flac", "Third", "Singer;North;South", "Same")
        assertEquals(3, groupLibrary(listOf(a, b, unknown)).albums.size)
    }

    @Test
    fun explicitReleaseCreditCarriesAcrossDiscSubfolders() {
        val first = Track("collection/Shared/CD 1/01.flac", "Opening", "North;East",
            "Shared", albumArtist = "North;East", disc = 1, number = 1)
        val second = Track("collection/Shared/CD 2/01.flac", "Second disc", "North;East",
            "Shared", disc = 2, number = 1)
        val separate = Track("different/Shared/CD 1/01.flac", "Opening", "West",
            "Shared", albumArtist = "West", disc = 1, number = 1)
        val albums = groupLibrary(listOf(separate, second, first)).albums
        assertEquals(2, albums.size)
        assertEquals(listOf(first, second), albums.single { it.tracks.size == 2 }.tracks)
    }

    @Test
    fun exactBeforePrefixBeforeMetadataAndLiteralPunctuation() {
        val songs = listOf(Track("1", "Песня", "Маяк"), Track("2", "Маяк на берегу"),
            Track("3", "Маяк"), Track("4", "100% Beyoncé", "R&B"), Track("5", "Новый маяк"))
        assertEquals(listOf("3", "2", "5", "1"), searchLibrary("маяк", songs).tracks.map { it.path })
        assertEquals(listOf(songs[3]), searchLibrary("beyonce 100% r&b", songs).tracks)
        assertEquals(listOf(songs[3]), searchLibrary("%", songs).tracks)
    }

}
