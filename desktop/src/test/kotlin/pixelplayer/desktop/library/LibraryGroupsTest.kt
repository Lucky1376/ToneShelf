package pixelplayer.desktop.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class LibraryGroupsTest {
    @Test
    fun `home ranks named albums and artists while keeping the full lookup index`() {
        val songs = (1..20).map { n ->
            Track("track-$n", "Song", artist = "Artist $n", album = "Release $n", year = (2000 + n).toString())
        }
        val groups = groupLibrary(songs + Track("extra", "Bonus", artist = "Artist 9", year = "2026"))
        assertEquals(songs.takeLast(16).reversed().map { it.album }, groups.latestAlbums.map { it.title })
        assertEquals(16, groups.mostRepresentedArtists.size)
        assertEquals("Artist 9", groups.mostRepresentedArtists.first().name)
        assertEquals(groups.albums, groups.albums.map { groups.albumsByKey.getValue(it.key) })
        assertEquals(groups.artists, groups.artists.map { groups.artistsByKey.getValue(it.key) })
    }

    @Test
    fun `explicit and missing album credits preserve features and escaped names`() {
        val first = Track("rock/a.flac", "  Intro  ", artist = "A;B", albumArtist = "A;B", album = "Night", number = 1)
        val second = first.copy(path = "rock/b.flac", title = "Song [ft. C]", albumArtist = "", number = 2)
        val groups = groupLibrary(listOf(first, second))
        assertEquals(listOf(first, second), groups.albums.single().tracks)
        assertEquals(listOf("a", "b", "c"), groups.artists.map { it.key })
        assertEquals("Intro", first.displayTitle())
        assertEquals("Song", second.displayTitle())
        assertEquals(listOf("A/B"), splitArtistCredits("A\\\\/B"))
    }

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
