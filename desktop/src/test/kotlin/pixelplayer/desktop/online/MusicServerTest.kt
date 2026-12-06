package pixelplayer.desktop.online

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import javax.imageio.ImageIO
import kotlin.test.Test

class MusicServerTest {
    @Test
    fun jellyfinAuthenticatesPagesAndStreamsWithoutExposingToken() {
        val requests = ConcurrentLinkedQueue<String>()
        withFixture { exchange ->
            val auth = exchange.requestHeaders.getFirst("Authorization").orEmpty()
            val path = exchange.requestURI.path
            requests += path
            when {
                path == "/media/Users/AuthenticateByName" -> {
                    if (exchange.requestMethod != "POST" || !auth.startsWith("MediaBrowser ")) {
                        exchange.respond(403, "")
                    } else {
                        val payload = exchange.requestBody.readBytes().decodeToString()
                        exchange.respond(200, if ("Sample Listener" in payload && "fixture-password" in payload) {
                            """{"AccessToken":"fixture-token","User":{"Id":" listener "}}"""
                        } else "{}")
                    }
                }
                "fixture-token" !in auth -> exchange.respond(401, "")
                path == "/media/Items" && exchange.query()["UserId"] == "listener" -> {
                    val offset = exchange.query().getValue("StartIndex").toInt()
                    val name = if (offset == 0) "Первый" else "Второй"
                    exchange.respond(200, """
                        {"TotalRecordCount":2,"Items":[{"Id":"track-$offset","Name":"$name","Artists":["Artist"],
                        "Album":"Album","AlbumId":"cover-1","Genres":["Rock"],"IndexNumber":3,"ParentIndexNumber":2,
                        "RunTimeTicks":25000000}]}
                    """.trimIndent())
                }
                path == "/media/Audio/track-0/stream" -> {
                    val headers = exchange.requestHeaders.getFirst("Range")
                    if (headers == "bytes=1-2") {
                        exchange.responseHeaders.set("Content-Range", "bytes 1-2/4")
                        exchange.respond(206, "la", "audio/flac")
                    } else exchange.respond(200, "flac", "audio/flac")
                }
                path == "/media/Items/cover-1/Images/Primary" -> exchange.respond(200, "cover", "image/png")
                path == "/media/Items/track-0/Download" -> exchange.respond(200, "flac", "audio/flac")
                else -> exchange.respond(404, "")
            }
        }.use { fixture ->
            MusicServer.connect(ServerKind.JELLYFIN, "${fixture.base}/media/", "Sample Listener", "fixture-password").use { server ->
                val tracks = server.tracks()
                check(tracks.map { it.title } == listOf("Первый", "Второй"))
                val track = tracks.first()
                check(track.durationMs == 2500L && track.number == 3 && track.disc == 2 && track.genre == "Rock")
                check("fixture-token" !in track.streamUrl && "track-0" !in track.streamUrl)
                val media = get(track.streamUrl, "bytes=1-2")
                check(media.statusCode() == 206 && media.body() == "la")
                check(media.headers().firstValue("Content-Range").orElse("") == "bytes 1-2/4")
                check(get(checkNotNull(track.artworkUrl)).body() == "cover")
                val dir = Files.createTempDirectory("pixelplayer-online-test")
                val file = server.download(track, dir)
                try {
                    check(file.fileName.toString().endsWith(".flac"))
                    check(Files.readString(file) == "flac")
                    check(server.download(track, dir) == file)
                    check(requests.count { it.endsWith("/Download") } == 1)
                } finally {
                    Files.deleteIfExists(file)
                    Files.deleteIfExists(dir)
                }
            }
        }
    }

    @Test
    fun subsonicFallsBackToPasswordOnlyWhenServerRejectsTokenAndPreservesEscaping() {
        val login = ConcurrentLinkedQueue<Map<String, String>>()
        withFixture { exchange ->
            val params = exchange.query()
            if (exchange.requestURI.path == "/rest/ping.view") login += params
            val body = when {
                params["u"] != "Alice + Б" || params["p"] != "enc:706173732b3f" ->
                    """{"status":"failed","error":{"code":41,"message":"Token auth unsupported"}}"""
                exchange.requestURI.path == "/rest/ping.view" -> """{"status":"ok"}"""
                exchange.requestURI.path == "/rest/getAlbumList2.view" -> if (params["offset"] == "0") {
                    """{"status":"ok","albumList2":{"album":[{"id":"one + two","coverArt":"art"}]}}"""
                } else """{"status":"ok","albumList2":{}}"""
                exchange.requestURI.path == "/rest/getAlbum.view" -> if (params["id"] == "one + two") {
                    """{"status":"ok","album":{"song":[{"id":"9&id=x","title":"Song","suffix":"mp3","duration":5}]}}"""
                } else """{"status":"failed","error":{"code":70}}"""
                else -> """{"status":"failed","error":{"code":0}}"""
            }
            if (exchange.requestURI.path == "/rest/stream.view" && params["id"] == "9&id=x") {
                exchange.respond(200, "music", "audio/mpeg")
            } else exchange.respond(200, """{"subsonic-response":$body}""")
        }.use { fixture ->
            MusicServer.connect(ServerKind.SUBSONIC, fixture.base, "Alice + Б", "pass+?").use { server ->
                val track = server.tracks().single()
                check(track.id == "9&id=x" && track.durationMs == 5000L)
                check(login.size == 2)
                check(login.first()["t"]?.length == 32 && "p" !in login.first())
                check(get(track.streamUrl).body() == "music")
                check(get(track.streamUrl + "-unknown").statusCode() == 404)
            }
        }
    }

    @Test
    fun lrclibSearchPreservesVersionsAndIndependentLyricsFormats() {
        withFixture { exchange ->
            val params = exchange.query()
            check(exchange.requestURI.path == "/api/search")
            check(exchange.requestHeaders.getFirst("User-Agent").startsWith("ToneShelf/"))
            check(params == mapOf("track_name" to "Song + Б", "artist_name" to "Edited Artist"))
            exchange.respond(200, """
                [{"id":1,"trackName":"Song + Б","artistName":"Edited Artist","albumName":"Album","duration":42.1,
                  "syncedLyrics":"[00:00.00]First line","plainLyrics":"Plain line"},
                 {"id":2,"trackName":"Song + Б","artistName":"Edited Artist","albumName":"Live","duration":49,
                  "plainLyrics":"Different version","syncedLyrics":null}]
            """.trimIndent())
        }.use { fixture ->
            val results = OnlineLyrics.search("  Song + Б ", "Edited Artist", URI.create(fixture.base))
            check(results.map { it.album } == listOf("Album", "Live"))
            check(results[0].durationMs == 42_100L)
            check(results[0].plain == "Plain line" && results[0].synced == "[00:00.00]First line")
            check(results[1].plain == "Different version" && results[1].synced == null)
        }
    }

    @Test
    fun musicBrainzEscapesSearchAndChoosesMatchingReleaseAndDuration() {
        withFixture { exchange ->
            val params = exchange.query()
            check(exchange.requestURI.path == "/ws/2/recording")
            check(params["fmt"] == "json")
            check(params["query"] == "recording:\"Song \\+ Name\" AND artist:\"Performer\"")
            exchange.respond(200, """
                {"recordings":[
                    {"id":"recording-live","title":"Song + Name","length":300000,"score":100},
                    {"id":"recording-album","title":"Song + Name","length":210000,"score":98,
                     "artist-credit":[{"name":"Performer","artist":{"id":"artist-id"}}],
                     "releases":[{"id":"release-collection","title":"Collection"},
                                 {"id":"release-album","title":"Album","date":"2012"}]}
                ]}
            """.trimIndent())
        }.use { fixture ->
            val best = MusicBrainz.lookup("Song + Name", "Performer", "Album", 210_000, URI.create(fixture.base)).first()
            check(best.recordingId == "recording-album" && best.releaseId == "release-album")
            check(best.artistIds == listOf("artist-id") && best.year == 2012 && best.durationMs == 210_000L)
        }
    }

    @Test
    fun musicBrainzHonorsServerCooldownAcrossRepeatedClicks() {
        val requests = ConcurrentLinkedQueue<URI>()
        withFixture { exchange ->
            requests += exchange.requestURI
            exchange.responseHeaders.set("Retry-After", "30")
            exchange.respond(503, "{}")
        }.use { fixture ->
            val client = MusicBrainzClient(URI.create(fixture.base))
            repeat(2) {
                val failure = runCatching { client.lookup("Song", "Artist", "", 0) }.exceptionOrNull()
                check(failure is MusicBrainzUnavailable && failure.retryAt.isAfter(java.time.Instant.now().plusSeconds(25)))
            }
            check(requests.size == 1)
        }
    }

    @Test
    fun deezerUsesExactArtistRestrictsImageHostsAndReusesLocalCache() {
        val requests = ConcurrentLinkedQueue<URI>()
        withFixture { exchange ->
            requests += exchange.requestURI
            check(exchange.requestURI.path == "/search/artist")
            check(exchange.query()["q"] == "Example Artist")
            exchange.respond(200, """
                {"data":[
                    {"name":"Example Artist Cover Band","picture_big":"https://e-cdns-images.dzcdn.net/images/artist/other.jpg"},
                    {"name":"example artist","picture_xl":"https://unexpected.invalid/image.png",
                     "picture_big":"https://e-cdns-images.dzcdn.net/images/artist/correct.jpg"}
                ]}
            """.trimIndent())
        }.use { fixture ->
            val dir = Files.createTempDirectory("pixelplayer-art-test")
            var file: java.nio.file.Path? = null
            try {
                val img = ByteArrayOutputStream()
                ImageIO.write(BufferedImage(5, 5, BufferedImage.TYPE_INT_RGB), "png", img)
                val downloads = mutableListOf<URI>()
                val base = URI.create(fixture.base)
                file = DeezerArtistArt.lookup("Example Artist", dir, base) { uri ->
                    downloads += uri
                    img.toByteArray()
                }
                check(ImageIO.read(checkNotNull(file).toFile()).width == 5)
                check(DeezerArtistArt.lookup("EXAMPLE ARTIST", dir, base) { error("Expected cache") } == file)
                check(requests.size == 1 && downloads.single().path.endsWith("/correct.jpg"))
            } finally {
                file?.let(Files::deleteIfExists)
                Files.deleteIfExists(dir)
            }
        }
    }

    private fun get(url: String, range: String? = null): HttpResponse<String> {
        val request = HttpRequest.newBuilder(URI.create(url))
        range?.let { request.header("Range", it) }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.ofString())
    }

    private fun HttpExchange.query(): Map<String, String> =
        requestURI.rawQuery.orEmpty().split('&').filter { '=' in it }.associate {
            val (key, value) = it.split('=', limit = 2)
            key to URLDecoder.decode(value, Charsets.UTF_8)
        }

    private fun HttpExchange.respond(status: Int, body: String, type: String = "application/json") {
        val bytes = body.encodeToByteArray()
        responseHeaders.set("Content-Type", type)
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    private fun withFixture(handler: (HttpExchange) -> Unit): Fixture {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange -> exchange.use(handler) }
        server.start()
        return Fixture(server)
    }

    private class Fixture(private val server: HttpServer) : AutoCloseable {
        val base = "http://127.0.0.1:${server.address.port}"
        override fun close() = server.stop(0)
    }
}
