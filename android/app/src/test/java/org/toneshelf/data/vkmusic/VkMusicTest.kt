package org.toneshelf.data.vkmusic

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class VkMusicTest {
    @Test
    fun rejectsAccountChangesAndExpiredLogin() {
        val reply = """{"statsMeta":{"id":12345},"payload":[0,["",{}]]}"""
        assertThat(vkPayload("<!--$reply", 12345).objectAt("statsMeta")?.longAt("id")).isEqualTo(12345L)
        assertThrows(VkSignInRequired::class.java) { vkPayload(reply, 54321) }
        assertThrows(VkSignInRequired::class.java) { vkPayload("""{"payload":[3,[]]}""", 12345) }
    }

    @Test
    fun onlyVkHttpsMediaIsPlayableAndStreamUrlsStayOutOfTheQueue() {
        val url = "https://audio.vkuseraudio.net/a/index.m3u8?temporary=yes"
        assertThat(vkStreamUri(url)).isNotNull()
        for (invalid in listOf("https://vk.ru.fake.invalid/a", "file:///sdcard/music", "http://vk.ru/a",
            "https://evil@vk.ru/a", "https://vk.com/audio_api_unavailable?extra=x")) {
            assertThat(vkStreamUri(invalid)).isNull()
        }
        val track = parseTrackArray(Json.parseToJsonElement(
            """[5,-10,"$url","A &amp; B","Artist",88,null,null,null,null,0,null,null,"//code///key"]"""
        ), 12345)!!
        val song = track.song(12345)
        assertThat(song.title).isEqualTo("A & B")
        assertThat(song.duration).isEqualTo(88_000L)
        assertThat(song.path).isEqualTo("toneshelf-vk://track/12345/-10_5")
        assertThat(song.path).isNotEqualTo(track.song(54321).path)
        assertThat(song.contentUriString).isEqualTo(song.path)
    }

    @Test
    fun choosesAnAvailableAudioStreamFromBothMetadataFormats() {
        val url = "https://audio.vkuseraudio.net/a/index.m3u8"
        val meta = Json.parseToJsonElement(
            """{"audio_streams":[{"url":"http://example.org/song"},{"url":"$url"}]}"""
        )
        for (item in listOf(meta, kotlinx.serialization.json.JsonPrimitive(meta.toString()))) {
            val row = Json.parseToJsonElement("""[5,42,"","Title","Artist",80,0,0,0,0,0,0,$item]""")
            assertThat(parseTrackArray(row, 42)?.url).isEqualTo(url)
        }
    }

    @Test
    fun searchCardsOnlyInheritStreamsFromTheSameOwnerAndTrack() {
        val card = VkTrack("2_4", 2, 4, "Title", "Artist", 123000)
        val source = card.copy(url = "https://cdn.vkuseraudio.net/a/index.m3u8", urlHash = "fresh")
        val unrelated = source.copy(key = "3_4", ownerId = 3)
        assertThat(mergeVkTrackSources(listOf(card), listOf(unrelated))).containsExactly(card)
        assertThat(mergeVkTrackSources(listOf(card), listOf(unrelated, source))).containsExactly(source)
        val row = Json.parseToJsonElement(
            """[4,2,"","Title","Artist",123,0,0,0,0,0,0,{"audio_streams":["//cdn.vkuseraudio.net/a/index.m3u8"]}]"""
        )
        assertThat(parseTrackArray(row, 42)?.url).isEqualTo(source.url)
    }

    @Test
    fun resolvesOnlyTheRequestedAccountAndTrackAcrossRefreshAndRestore() {
        val path = "toneshelf-vk://track/8/-2_9"
        assertThat(vkTrackKey(path, 8L)).isEqualTo("-2_9")
        assertThat(vkTrackKey(path, 9L)).isNull()
        assertThat(vkTrackKey("-2_9", 8L)).isNull()
        assertThat(vkTrackKey("$path/extra", 8L)).isNull()
        val url = "https://audio.vkuseraudio.net/a/index.m3u8"
        val cached = VkTrack("-2_9", -2, 9, "Track", "Artist", 123000, url = url)
        val other = Json.parseToJsonElement("""[9,-3,"$url","Track","Artist",123]""")
        val empty = Json.parseToJsonElement("""[9,-2,"","Track","Artist",123]""")
        val fresh = Json.parseToJsonElement("""[9,-2,"$url?new=1","Track","Artist",123]""")
        assertThat(vkPlaybackStream("-2_9", listOf(other, empty), null, 8)).isNull()
        assertThat(vkPlaybackStream("-2_9", listOf(other, empty), cached, 8)).isEqualTo(url)
        assertThat(vkPlaybackStream("-2_9", listOf(other, empty, fresh), cached, 8)).isEqualTo("$url?new=1")
    }

    @Test
    fun unmasksMaskedCatalogLinksBackToTheDirectStream() {
        val plain = "https://cs1-75v4.vkuseraudio.net/s/v1/dd/A1b2C3.mp3?ct=0"
        val masked = "https://vk.ru/audio_api_unavailable?extra=" +
            "lJfHmtnbCZmWl21JyY5Iq3bOzs83lMr2zhnODNnYl3v2Ds9PBJOTA2G/DdvKB3nLmNaVmt0Ol3q=" +
            "#AqSXmWL2cxmlnW=="
        assertThat(VkUrlUnmask.unmask(masked, 8)).isEqualTo(plain)
        val row = Json.parseToJsonElement("""[9,-2,"$masked","Track","Artist",123]""")
        assertThat(parseTrackArray(row, 8)?.url).isEqualTo(plain)
        // A wrong account seed cannot recover the stream: the link stays masked and is dropped.
        assertThat(parseTrackArray(row, 9)?.url).isEmpty()
        assertThat(VkUrlUnmask.unmask("https://vk.ru/audio_api_unavailable", 8))
            .isEqualTo("https://vk.ru/audio_api_unavailable")
    }

    @Test
    fun recommendationsAndArtistFallbackRespectIdentity() = runBlocking<Unit> {
        val playlist = parseVkForYouPlaylist(listOf(Json.parseToJsonElement(
            """{"owner_id":42,"id":2,"is_generated_playlist":true,"title":"Для вас"}"""
        )))!!
        val artist = VkArtist("GONE.Fludd", id = "8")
        val track = VkTrack("42_1", 42, 1, "Track", artist.name, 1000, credits = listOf(artist))
        val page = VkArtistPage(artist, emptyList(), listOf(playlist.copy(officialAlbum = true)))
        val filled = page.withAlbumTracks(true) {
            listOf(track, track, track.copy(key = "42_2", credits = listOf(artist.copy(id = "9"))))
        }
        assertThat(filled.tracks).containsExactly(track)
    }
}
