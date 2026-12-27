package pixelplayer.desktop.online

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.io.IOException
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VkAudioApiTest {
    @Test
    fun `accepts the VK audio CDN with the existing HTTPS restrictions`() {
        val url = "https://psv4.vkuseraudio.ru/track.mp3"
        assertEquals(URI(url), vkImageUri(url))
        assertNull(vkImageUri("https://vkuseraudio.ru.example.com/track.mp3"))
        assertNull(vkImageUri("http://psv4.vkuseraudio.ru/track.mp3"))
    }

    @Test
    fun `reads album and playlist cards separately with their access links`() {
        val html = """
            <div class="CatalogBlock__content CatalogBlock__search_global_albums_header">
            <a href="/audio?section=recoms_block&amp;type=albumBlock">Все</a></div>
            <div class="CatalogBlock__content" data-id='albumList' data-next="nextPage">
            <div class="audio_pl_item2">
            <a class="audio_pl__cover" href="/music/album/-21_9_albumHash">
            <img src='https://sun9-1.vkuserphoto.ru/album.jpg' alt='Album &amp; EP'></a></div>
            <div class="audio_pl_item2">
            <a class="audio_pl__cover" href="/music/playlist/-21_8_listHash">
            <img src='https://sun9-1.vkuserphoto.ru/list.jpg' alt='Playlist'></a></div>
            </div>
        """.trimIndent()
        val releases = parseVkSearchReleases(html, emptyList())
        assertEquals(listOf("Album & EP", "Playlist"), releases.map(VkPlaylist::title))
        assertEquals(listOf(true, false), releases.map(VkPlaylist::officialAlbum))
        assertEquals(listOf("albumHash", "listHash"), releases.map(VkPlaylist::accessHash))
        assertEquals("albumBlock", parseVkSearchSections(html)[VkSearchKind.Albums])
        assertEquals("albumList|nextPage", parseVkSectionCursor(html))
    }

    @Test
    fun `keeps artist identity when two profiles share a name`() {
        val html = """
            <div class="audio_block_small_item audio_block_small_item--artist" data-title="Same name">
              <div class="audio_block_small_item__img" href="/artist/first?ref=search_global_artists"
                   style="background-image: url(https://sun9-1.vkuserphoto.ru/artist.jpg)"></div>
            </div>
            <div class="audio_block_small_item audio_block_small_item--artist" data-title="Same name">
              <div class="audio_block_small_item__img" href="/artist/other"></div>
            </div>
        """.trimIndent()
        val artists = parseVkHtmlArtists(html)
        assertEquals(listOf("first", "other"), artists.map(VkArtist::key))
        assertTrue(artists.first().cover.endsWith("artist.jpg"))
        val track = checkNotNull(parseTrackArray(Json.parseToJsonElement("""
            {"id": 8, "owner_id": -21, "title": "Song", "artist": "Same name",
             "main_artists": [{"name": "Same name", "domain": "first"}],
             "album": {"id": 9, "owner_id": -21, "title": "Album"}}
        """), userId = 0))
        assertTrue(vkArtistMatches(track, artists.first()))
        assertFalse(vkArtistMatches(track, artists.last()))
        assertEquals("-21_9", track.release?.key)
    }

    @Test
    fun resolvesAnArtistFromANumericCreditToTheCatalogPortrait() {
        val credit = VkArtist("Same name", id = "40")
        val profile = VkArtist("Same name", slug = "known", cover = "https://sun9-1.vkuserphoto.ru/known.jpg")
        val other = VkArtist("Same name", slug = "41", id = "41")
        val track = VkTrack("1_2", 1, 2, "Track", "Same name", 0, credits = listOf(credit.copy(slug = profile.slug)))
        val overview = VkSearchPage(items = listOf(track), artists = listOf(other, profile))

        assertEquals(profile.copy(id = "40"), vkArtistProfile(credit, overview))
        assertEquals(credit, vkArtistProfile(credit, overview.copy(items = emptyList())))
        assertEquals(profile.copy(id = "40"), vkArtistProfile(credit, VkSearchPage(artists = listOf(profile))))
        assertEquals(other, vkArtistProfile(other, overview))
    }

    @Test
    fun artistWithOnlyAlbumsLoadsMatchingTracksFromAFewReleases() = runBlocking {
        val artist = VkArtist("Same name", slug = "known", id = "40")
        val valid = VkTrack("1_2", 1, 2, "Track", artist.name, 0, credits = listOf(artist))
        val other = valid.copy(key = "1_3", credits = listOf(artist.copy(id = "41", slug = "other")))
        val unknown = valid.copy(key = "1_4", credits = emptyList())
        val albums = (1L..4L).map { VkPlaylist("1_$it", 1, it, "Album $it", count = 10, officialAlbum = true) }
        val page = VkArtistPage(artist, emptyList(), albums)
        val fallback = page.withAlbumTracks(requireArtistIdentity = true) { album ->
            when (album.id) {
                1L -> throw IOException("Album unavailable")
                2L -> listOf(other, unknown, valid)
                3L -> listOf(valid)
                else -> error("Loaded too many albums")
            }
        }
        assertEquals(listOf(valid), fallback.tracks)
        assertEquals(albums, fallback.albums)
        assertTrue(fallback.tracksFromAlbums)
    }

    @Test
    fun artistWithSearchTracksKeepsThemWithoutLoadingAlbums() = runBlocking {
        val artist = VkArtist("Artist", slug = "known")
        val track = VkTrack("1_2", 1, 2, "Track", artist.name, 0, credits = listOf(artist))
        val album = VkPlaylist("1_3", 1, 3, "Album", officialAlbum = true)
        val page = VkArtistPage(artist, listOf(track), listOf(album))
        assertEquals(page, page.withAlbumTracks(requireArtistIdentity = false) { error("Album fetch was unnecessary") })
    }

    @Test
    fun aLongUnquotedTagAttributeDoesNotBreakArtistResults() {
        val longTag = "<div data-catalog=" + "a".repeat(32_768) + ">"
        val card = """
            <div class="audio_block_small_item audio_block_small_item--artist" data-title="Artist">
              <div class="audio_block_small_item__img" href="/artist/artist-id"
                   style="content: '&gt;'; background-image: url(https://sun9-1.vkuserphoto.ru/artist.jpg)"></div>
            </div>
        """.trimIndent()
        val artist = parseVkHtmlArtists(longTag + card).single()
        assertEquals("artist-id", artist.slug)
        assertTrue(artist.cover.endsWith("artist.jpg"))
    }
}
