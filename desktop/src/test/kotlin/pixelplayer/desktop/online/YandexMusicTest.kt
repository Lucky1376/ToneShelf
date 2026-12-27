package pixelplayer.desktop.online

import kotlinx.coroutines.runBlocking
import pixelplayer.desktop.platform.CredentialStore
import java.net.URI
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class YandexMusicTest {
    @Test
    fun acceptsOnlyTheExpectedYandexOAuthCallback() {
        val token = "fixture-test-token"
        val fragment = "#state=login-123&access_token=$token"
        assertEquals(token, yandexOAuthToken("https://music.yandex.ru/$fragment", "login-123"))
        assertNull(yandexOAuthToken("https://music.yandex.ru/$fragment", "other"))
        assertNull(yandexOAuthToken("https://music.yandex.ru.example.org/$fragment", "login-123"))
        assertNull(yandexOAuthToken("http://music.yandex.ru/$fragment", "login-123"))
        assertNull(yandexOAuthToken("https://music.yandex.ru/another$fragment", "login-123"))
    }

    @Test
    fun storesOnlyAValidatedTokenAndRestoresTheAccount() {
        val secret = TestSecret()
        val account = music(secret) { _, token, _ ->
            if (token != TOKEN) throw YandexMusicException(YandexFailure.TOKEN)
            accountJson(true)
        }
        assertFailsWith<YandexMusicException> { account.connect("wrong-token") }
        assertNull(secret.token)
        account.connect(TOKEN)
        assertEquals(YandexProfile(73, "Fixture", true), account.profile.value)
        assertEquals(TOKEN, secret.token)

        val restored = music(secret) { _, token, _ -> accountJson(token == TOKEN) }
        restored.restore()
        assertEquals(account.profile.value, restored.profile.value)
        restored.disconnect()
        assertNull(restored.profile.value)
        assertNull(secret.token)
    }

    @Test
    fun resolvesOnlyAuthorizedFullTracksAndKeepsTheTokenOffTheCdn() {
        val calls = mutableListOf<Pair<String, String?>>()
        val account = music { uri, token, _ ->
            calls += uri.host to token
            when (uri.path) {
                "/account/status" -> accountJson(true)
                "/tracks/14/download-info" -> """
                    {"result":[
                        {"codec":"mp3","bitrateInKbps":320,"preview":true,"downloadInfoUrl":"https://storage.mds.yandex.net/preview"},
                        {"codec":"mp3","bitrateInKbps":256,"preview":false,"downloadInfoUrl":"https://elsewhere.test/stream"},
                        {"codec":"mp3","bitrateInKbps":192,"preview":false,"downloadInfoUrl":"https://storage.mds.yandex.net/full"}
                    ]}
                """.trimIndent()
                "/full" -> MANIFEST
                else -> error("Unexpected request")
            }
        }
        account.connect(TOKEN)
        val stream = URI.create(account.playbackUrl(TRACK_URL))
        assertEquals("s50vla.storage.yandex.net", stream.host)
        assertEquals("/get-mp3/b517cc50020f6cccf7afb69c2cee6d73/4B31f8e71a9f6b2A/track.mp3", stream.path)
        assertEquals("storage.mds.yandex.net" to null, calls.last())
        assertTrue(calls.dropLast(1).all { it == "api.music.yandex.net" to TOKEN })
    }

    @Test
    fun stopsWithoutPlusOrAFullStream() {
        var requests = 0
        val unpaid = music { _, _, _ -> requests++; accountJson(false) }
        unpaid.connect(TOKEN)
        assertEquals(YandexFailure.SUBSCRIPTION, assertFailsWith<YandexMusicException> { unpaid.playbackUrl(TRACK_URL) }.reason)
        assertEquals(1, requests)

        val preview = music { uri, _, _ ->
            if (uri.path == "/account/status") accountJson(true)
            else """{"result":[{"preview":true,"codec":"mp3","downloadInfoUrl":"https://storage.yandex.net/fake"}]}"""
        }
        preview.connect(TOKEN)
        assertEquals(YandexFailure.NO_STREAM, assertFailsWith<YandexMusicException> { preview.playbackUrl(TRACK_URL) }.reason)
    }

    @Test
    fun rejectsUntrustedAndMalformedManifests() {
        val foreignHost = MANIFEST.replace("s50vla.storage.yandex.net", "storage.yandex.net.example.org")
        assertFailsWith<YandexMusicException> { yandexStreamFromManifest(foreignHost) }
        assertFailsWith<YandexMusicException> {
            yandexStreamFromManifest(MANIFEST.replace("4B31f8e71a9f6b2A", "../another-path"))
        }
        assertFailsWith<YandexMusicException> {
            yandexStreamFromManifest("""<!DOCTYPE test [<!ENTITY x SYSTEM "file:///missing">]>$MANIFEST""")
        }
    }

    @Test
    fun mapsTheCatalogLikesPlaylistsAndWaveToTheDesktopTrackModel() = runBlocking {
        val account = music { uri, token, form ->
            assertEquals(TOKEN, token)
            when {
                uri.path == "/account/status" -> accountJson(true)
                uri.path == "/search" && uri.query.contains("type=track") ->
                    """{"result":{"tracks":{"pager":{"perPage":1,"total":2},"results":[$TRACK]}}}"""
                uri.path == "/search" && uri.query.contains("type=album") ->
                    """{"result":{"albums":{"results":[{"id":54,"title":"Album"}]}}}"""
                uri.path == "/albums/54/with-tracks" ->
                    """{"result":{"id":54,"title":"Album","coverUri":"avatars.yandex.net/album/%%","volumes":[[$TRACK]]}}"""
                uri.path == "/search" && uri.query.contains("type=playlist") ->
                    """{"result":{"playlists":{"results":[{"kind":7,"title":"Mix","owner":{"uid":73}}]}}}"""
                uri.path == "/users/73/playlists/create" && form == "title=Private+mix&visibility=private" ->
                    """{"result":{"kind":8,"title":"Private mix"}}"""
                uri.path == "/users/73/playlists/list" -> """{"result":[{"kind":7,"title":"Mix"}]}"""
                uri.path == "/users/73/playlists/7" -> """{"result":{"tracks":[{"track":$TRACK}]}}"""
                uri.path == "/users/73/likes/tracks" -> """{"result":{"library":{"tracks":[{"id":"14","albumId":"54"}]}}}"""
                uri.path == "/tracks" && uri.query == "track-ids=14:54" -> """{"result":[$TRACK]}"""
                uri.path == "/users/73/likes/tracks/remove" && form == "track-ids=14" -> """{"result":{"revision":1}}"""
                uri.path == "/users/73/likes/tracks/add-multiple" && form == "track-ids=14" -> """{"result":{"revision":2}}"""
                uri.path == "/rotor/session/new" && form?.contains("user:onyourwave") == true ->
                    """{"result":{"radioSessionId":"fixture","sequence":[{"type":"track","track":$TRACK}]}}"""
                uri.path == "/rotor/session/fixture/tracks" && form == """{"queue":["14"]}""" ->
                    """{"result":{"sequence":[{"type":"track","track":$TRACK}]}}"""
                else -> error("Unexpected request: " + uri.path)
            }
        }
        account.connect(TOKEN)
        val search = account.search("Music & songs")
        val item = search.tracks.single()
        assertEquals(1, search.nextPage)
        assertEquals(TRACK_URL, item.track.path)
        assertEquals(180_000L, item.track.durationMs)
        assertEquals("https://avatars.yandex.net/some/400x400", item.cover)
        assertEquals(listOf(YandexRelease(19, "Artist", YandexCatalog.ARTIST)), item.artists)
        assertEquals("https://avatars.yandex.net/album/400x400", item.album?.cover)
        val album = account.release(account.searchReleases("Album", YandexCatalog.ALBUM).entries.single())
        assertEquals(item, album.tracks.single())
        assertEquals(item.album?.cover, album.release?.cover)
        assertEquals(item, account.release(account.searchReleases("Mix", YandexCatalog.PLAYLIST).entries.single()).tracks.single())
        account.createPlaylist("Private mix")
        assertEquals(item, account.likes().tracks.single())
        assertEquals(item, account.playlist(account.playlists().single().kind).single())
        assertEquals(setOf("14"), account.likedIds.value)
        assertEquals(false, account.toggleLiked(item.track))
        assertEquals(emptySet(), account.likedIds.value)
        assertEquals(true, account.toggleLiked(item.track))
        assertEquals(setOf("14"), account.likedIds.value)
        val wave = account.wave()
        assertEquals(YandexWaveCursor("fixture", listOf("14")), wave.cursor)
        assertEquals(item, account.wave(wave.cursor).tracks.single())
    }


    @Test
    fun loadsNavigationMetadataForATrackRestoredFromHistory() = runBlocking {
        val account = music { uri, _, _ ->
            when (uri.path) {
                "/account/status" -> accountJson(true)
                "/tracks" -> {
                    assertEquals("track-ids=14", uri.query)
                    """{"result":[$TRACK]}"""
                }
                "/artists/19/brief-info" ->
                    """{"result":{"artist":{"id":19,"name":"Artist","cover":{"uri":"avatars.yandex.net/portrait/%%"}}}}"""
                else -> error("Unexpected request: " + uri.path)
            }
        }
        account.connect(TOKEN)
        assertNull(account.trackDetails("C:/music/local.mp3"))
        val track = account.trackDetails(TRACK_URL)
        assertEquals(54L, track?.album?.id)
        assertEquals(19L, track?.artists?.single()?.id)
        assertEquals("https://avatars.yandex.net/portrait/400x400", account.artistCover(19))
    }

    @Test
    fun ranksTrackTitlesAndArtistCreditsBeforeIndirectMatches() = runBlocking {
        val account = music { uri, _, _ ->
            when (uri.path) {
                "/account/status" -> accountJson(true)
                "/search" -> """{"result":{"tracks":{"pager":{"perPage":7,"total":8},"results":[
                    {"id":"1","title":"Indirect result","artists":[{"id":11,"name":"elyaplugg"}]},
                    {"id":"2","title":"Feature","artists":[{"id":12,"name":"scally milano"},{"id":13,"name":"madk1d"}]},
                    {"id":"3","title":"Partial MADK1D","artists":[{"id":14,"name":"Other"}]},
                    {"id":"4","title":"First song","artists":[{"id":13,"name":"madk1d"}]},
                    {"id":"5","title":"MADK1D","version":"Live"},
                    {"id":"6","title":"Next song","artists":[{"id":13,"name":"Madk1d"}]},
                    {"id":"7","title":"Another indirect result"}
                ]}}}"""
                else -> error("Unexpected request: " + uri.path)
            }
        }
        account.connect(TOKEN)
        val result = account.search("madk1d")
        assertEquals(
            listOf("MADK1D (Live)", "First song", "Next song", "Feature", "Partial MADK1D",
                "Indirect result", "Another indirect result"),
            result.tracks.map { it.track.title },
        )
        assertEquals(1, result.nextPage)
    }

    @Test
    fun supplementsAnExactFeaturedArtistWithTheirOwnTracksOnTheFirstPage() = runBlocking {
        var artistRequests = 0
        val account = music { uri, _, _ ->
            when (uri.path) {
                "/account/status" -> accountJson(true)
                "/search" -> """{"result":{"tracks":{"pager":{"perPage":2,"total":4},"results":[
                    {"id":"1","title":"Indirect result"},
                    {"id":"2","title":"Feature","artists":[{"id":12,"name":"Other"},{"id":13,"name":"madk1d"}]}
                ]}}}"""
                "/artists/13/brief-info" -> {
                    artistRequests++
                    """{"result":{"popularTracks":[
                        {"id":"2","title":"Feature","artists":[{"id":12,"name":"Other"},{"id":13,"name":"madk1d"}]},
                        {"id":"3","title":"Artist's own song","artists":[{"id":13,"name":"madk1d"}]}
                    ]}}"""
                }
                else -> error("Unexpected request: " + uri.path)
            }
        }
        account.connect(TOKEN)
        val first = account.search("madk1d")
        assertEquals(listOf("Artist's own song", "Feature", "Indirect result"), first.tracks.map { it.track.title })
        assertEquals(1, first.nextPage)
        assertEquals(listOf("Feature", "Indirect result"), account.search("madk1d", 1).tracks.map { it.track.title })
        assertEquals(1, artistRequests)
    }

    @Test
    fun collectsAllArtistTracksAndFavoriteBatches() = runBlocking {
        var favoriteRequests = 0
        val ids = (1..61).toList()
        val singerPages = mutableListOf<Int>()
        val batchSizes = mutableListOf<Int>()
        fun track(id: Int) = """{"id":"$id","title":"Track $id"}"""
        val account = music { uri, _, _ ->
            when (uri.path) {
                "/account/status" -> accountJson(true)
                "/users/73/likes/tracks" -> {
                    favoriteRequests++
                    val favorites = ids.joinToString(",") { """{"id":"$it"}""" }
                    """{"result":{"library":{"tracks":[$favorites]}}}"""
                }
                "/tracks" -> {
                    val batch = uri.query.substringAfter("track-ids=").split(',').map(String::toInt)
                    batchSizes += batch.size
                    """{"result":[${batch.joinToString(",", transform = ::track)}]}"""
                }
                "/artists/19/tracks" -> {
                    val page = uri.query.substringAfter("page=").substringBefore('&').toInt()
                    singerPages += page
                    val tracks = when (page) {
                        0 -> (1..50).toList()
                        1 -> (51..61).toList() + 1
                        else -> error("Unexpected artist page")
                    }
                    """{"result":{"tracks":[${tracks.joinToString(",", transform = ::track)}],"pager":{"total":62,"perPage":50}}}"""
                }
                else -> error("Unexpected request")
            }
        }
        account.connect(TOKEN)
        assertEquals(ids.map { it.toString() }, account.allLikedTracks().map { yandexTrackId(it.track.path) })
        assertEquals(1, favoriteRequests)
        assertEquals(listOf(30, 30, 1), batchSizes)
        assertEquals(ids.map { it.toString() }, account.allArtistTracks(19).map { yandexTrackId(it.track.path) })
        assertEquals(listOf(0, 1), singerPages)
    }

    @Test
    fun insertsOnceAtTheCurrentRevisionAndRefreshesTheLibrary() = runBlocking {
        var inserted = false
        var lists = 0
        val api = music { uri, _, form ->
            when (uri.path) {
                "/account/status" -> accountJson(true)
                "/users/73/playlists/list" -> {
                    lists++
                    """{"result":[{"kind":7,"title":"Mix","trackCount":$lists}]}"""
                }
                "/users/73/playlists/7" -> if (inserted) {
                    """{"result":{"tracks":[{"track":{"id":"14:12"}}]}}"""
                } else """{"result":{"kind":7,"revision":3,"trackCount":5}}"""
                "/users/73/playlists/7/change" -> {
                    assertEquals("""kind=7&revision=3&diff=[{"op":"insert","at":5,"tracks":[{"id":14,"album_id":12}]}]""",
                        java.net.URLDecoder.decode(form!!, "UTF-8"))
                    assertTrue(!inserted)
                    inserted = true
                    """{"result":{"tracks":[{"id":14}]}}"""
                }
                else -> error(uri.path)
            }
        }
        api.connect(TOKEN)
        val song = YandexTrack(pixelplayer.desktop.library.Track(TRACK_URL, "Song", "Artist", "Album", 1000), null, emptyList(),
            YandexRelease(12, "Album", YandexCatalog.ALBUM))
        repeat(2) { assertEquals(1L, api.libraryPlaylists(30).single().trackCount) }
        assertTrue(api.addToPlaylist(7, song))
        assertEquals(2L, api.libraryPlaylists(30).single().trackCount)
        assertTrue(!api.addToPlaylist(7, song))
        assertEquals(3L, api.libraryPlaylists(0).single().trackCount)
    }

    private fun music(
        secret: TestSecret = TestSecret(),
        respond: (URI, String?, String?) -> String,
    ) = YandexMusic(Path.of("."), secret, respond)

    private class TestSecret : CredentialStore {
        var token: String? = null
        override fun read(address: String) = token
        override fun write(address: String, token: String) { this.token = token }
        override fun clear() { token = null }
    }

    private fun accountJson(plus: Boolean) =
        """{"result":{"account":{"uid":73,"displayName":"Fixture"},"plus":{"hasPlus":$plus}}}"""

    private companion object {
        const val TOKEN = "fixture-test-token"
        const val TRACK_URL = "https://api.music.yandex.net/tracks/14"
        const val TRACK = """{"id":"14","title":"Song","durationMs":180000,"artists":[{"id":19,"name":"Artist"}],"albums":[{"id":54,"title":"Album","coverUri":"avatars.yandex.net/album/%%"}],"coverUri":"avatars.yandex.net/some/%%"}"""
        const val MANIFEST = """<download-info><host>s50vla.storage.yandex.net</host><path>/track.mp3</path><ts>4B31f8e71a9f6b2A</ts><s>salt</s></download-info>"""
    }
}
