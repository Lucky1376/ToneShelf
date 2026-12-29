package pixelplayer.desktop.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import pixelplayer.desktop.library.LibraryQuery
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.groupLibrary

class ArtistDiscographyTest {
    private val catalog = groupLibrary(
        listOf(
            Track("rain.flac", "Rain", artist = "Mira", album = "Night Garden", albumArtist = "Mira", year = "2024-06-07", genre = "Ambient"),
            Track("moon.flac", "Moon", artist = "Mira", album = "Night Garden", albumArtist = "Mira", year = "2024", genre = "Ambient"),
            Track("rise.flac", "Rise", artist = "Mira", album = "Sky", year = "2024"),
            Track("dawn.flac", "Dawn", artist = "Mira", album = "First Light", year = "2019"),
            Track("blue.flac", "Blue", artist = "Mira", album = "For the Sea", year = "0000"),
            Track("duet.flac", "Duet", artist = "Different, Mira", album = "Gathering", albumArtist = "Various", number = 1, year = "2021"),
            Track("orchestra.flac", "Orchestra", artist = "Different", album = "Gathering", albumArtist = "Various", number = 2, year = "2021"),
        ),
    )
    private val artist = catalog.artists.single { it.key == "mira" }
    private val releases = artistDiscography(artist, catalog.albumsByKey)

    @Test
    fun datesGroupByYearAndKeepUnknownYearLastInBothDirections() {
        val query = LibraryQuery("")
        val newest = filterArtistDiscography(releases, query, LibrarySort.Date, descending = true)
        val oldest = filterArtistDiscography(releases, query, LibrarySort.Date, descending = false)
        assertEquals(listOf(2024, 2021, 2019, null), newest.map { it.year })
        assertEquals(listOf(2019, 2021, 2024, null), oldest.map { it.year })
        assertEquals(listOf("Night Garden", "Sky"), newest.first().releases.map { it.album.title })
    }

    @Test
    fun searchMatchesReleaseMetadataOrIndividualContributions() {
        val releaseMatch = filterArtistDiscography(releases, LibraryQuery("ambient 2024"), LibrarySort.Date, true)
            .single().releases.single()
        val trackMatch = filterArtistDiscography(releases, LibraryQuery("garden rain"), LibrarySort.Date, true)
            .single().releases.single()
        assertEquals(listOf("Moon", "Rain"), releaseMatch.tracks.map { it.title })
        assertEquals(listOf("Rain"), trackMatch.tracks.map { it.title })
        val compilation = releases.single { it.album.title == "Gathering" }
        assertEquals(listOf("Duet"), compilation.tracks.map { it.title })
        assertEquals(listOf("Duet", "Orchestra"), compilation.album.tracks.map { it.title })
    }

    @Test
    fun sortingByTrackCountKeepsYearsTogether() {
        val sections = filterArtistDiscography(releases, LibraryQuery(""), LibrarySort.Count, descending = false)
        assertEquals(listOf(2024, 2021, 2019, null), sections.map { it.year })
        assertEquals(listOf("Sky", "Night Garden"), sections.first().releases.map { it.album.title })
    }

    @Test
    fun releaseTypeUsesAlbumSizeEvenWhenOnlyOneTrackMatches() {
        val matched = filterArtistDiscography(releases, LibraryQuery("garden rain"), LibrarySort.Date, true)
            .single().releases.single()
        val full = releases.single { it.album.title == "Night Garden" }
        val single = releases.single { it.album.title == "Sky" }
        assertEquals(ReleaseKind.Single, single.kind)
        assertEquals(ReleaseKind.Ep, matched.kind)
        assertEquals(ReleaseKind.Ep, full.copy(album = full.album.copy(tracks = List(4) { full.tracks.first() })).kind)
        assertEquals(ReleaseKind.Album, full.copy(album = full.album.copy(tracks = List(5) { full.tracks.first() })).kind)
        assertFalse(single.canExpand)
        assertFalse(matched.canExpand)
        assertTrue(full.canExpand)
    }

    @Test
    fun currentReleaseCanPauseAndResumeEvenWhenItsPlayingTrackWasFilteredOut() {
        val release = releases.single { it.album.title == "Gathering" }
        assertEquals(ReleasePlayback.Pause, release.playback("orchestra.flac", playing = true))
        assertEquals(ReleasePlayback.Resume, release.playback("orchestra.flac", playing = false))
        assertEquals(ReleasePlayback.Start, release.playback("rise.flac", playing = true))
        assertEquals(ReleasePlayback.Start, release.playback(null, playing = false))
    }
}
