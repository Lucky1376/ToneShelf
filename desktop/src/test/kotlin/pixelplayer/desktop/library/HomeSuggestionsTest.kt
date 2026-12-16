package pixelplayer.desktop.library

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class HomeSuggestionsTest {
    @Test
    fun `mix shares one slot across a matching local and server recording`() {
        val local = Track("local", "Song", "Artist", "Album", 20_000, number = 1)
        val duplicate = local.copy(path = "server", durationMs = 20_900)
        val distinct = duplicate.copy(path = "different", durationMs = 40_000)
        val catalog = DailyMixCatalog(listOf(local), listOf(duplicate, distinct))
        assertEquals(listOf(local, distinct), catalog.tracks)
        assertEquals(local, catalog.representative(duplicate))
    }
    @Test
    fun dailyMixStaysInOrderForTheDayAndSeparatesArtists() {
        val catalog = (1..48).map { Track("track-$it", "Song $it", "Artist ${it % 8}") }
        val day = LocalDate.of(2026, 12, 8)
        val mix = dailyMix(catalog, emptySet(), emptyList(), emptyList(), day)
        assertEquals(30, mix.distinct().size)
        assertEquals(mix, dailyMix(catalog.reversed(), emptySet(), emptyList(), emptyList(), day))
        assertNotEquals(mix, dailyMix(catalog, emptySet(), emptyList(), emptyList(), day.plusDays(1)))
        assertEquals(0, mix.zipWithNext().count { (a, b) -> a.artist == b.artist })
    }
    @Test
    fun recommendsUnheardSongsByRelatedArtistWithoutRepeatingCurrentOrFavorites() {
        val favorite = Track("favorite", "Favorite", "North", genre = "Rock")
        val current = Track("current", "Current", "North")
        val relatedArtist = Track("artist", "By artist", "North;East")
        val relatedGenre = Track("genre", "By genre", "South", genre = "Rock")
        val unrelated = Track("other", "Other", "West", genre = "Jazz")
        val songs = listOf(unrelated, relatedGenre, favorite, relatedArtist, current)

        assertEquals(
            listOf(relatedArtist, relatedGenre),
            suggestHomeTracks(songs, setOf(favorite.path), emptyList(), current),
        )
    }

    @Test
    fun avoidsInventingPersonalRecommendationsWithoutHistoryOrFavorites() {
        assertEquals(emptyList(), suggestHomeTracks(listOf(Track("x", "One")), emptySet(), emptyList(), null))
    }
}
