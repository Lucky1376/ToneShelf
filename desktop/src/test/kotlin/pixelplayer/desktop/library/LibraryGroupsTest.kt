package pixelplayer.desktop.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class LibraryGroupsTest {
    @Test
    fun creditsFollowAndroidDelimitersAndIncludeFeaturedArtists() {
        val track = Track("path", "Song (feat. North & East)", artist = "AC\\\\/DC, C++ + NORTH; West feat. South")
        val index = groupLibrary(listOf(track))
        assertEquals(setOf("ac/dc", "c++", "north", "east", "west", "south"), index.artists.map { it.key }.toSet())
        assertEquals("Song", track.displayTitle())
        assertEquals("AC/DC, C++, NORTH, West, South, East", track.displayArtist())
    }

    @Test
    fun releaseGroupsCompilationTracksAndSeparatesSameNameAlbums() {
        val first = Track("first", "One", artist = "North", album = "Night", albumArtist = "Together", number = 1)
        val second = Track("second", "Two", artist = "South", album = "night ", albumArtist = " together ", number = 2)
        val other = Track("other", "Three", artist = "Other", album = "Night", albumArtist = "Other")
        val albums = groupLibrary(listOf(second, other, first)).albums
        val compilation = albums.single { it.tracks.size == 2 }
        assertEquals(listOf(first, second), compilation.tracks)
        assertNotEquals(albums.single { it.tracks.size == 1 }.key, compilation.key)
        assertEquals(listOf(compilation.key), groupLibrary(listOf(second, first)).artists.first { it.key == "north" }.releaseKeys)
    }
}
