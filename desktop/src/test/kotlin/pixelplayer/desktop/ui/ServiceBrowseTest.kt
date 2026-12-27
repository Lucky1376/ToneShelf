package pixelplayer.desktop.ui

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import pixelplayer.desktop.online.parsePlaylist
import kotlin.test.Test
import kotlin.test.assertEquals
import pixelplayer.desktop.online.VkLibraryPage
import pixelplayer.desktop.online.VkTrack
import pixelplayer.desktop.online.YandexCatalog
import pixelplayer.desktop.online.YandexRelease

class ServiceBrowseTest {
    @Test
    fun albumYearIsOptionalAndValidated() {
        fun year(value: Int) = parsePlaylist(Json.parseToJsonElement(
            """{"id":7,"owner_id":9,"releaseYear":$value}"""
        ))?.year
        assertEquals(2025L, year(2025))
        assertEquals(null, year(0))
    }

    @Test
    fun librarySearchUsesSavedTracksIncludingDifferentOwnersAndStopsAtRepeatedCursor() = runBlocking {
        val song = VkTrack("one", 512, 1, "Track", "Sqwore", 100)
        val second = song.copy(key = "two", artist = "Another artist")
        val cursors = mutableListOf<String>()
        val tracks = collectLibrary(listOf(second), "1") {
            cursors.add(it)
            if (it == "1") VkLibraryPage(emptyList(), "2") else VkLibraryPage(listOf(song, second), "1")
        }
        assertEquals(listOf("1", "2"), cursors)
        assertEquals(listOf(second, song), tracks)
        assertEquals(listOf(song), tracks.inLibrary("sqwOre  track"))
    }

    @Test
    fun artistSeparatesAppearancesAndCountsSongBoundaries() {
        val releases = (1L..4L).map { YandexRelease(it, "Release", YandexCatalog.ALBUM, trackCount = it) }
        val groups = artistGroups(releases + releases, listOf(releases.last()))
        assertEquals(listOf(listOf(3L), listOf(1L, 2L), listOf(4L)), groups.map { it.map(YandexRelease::id) })
        assertEquals(2, artistGroups(releases, emptyList()).size)
    }
}
