package pixelplayer.desktop.library

import kotlin.test.Test
import kotlin.test.assertEquals

class HomeSuggestionsTest {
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
