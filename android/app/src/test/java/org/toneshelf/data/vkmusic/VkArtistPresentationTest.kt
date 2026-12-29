package org.toneshelf.data.vkmusic

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import org.toneshelf.presentation.viewmodel.collectVkTracks
import org.toneshelf.presentation.viewmodel.searchVkLibrary
import org.toneshelf.data.model.PlayerInfo
import org.toneshelf.data.model.supportsTrackLikes

class VkArtistPresentationTest {
    @Test
    fun shuffleIncludesUnseenPagesOnceAndStopsAtRepeatedCursor() = runBlocking {
        val first = VkTrack("a", 1, 1, "First", "Artist", 100)
        val last = first.copy(key = "b", id = 2, title = "Last")
        val cursors = mutableListOf<String>()
        val songs = collectVkTracks(VkSearchPage(listOf(first), "next")) { cursor ->
            cursors.add(cursor)
            check(cursors.size <= 2)
            if (cursor == "next") VkSearchPage(cursor = "last")
            else VkSearchPage(listOf(first, last), "next")
        }
        assertThat(cursors).containsExactly("next", "last").inOrder()
        assertThat(songs).containsExactly(first, last).inOrder()
    }

    @Test
    fun savedTracksCanHaveAnotherOwnerAndAppearAfterUnmatchedPages() = runBlocking {
        val wanted = VkTrack("foreign", -44, 71, "Аквариум", "Sqwore", 100, album = "Ещё")
        val unrelated = VkTrack("mine", 1, 21, "Track", "Other", 100)
        val result = searchVkLibrary("  SQwOre   аква еще ", null) { cursor ->
            if (cursor == null) VkSearchPage(listOf(unrelated), "2")
            else VkSearchPage(listOf(wanted, unrelated), "3")
        }
        assertThat(result.items).containsExactly(wanted)
        assertThat(result.cursor).isEqualTo("3")
    }

    @Test
    fun guestCreditsMatchAndRepeatedEmptyCursorsStop() = runBlocking {
        val song = VkTrack("track", 6, 12, "Single", "Other", 99, credits = listOf(VkArtist("Sqwore")))
        val library = VkSearchPage(listOf(song), "same")
        assertThat(searchVkLibrary("sqwore", null) { library }.items).containsExactly(song)
        assertThat(searchVkLibrary("missing", null) { library }).isEqualTo(VkSearchPage())
    }

    @Test
    fun albumMetadataIncludesCreditsAndOnlyValidYears() {
        fun album(year: Int) = parsePlaylist(Json.parseToJsonElement("""
            {"id":42,"owner_id":-2,"release_year":$year,"main_artists":[{"name":"First","id":"41"}]}
        """))
        assertThat(album(2023)?.year).isEqualTo(2023L)
        assertThat(album(2023)?.artists?.single()?.name).isEqualTo("First")
        assertThat(album(0)?.year).isNull()
        val section = Json.parseToJsonElement("""{"releaseYear":"2021","list":[]}""").jsonObject
        assertThat(section.albumYear()).isEqualTo(2021L)
    }

    @Test
    fun onlyVkTracksHideTheLikeAction() {
        assertThat(supportsTrackLikes("vk:1:2_3")).isFalse()
        assertThat(supportsTrackLikes("yandex:1:2")).isTrue()
        assertThat(supportsTrackLikes("123")).isTrue()
        assertThat(PlayerInfo(canFavorite = false)).isNotEqualTo(PlayerInfo())
    }

    @Test
    fun artistsKeepIndependentPhotosAndRejectForeignHosts() {
        val credits = parseVkArtistCredits(Json.parseToJsonElement("""[
            {"name":"First","id":"41","photo":[
                {"width":80,"url":"https://img.userapi.com/small"},
                {"width":400,"url":"//img.userapi.com/large"}
            ]},
            {"name":"Second","id":"42","photo":"https://example.org/other"}
        ]""").jsonArray)
        assertThat(credits.map { it.cover }).containsExactly("https://img.userapi.com/large", "").inOrder()
        assertThat(credits.map { it.localId() }).containsExactly(41L, 42L).inOrder()
    }

    @Test
    fun onlyAUniqueArtistGetsTheMatchingCatalogPortrait() {
        val html = """
            <div class="audio_block_small_item--artist" data-title="Solo">
              <a class="audio_block_small_item__img" href="/artist/solo"
                 style="background-image:url(//img.userapi.com/solo)"></a>
            </div>
            <div class="audio_block_small_item--artist" data-title="Band">
              <a class="audio_block_small_item__img" href="/artist/band"
                 style="background-image:url(https://img.userapi.com/band)"></a>
            </div>
        """.trimIndent()
        val cards = parseVkHtmlArtists(html)
        assertThat(cards).hasSize(2)
        val artist = VkArtist("Solo", id = "32")
        val profile = vkArtistProfile(artist, VkSearchPage(artists = cards))
        assertThat(profile.cover).isEqualTo("https://img.userapi.com/solo")
        assertThat(profile.id).isEqualTo("32")
        val ambiguous = cards + VkArtist("Solo", slug = "other", cover = "https://img.userapi.com/other")
        assertThat(vkArtistProfile(artist, VkSearchPage(artists = ambiguous))).isEqualTo(artist)
    }
}
