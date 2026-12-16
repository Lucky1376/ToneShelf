package pixelplayer.desktop.online

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URI
import java.net.URLDecoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.imageio.ImageIO
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.MusicLibrary
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.DownloadQuality
import pixelplayer.desktop.i18n.tr

class MusicServerTest {
    @Test
    fun serverOnlyCatalogCanGenerateAndRestoreAnAiPlaylistAfterReconnecting() {
        if (!System.getProperty("os.name").startsWith("Windows") &&
            System.getenv("TONESHELF_TEST_SECRET_SERVICE") != "1") return
        val directory = Files.createTempDirectory("toneshelf-server-playlist")
        try {
            withFixture { exchange ->
                val response = when (exchange.requestURI.path) {
                    "/v1/chat/completions" -> {
                        val payload = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
                        check("Server Song" in payload && "Server Artist" in payload)
                        check("127.0.0.1" !in payload && "server-track:" !in payload && "fixture-password" !in payload)
                        val answer = """{"name":"From server","ids":[0]}"""
                        exchange.respond(200, """{"choices":[{"message":{"content":${JsonPrimitive(answer)}}}]}""")
                        return@withFixture
                    }
                    "/rest/getAlbumList2.view" -> if (exchange.query()["offset"] == "0") {
                        """{"status":"ok","albumList2":{"album":[{"id":"album"}]}}"""
                    } else """{"status":"ok","albumList2":{}}"""
                    "/rest/getAlbum.view" -> """{"status":"ok","album":{"song":[
                        {"id":"song","title":"Server Song","artist":"Server Artist","duration":5,"suffix":"mp3"}]}}"""
                    "/rest/getPlaylists.view" -> """{"status":"ok","playlists":{}}"""
                    else -> """{"status":"ok"}"""
                }
                exchange.respond(200, """{"subsonic-response":$response}""")
            }.use { fixture ->
                runBlocking {
                    withContext(Dispatchers.Swing) {
                        PlayerModel(directory).use { model ->
                            withTimeout(10_000) { model.startupReady.first { it } }
                            suspend fun connect(): Track {
                                model.connectServer(ServerKind.SUBSONIC, fixture.base, "fixture-user", "fixture-password")
                                val connected = withTimeout(10_000) {
                                    model.state.first { !it.serverBusy && (it.serverTracks.isNotEmpty() || it.serverSyncError != null) }
                                }
                                check(connected.serverSyncError == null) { connected.serverSyncError.orEmpty() }
                                return connected.serverTracks.single()
                            }
                            val original = connect()
                            check(model.state.value.tracks.isEmpty())
                            model.saveAi(AiSettings(connections = mapOf(
                                AiProvider.OPENAI to AiConnection("${fixture.base}/v1", "fixture-model"),
                            )), "fixture-token")
                            val result = model.generateAiPlaylist(AiProvider.OPENAI, "Use the server song") {}
                            val savedRef = result.tracks.single().path
                            check(savedRef.startsWith("pixelplayer:server-track:"))
                            model.createPlaylist(result.name, listOf(savedRef))
                            val playlist = withTimeout(10_000) { model.state.first { it.playlists.isNotEmpty() } }.playlists.single()
                            check(model.tracksInPlaylist(playlist.id).single() == original)
                            model.disconnectServer()
                            withTimeout(10_000) { model.state.first { it.serverLabel == null && !it.serverBusy } }
                            check(model.tracksInPlaylist(playlist.id).isEmpty())
                            val reconnected = connect()
                            check(reconnected.path != original.path && model.tracksInPlaylist(playlist.id).single() == reconnected)
                            MusicLibrary(directory).use { check(it.playlistTracks(playlist.id).single().path == savedRef) }
                        }
                    }
                }
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun aiTimeoutIncludesReadingTheResponseBody() {
        val release = CountDownLatch(1)
        withFixture { exchange ->
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.write('{'.code)
            exchange.responseBody.flush()
            release.await(5, TimeUnit.SECONDS)
        }.use { fixture ->
            try {
                val client = OpenAiPlaylists(openAiBase(fixture.base), "fixture-token", 1)
                assertFailsWith<HttpTimeoutException> { runBlocking { client.models() } }
            } finally {
                release.countDown()
            }
        }
    }

    @Test
    fun aiPromptSelectionSurvivesSerializationAndPreservesLegacyDraft() {
        val legacy = Json.decodeFromString<AiSettings>("""{"prompt":"FLOW","systemPrompt":"Original draft"}""").normalized()
        check(legacy.promptText == PlaylistPrompt.FLOW.instruction)
        check(legacy.copy(prompt = PlaylistPrompt.CUSTOM).promptText == "Original draft")
        val first = SavedPlaylistPrompt("one", "First", "First prompt")
        val second = SavedPlaylistPrompt("two", "Second", "Edited prompt")
        val settings = legacy.copy(prompt = PlaylistPrompt.CUSTOM, savedPrompts = listOf(first, second),
            customPromptId = second.id, requestTimeoutSeconds = 240)
        val restored = Json.decodeFromString<AiSettings>(Json.encodeToString(settings))
        check(restored == settings && restored.promptText == second.text)
        check(restored.copy(prompt = PlaylistPrompt.DISCOVERY).promptText == PlaylistPrompt.DISCOVERY.instruction)
        check(restored.copy(customPromptId = first.id).promptText == first.text)
    }

    @Test
    fun aiWebSearchUsesResponsesAndDoesNotSendLyricsInEconomyMode() {
        val track = Track("local-private-path", "One", "Artist", album = "Album", genre = "Jazz")
        val body = ConcurrentLinkedQueue<JsonObject>()
        withFixture { exchange ->
            check(exchange.requestURI.path == "/v1/responses")
            val request = Json.parseToJsonElement(exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()) as JsonObject
            body += request
            val answer = """{"name":"Jazz","ids":[0,999]}"""
            exchange.respond(200, """{"output":[
                {"type":"web_search_call","action":{"sources":[{"url":"https://example.test/track"},{"url":"file:///secret"}]}},
                {"type":"message","content":[{"type":"output_text","text":${JsonPrimitive(answer)}}]}]}""")
        }.use { fixture ->
            val client = OpenAiPlaylists(openAiBase(fixture.base), "fixture-token", 15)
            val settings = AiSettings(webSearch = true, maxOutputTokens = 512, prompt = PlaylistPrompt.FLOW,
                systemPrompt = "Prefer originals.")
            val withLyrics = runBlocking {
                client.generate("fixture-model", "Play jazz", listOf(track), {}, settings) {
                    mapOf(track.path to "fixture lyrics")
                }
            }
            val economy = runBlocking {
                client.generate("fixture-model", "Play jazz", listOf(track), {},
                    settings.copy(economy = true, extendedMetadata = false, prompt = PlaylistPrompt.CUSTOM)) {
                    error("Economy mode read lyrics")
                }
            }
            check(withLyrics.tracks == listOf(track) && economy.tracks == listOf(track))
            check(withLyrics.sources == listOf("https://example.test/track"))
            check(body.all { it.longAt("max_output_tokens") == 512L && it["store"] == JsonPrimitive(false) })
            check(body.all { (it.arrayAt("tools").single() as JsonObject).stringAt("type") == "web_search" })
            val presetInstructions = checkNotNull(body.first().stringAt("instructions"))
            val customInstructions = checkNotNull(body.last().stringAt("instructions"))
            check(PlaylistPrompt.FLOW.instruction in presetInstructions && "Prefer originals." !in presetInstructions)
            check(PlaylistPrompt.FLOW.instruction !in customInstructions && "Prefer originals." in customInstructions)
            val rows = body.map { request ->
                val payload = checkNotNull(request.stringAt("input"))
                check(track.path !in payload)
                (Json.parseToJsonElement(payload) as JsonObject).arrayAt("tracks").single() as JsonObject
            }
            check(rows[0].stringAt("lyrics") == "fixture lyrics" && rows[0].stringAt("album") == "Album")
            check("lyrics" !in rows[1] && "album" !in rows[1])
        }
    }

    @Test
    fun openAiShortlistsTheWholeLibraryAndValidatesReturnedIds() {
        val requests = ConcurrentLinkedQueue<List<Int>>()
        val tracks = (0..160).map { Track("private-path-$it", "Song $it", "Artist", genre = "Jazz") }
        withFixture { exchange ->
            check(exchange.requestHeaders.getFirst("Authorization") == "Bearer fixture-token")
            when (exchange.requestURI.path) {
                "/v1/models" -> exchange.respond(200, """{"data":[{"id":"fixture-model"}]}""")
                "/v1/chat/completions" -> {
                    val body = exchange.requestBody.bufferedReader(Charsets.UTF_8).readText()
                    check("private-path" !in body)
                    val request = Json.parseToJsonElement(body) as JsonObject
                    check(request.stringAt("model") == "fixture-model")
                    val user = request.arrayAt("messages").last() as JsonObject
                    val payload = Json.parseToJsonElement(checkNotNull(user.stringAt("content"))) as JsonObject
                    check(payload.stringAt("wish") == "Play jazz")
                    val rows = payload.arrayAt("tracks").map { it as JsonObject }
                    check(rows.all { it.stringAt("genre") == "Jazz" && it.stringAt("artist") == "Artist" })
                    val ids = rows.map { (it.getValue("id") as JsonPrimitive).int }
                    requests += ids
                    val answer = """{"name":"Jazz","ids":[${ids.last()},${ids.last()},10000]}"""
                    exchange.respond(200, """{"choices":[{"message":{"content":${JsonPrimitive(answer)}}}]}""")
                }
                else -> exchange.respond(404, "")
            }
        }.use { fixture ->
            val client = OpenAiPlaylists(openAiBase(fixture.base), "fixture-token", 15)
            check(runBlocking { client.models() } == listOf("fixture-model"))
            val progress = mutableListOf<Int>()
            val result = runBlocking {
                client.generate("fixture-model", "Play jazz", tracks, progress = { progress.add(it) },
                    settings = AiSettings(includeLyrics = false))
            }
            check(result.name == "Jazz" && result.tracks == listOf(tracks.last()))
            check(requests.take(3).flatten() == tracks.indices.toList())
            check(requests.last() == listOf(79, 159, 160))
            check(progress == listOf(1, 2, 3, 4))
        }
    }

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
                check(MusicServer.downloadedFile(track, dir) == null)
                val file = server.download(track, dir)
                try {
                    check(file.fileName.toString().endsWith(".flac"))
                    check(Files.readString(file) == "flac")
                    check(server.download(track, dir) == file)
                    check(requests.count { it.endsWith("/Download") } == 1)
                    check(MusicServer.downloadedFile(track, dir) == file)
                    check(MusicServer.downloadedFile(tracks.last(), dir) == null)
                    Files.delete(file)
                    check(MusicServer.downloadedFile(track, dir) == null)
                    check(server.download(track, dir, DownloadQuality.MP3_128) == file)
                    check(Files.readString(file) == "flac")
                    check(get(track.streamUrl).body() == "flac")
                } finally {
                    Files.deleteIfExists(file)
                    Files.deleteIfExists(dir)
                }
            }
        }
    }

    @Test
    fun subsonicCompressedDownloadsRequireTheRequestedMp3QualityAndPreserveExistingFiles() {
        fun mp3Frames(bitrateMarker: Int, frameSize: Int) = ByteArray(frameSize * 6).apply {
            for (offset in indices step frameSize) {
                this[offset] = 0xff.toByte()
                this[offset + 1] = 0xfb.toByte()
                this[offset + 2] = bitrateMarker.toByte()
            }
        }
        val mp3 = mp3Frames(0x90, 417)
        val highBitrate = mp3Frames(0xb0, 626)
        val requests = ConcurrentLinkedQueue<Map<String, String>>()
        withFixture { exchange ->
            val params = exchange.query()
            val payload = when (exchange.requestURI.path) {
                "/rest/ping.view" -> """{"status":"ok"}"""
                "/rest/getAlbumList2.view" -> if (params["offset"] == "0") {
                    """{"status":"ok","albumList2":{"album":[{"id":"album"}]}}"""
                } else """{"status":"ok","albumList2":{}}"""
                "/rest/getAlbum.view" -> """{"status":"ok","album":{"song":[
                    {"id":"transcoded","suffix":"flac"},{"id":"raw","suffix":"flac"},
                    {"id":"invalid","suffix":"flac"},{"id":"too-high","suffix":"flac"},
                    {"id":"unchanged-mp3","suffix":"mp3"},{"id":"cached-transcode","suffix":"mp3"}
                ]}}"""
                "/rest/getSong.view" -> {
                    val size = if (params["id"] == "cached-transcode") highBitrate.size else mp3.size
                    """{"status":"ok","song":{"size":$size}}"""
                }
                "/rest/download.view" -> {
                    requests.add(params)
                    when {
                        params["format"] == "raw" || params["id"] == "raw" -> exchange.respond(200, "fLaC", "audio/flac")
                        params["id"] == "invalid" -> exchange.respond(200, "fLaC", "audio/mpeg")
                        else -> {
                            val bytes = if (params["id"] == "too-high") highBitrate else mp3
                            exchange.responseHeaders.set("Content-Type", "audio/mpeg")
                            exchange.responseHeaders.set("Accept-Ranges", "bytes")
                            exchange.sendResponseHeaders(200, bytes.size.toLong())
                            exchange.responseBody.use { it.write(bytes) }
                        }
                    }
                    return@withFixture
                }
                else -> error("Unexpected API request")
            }
            exchange.respond(200, """{"subsonic-response":$payload}""")
        }.use { fixture ->
            val dir = Files.createTempDirectory("toneshelf-download-quality")
            try {
                MusicServer.connect(ServerKind.SUBSONIC, fixture.base, "user", "fixture-password").use { server ->
                    val tracks = server.tracks().associateBy(RemoteTrack::id)
                    val original = server.download(tracks.getValue("raw"), dir)
                    check(original.fileName.toString().endsWith(".flac"))
                    check(requests.single()["format"] == "raw")
                    check(server.download(tracks.getValue("raw"), dir, DownloadQuality.MP3_128) == original)
                    check(requests.size == 1)

                    for (id in listOf("transcoded", "cached-transcode")) {
                        val file = server.download(tracks.getValue(id), dir, DownloadQuality.MP3_128)
                        check(file.fileName.toString().endsWith(".mp3"))
                        check(Files.readAllBytes(file).contentEquals(mp3))
                    }
                    check(requests.drop(1).all { it["format"] == "mp3" && it["bitrate"] == "128" })

                    Files.delete(original)
                    for (id in listOf("raw", "invalid", "too-high", "unchanged-mp3")) {
                        val track = tracks.getValue(id)
                        assertFailsWith<IOException> { server.download(track, dir, DownloadQuality.MP3_128) }
                        check(MusicServer.downloadedFile(track, dir) == null)
                    }
                    check(Files.list(dir).use { paths -> paths.count() } == 2L)
                }
            } finally {
                dir.toFile().deleteRecursively()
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
    fun navidromeCatalogReadsPagedSongsWithoutRequestingAlbumDetails() {
        val offsets = mutableListOf<String>()
        val secondPage = AtomicReference(""","searchResult3":{"song":[{"id":"b","title":"B","suffix":"flac"}]}""")
        withFixture { exchange ->
            val payload = when (exchange.requestURI.path) {
                "/rest/ping.view" -> ""","type":"navidrome""""
                "/rest/search3.view" -> {
                    val args = exchange.query()
                    check(args["query"] == "" && args["albumCount"] == "0" && args["artistCount"] == "0")
                    val offset = args.getValue("songOffset")
                    offsets += offset
                    when (offset) {
                        "0" -> ""","searchResult3":{"song":[{"id":"a","title":"A","album":"Album"}]}"""
                        "1" -> secondPage.get()
                        else -> ""","searchResult3":{}"""
                    }
                }
                else -> error("Unexpected catalog endpoint")
            }
            exchange.respond(200, """{"subsonic-response":{"status":"ok"$payload}}""")
        }.use { fixture ->
            MusicServer.connect(ServerKind.SUBSONIC, fixture.base, "user", "fixture").use { server ->
                val tracks = server.tracks()
                check(tracks.map { it.id } == listOf("a", "b"))
                check(tracks.first().album == "Album" && tracks.last().format == "flac")
                check(offsets == listOf("0", "1", "2"))
                for (malformed in listOf(
                    "",
                    ""","searchResult3":{"song":{}}""",
                    ""","searchResult3":{"song":[{"id":"b"},{}]}""",
                    ""","searchResult3":{"song":[{"id":"a"}]}""",
                )) {
                    secondPage.set(malformed)
                    assertFailsWith<IOException> { server.tracks() }
                }
            }
        }
    }

    @Test
    fun subsonicCatalogLoadsAlbumDetailsConcurrentlyAndRestoresWithoutRequests() {
        val directory = Files.createTempDirectory("toneshelf-server-catalog-")
        val firstBatch = CountDownLatch(6)
        val requests = AtomicInteger()
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val ids = (1..7).map(Int::toString)
        try {
            Executors.newVirtualThreadPerTaskExecutor().use { executor ->
                withFixture(executor) { exchange ->
                    requests.incrementAndGet()
                    val query = exchange.query()
                    val data = when (exchange.requestURI.path) {
                        "/rest/ping.view" -> ""
                        "/rest/getPlaylists.view" -> ""","playlists":{}"""
                        "/rest/getAlbumList2.view" -> if (query["offset"] == "0") {
                            val albums = ids.joinToString { """{"id":"$it"}""" }
                            ""","albumList2":{"album":[$albums]}"""
                        } else ""","albumList2":{}"""
                        "/rest/getAlbum.view" -> {
                            peak.accumulateAndGet(active.incrementAndGet(), ::maxOf)
                            firstBatch.countDown()
                            try {
                                check(firstBatch.await(4, TimeUnit.SECONDS))
                                val id = query.getValue("id")
                                ""","album":{"song":[{"id":"track-$id","title":"Track $id"}]}"""
                            } finally {
                                active.decrementAndGet()
                            }
                        }
                        else -> error("Unexpected API request")
                    }
                    exchange.respond(200, """{"subsonic-response":{"status":"ok"$data}}""")
                }.use { fixture ->
                    val store = ServerCatalogStore(directory.resolve("server-catalog.json"))
                    val catalog = MusicServer.connect(ServerKind.SUBSONIC, fixture.base, "example-user", "example-password").use {
                        val catalog = it.catalog()
                        check(catalog.tracks.map(ServerTrackMetadata::id) == ids.map { id -> "track-$id" })
                        check(peak.get() == 6)
                        store.write(catalog)
                        catalog
                    }
                    val count = requests.get()
                    MusicServer.prepareSubsonic(fixture.base, "example-user", "example-password").use { session ->
                        val cached = checkNotNull(store.read(session.downloadNamespace))
                        check(cached == catalog)
                        check(session.tracks(cached).map(RemoteTrack::title) == ids.map { "Track $it" })
                        check(requests.get() == count)
                    }
                    check(store.read("other-profile") == null)
                    val persisted = Files.readString(directory.resolve("server-catalog.json"))
                    check(listOf("example-user", "example-password", fixture.base, "streamUrl").none { it in persisted })
                }
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun subsonicReportsMalformedAlbumAndPlaylistPayloadsAsRefreshErrors() {
        val altered = AtomicReference<Pair<String, String>?>()
        subsonicPlaylistFixture(beforeRequest = { exchange ->
            val override = altered.get()?.takeIf { it.first == exchange.requestURI.path }
            if (override == null) false else {
                exchange.respond(200, """{"subsonic-response":{"status":"ok"${override.second}}}""")
                true
            }
        }).use { fixture ->
            MusicServer.connect(ServerKind.SUBSONIC, fixture.base, "user", "fixture-navidrome-password").use { server ->
                val catalog = server.catalog()
                check(catalog.tracks.size == 2 && catalog.playlists.last().trackIds.isEmpty())
                for (malformed in listOf(
                    "/rest/getAlbumList2.view" to ""","albumList2":{"album":[{"id":"album"}]}""",
                    "/rest/getAlbum.view" to ""","album":{"songCount":2}""",
                    "/rest/getAlbum.view" to ""","album":{"song":[{"id":"a"},{}]}""",
                    "/rest/getPlaylists.view" to ""","playlists":{"playlist":{}}""",
                    "/rest/getPlaylist.view" to ""","playlist":{"entry":[{"id":"a"},null]}""",
                )) {
                    altered.set(malformed)
                    assertFailsWith<IOException> { server.catalog() }
                }
                altered.set(null)
                check(server.catalog() == catalog)
            }
        }
    }

    @Test
    fun subsonicPlaylistsLoadWithCatalogAndRestoreAfterRestart() {
        val directory = Files.createTempDirectory("toneshelf-subsonic-")
        val unavailable = AtomicBoolean()
        try {
            subsonicPlaylistFixture(beforeRequest = { exchange ->
                unavailable.get().also { if (it) exchange.respond(503, "Offline") }
            }).use { fixture ->
                runBlocking {
                    withContext(Dispatchers.Swing) {
                        val remembered = PlayerModel(directory).use { model ->
                            withTimeout(10_000) { model.startupReady.first { it } }
                            model.connectServer(ServerKind.SUBSONIC, fixture.base, "user", "fixture-navidrome-password")
                            val state = withTimeout(10_000) {
                                model.state.first { it.serverLabel != null && !it.serverBusy }
                            }
                            check(state.playlists.isEmpty())
                            val (mix, empty) = state.serverPlaylists
                            check(state.serverPlaylists.size == 2 && mix.id == "mix + one")
                            check(mix.tracks.map(Track::title) == listOf("B", "A", "B"))
                            check(empty.id == "empty" && empty.tracks.isEmpty())
                            state.navidromeRemembered
                        }
                        if (System.getProperty("os.name").startsWith("Windows") ||
                            System.getenv("TONESHELF_TEST_SECRET_SERVICE") == "1") {
                            check(remembered) { "Test requires an unlocked credential store" }
                        }
                        if (remembered) {
                            check("fixture-navidrome-password" !in Files.readString(directory.resolve("preferences.json")))
                            unavailable.set(true)
                            PlayerModel(directory).use { model ->
                                val state = withTimeout(10_000) {
                                    model.state.first { it.serverSyncError != null && !it.serverBusy }
                                }
                                check(state.serverPlaylists.first().tracks.map(Track::title) == listOf("B", "A", "B"))
                                unavailable.set(false)
                                model.retryServerSync()
                                val recovered = withTimeout(10_000) {
                                    model.state.first { it.serverSyncError == null && !it.serverBusy }
                                }
                                check(recovered.serverTracks == state.serverTracks)
                                model.disconnectServer()
                                val disconnected = withTimeout(10_000) {
                                    model.state.first { !it.navidromeRemembered && !it.serverBusy }
                                }
                                check(disconnected.serverPlaylists.isEmpty())
                            }
                            PlayerModel(directory).use { model ->
                                withTimeout(10_000) { model.startupReady.first { it } }
                                val state = model.state.value
                                check(!state.navidromeRemembered && state.serverLabel == null)
                            }
                        }
                    }
                }
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun subsonicPlaylistDownloadsInOrderAndRetriesOnlyMissingTracks() {
        val requests = ConcurrentLinkedQueue<String>()
        val wav = ByteArrayOutputStream().also { out ->
            val format = AudioFormat(8000f, 16, 1, true, false)
            AudioInputStream(ByteArrayInputStream(ByteArray(16000)), format, 8000).use { audio ->
                AudioSystem.write(audio, AudioFileFormat.Type.WAVE, out)
            }
        }.toByteArray()
        val directory = Files.createTempDirectory("toneshelf-playlist-download-").toRealPath()
        val firstFolder = Files.createDirectory(directory.resolve("first"))
        val nextFolder = Files.createDirectory(directory.resolve("next"))
        val disconnectedFolder = Files.createDirectory(directory.resolve("disconnected"))
        val unrelated = Files.writeString(firstFolder.resolve("keep.txt"), "keep")
        try {
            subsonicPlaylistFixture { exchange ->
                requests += exchange.query().getValue("id")
                if (requests.size == 1) {
                    exchange.respond(404, "Not found")
                } else {
                    exchange.responseHeaders.set("Content-Type", "audio/wav")
                    exchange.sendResponseHeaders(200, wav.size.toLong())
                    exchange.responseBody.use { it.write(wav) }
                }
            }.use { fixture ->
                runBlocking {
                    withContext(Dispatchers.Swing) {
                        PlayerModel(directory).use { model ->
                            withTimeout(10_000) { model.startupReady.first { it } }
                            model.connectServer(ServerKind.SUBSONIC, fixture.base, "user", "fixture-navidrome-password")
                            val connected = withTimeout(10_000) {
                                model.state.first { it.serverPlaylists.isNotEmpty() && !it.serverBusy }
                            }
                            val id = connected.serverPlaylists.first().id
                            model.dismissError()
                            model.downloadServerPlaylist(id)
                            withTimeout(10_000) {
                                model.state.first { it.error != null }
                            }
                            check(requests.isEmpty() && model.state.value.offlineTransfers.isEmpty())
                            model.dismissError()
                            model.downloadServerCatalog()
                            withTimeout(10_000) { model.state.first { it.error != null } }
                            check(requests.isEmpty() && model.state.value.offlineTransfers.isEmpty())
                            model.dismissError()
                            model.setServerDownloadFolder(firstFolder)
                            val firstRoot = Path.of(withTimeout(10_000) {
                                model.state.first { it.offlineFolder != null }
                            }.offlineFolder!!)
                            check(firstRoot == firstFolder.resolve("ToneShelf-Offline"))
                            Files.write(firstRoot.resolve("${"0".repeat(64)}.wav"), wav)
                            model.downloadServerPlaylist(id)
                            val queued = withTimeout(10_000) {
                                model.state.first { it.offlineTransfers.isNotEmpty() && it.offlineFiles.isEmpty() }
                            }
                            check(queued.offlinePlaylists.single().tracks.isEmpty())
                            withTimeout(10_000) {
                                model.state.first { !it.serverBusy && it.offlineFiles.size == 1 && it.error != null }
                            }
                            check(requests.toList() == listOf("b", "a"))
                            model.dismissError()
                            model.setServerDownloadFolder(disconnectedFolder)
                            val disconnectedRoot = Path.of(withTimeout(10_000) {
                                model.state.first { it.offlineFolder != firstRoot.toString() }
                            }.offlineFolder!!)
                            check(disconnectedRoot.parent == disconnectedFolder)
                            model.setServerDownloadFolder(nextFolder)
                            val nextRoot = Path.of(withTimeout(10_000) {
                                model.state.first { it.offlineFolder != disconnectedRoot.toString() }
                            }.offlineFolder!!)
                            check(nextRoot.parent == nextFolder)
                            Files.delete(disconnectedRoot)
                            model.downloadServerCatalog()
                            val complete = withTimeout(10_000) {
                                model.state.first { !it.serverBusy && it.offlineFiles.size == 2 && it.offlineTransfers.isEmpty() }
                            }
                            check(complete.error == null && complete.offlineTransfers.isEmpty()) {
                                "Unexpected download error: ${complete.error}"
                            }
                            check(complete.offlineCatalogDownload == null)
                            check(requests.toList() == listOf("b", "a", "b"))
                            val folders = complete.offlineFiles.map { Path.of(it.track.path).parent.parent }.toSet()
                            check(folders == setOf(firstFolder, nextFolder))
                            val playlist = complete.offlinePlaylists.single()
                            check(playlist.tracks.size == 3 && playlist.tracks.first() == playlist.tracks.last())
                            check(connected.serverTracks.all { it.path in complete.downloadedPaths })
                            model.disconnectServer()
                            withTimeout(10_000) { model.state.first { it.serverLabel == null && !it.serverBusy } }
                        }
                        PlayerModel(directory).use { offline ->
                            withTimeout(10_000) { offline.startupReady.first { it } }
                            val state = offline.state.value
                            check(state.serverLabel == null && state.offlineFiles.size == 2)
                            check(state.offlinePlaylists.single().tracks.size == 3)
                            check(Path.of(state.offlineFolder!!).parent == nextFolder)
                            offline.clearOfflineDownloads()
                            val cleared = withTimeout(10_000) {
                                offline.state.first { it.offlineFiles.size == 1 }
                            }
                            check(cleared.error == null)
                            check(Path.of(cleared.offlineFiles.single().track.path).parent.parent == firstFolder)
                            check(cleared.offlinePlaylists.single().tracks.isNotEmpty())
                            offline.setServerDownloadFolder(firstFolder)
                            withTimeout(10_000) {
                                offline.state.first { it.offlineFolder == firstFolder.resolve("ToneShelf-Offline").toString() }
                            }
                            offline.clearOfflineDownloads()
                            val empty = withTimeout(10_000) { offline.state.first { it.offlineFiles.isEmpty() } }
                            check(empty.offlinePlaylists.isEmpty() && empty.offlineTransfers.isEmpty())
                            check(Files.readString(unrelated) == "keep")
                            check(Files.list(firstFolder).use { folders ->
                                folders.filter(Files::isDirectory).anyMatch { Files.isRegularFile(it.resolve("${"0".repeat(64)}.wav")) }
                            })
                        }
                        PlayerModel(directory).use { offline ->
                            withTimeout(10_000) { offline.startupReady.first { it } }
                            check(offline.state.value.offlinePlaylists.isEmpty())
                            offline.connectServer(ServerKind.SUBSONIC, fixture.base, "user", "fixture-navidrome-password")
                            withTimeout(10_000) { offline.state.first { it.serverPlaylists.isNotEmpty() && !it.serverBusy } }
                            offline.downloadServerCatalog()
                            val bulkQueued = withTimeout(10_000) { offline.state.first { it.offlineCatalogDownload != null } }
                            check(bulkQueued.offlinePlaylists.isEmpty())
                            withTimeout(10_000) {
                                offline.state.first { it.offlineCatalogDownload == null && it.offlinePlaylists.singleOrNull()?.tracks?.size == 3 }
                            }
                        }
                    }
                }
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun selectedServerPlaylistAutomaticallyDownloadsNewTracksAfterRefresh() {
        val requests = ConcurrentLinkedQueue<String>()
        val expanded = AtomicBoolean(false)
        val wav = ByteArrayOutputStream().also { out ->
            val format = AudioFormat(8000f, 16, 1, true, false)
            AudioInputStream(ByteArrayInputStream(ByteArray(16000)), format, 8000).use { audio ->
                AudioSystem.write(audio, AudioFileFormat.Type.WAVE, out)
            }
        }.toByteArray()
        val directory = Files.createTempDirectory("toneshelf-auto-playlist-")
        try {
            subsonicPlaylistFixture(
                beforeRequest = { exchange ->
                    if (exchange.requestURI.path != "/rest/getPlaylist.view" || exchange.query()["id"] != "mix + one") {
                        false
                    } else {
                        val tracks = if (expanded.get()) """{"id":"a"},{"id":"b"}""" else """{"id":"a"}"""
                        exchange.respond(200, """{"subsonic-response":{"status":"ok","playlist":{"name":"Mix","entry":[$tracks]}}}""")
                        true
                    }
                },
                download = { exchange ->
                    requests += exchange.query().getValue("id")
                    exchange.responseHeaders.set("Content-Type", "audio/wav")
                    exchange.sendResponseHeaders(200, wav.size.toLong())
                    exchange.responseBody.use { it.write(wav) }
                },
            ).use { fixture ->
                runBlocking {
                    withContext(Dispatchers.Swing) {
                        PlayerModel(directory).use { model ->
                            withTimeout(10_000) { model.startupReady.first { it } }
                            model.setServerDownloadFolder(directory)
                            withTimeout(10_000) { model.state.first { it.offlineFolder != null } }
                            model.connectServer(ServerKind.SUBSONIC, fixture.base, "user", "fixture-navidrome-password")
                            val connected = withTimeout(10_000) {
                                model.state.first { it.serverPlaylists.isNotEmpty() && !it.serverBusy }
                            }
                            val mix = connected.serverPlaylists.first { it.name == "Mix" }
                            model.setAutoDownloadPlaylist(mix.offlineId, true)
                            withTimeout(10_000) {
                                model.state.first { it.offlineFiles.size == 1 && it.offlineTransfers.isEmpty() }
                            }
                            check(requests.toList() == listOf("a"))
                            expanded.set(true)
                            model.syncServer()
                            val synced = withTimeout(10_000) {
                                model.state.first { it.offlineFiles.size == 2 && it.offlineTransfers.isEmpty() }
                            }
                            check(synced.offlinePlaylists.single().total == 2)
                            check(requests.toList() == listOf("a", "b"))
                            model.setAutoDownloadPlaylist(mix.offlineId, false)
                            withTimeout(10_000) { model.state.first { it.autoDownloadPlaylists.isEmpty() } }
                            check(model.state.value.offlineFiles.size == 2)
                        }
                    }
                }
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun cancelingBulkDownloadKeepsCompletedPlaylistsAndSeparatelyQueuedTracks() {
        val allowSlowResponse = CountDownLatch(1)
        val wav = ByteArrayOutputStream().also { out ->
            val format = AudioFormat(8000f, 16, 1, true, false)
            AudioInputStream(ByteArrayInputStream(ByteArray(16000)), format, 8000).use { audio ->
                AudioSystem.write(audio, AudioFileFormat.Type.WAVE, out)
            }
        }.toByteArray()
        val directory = Files.createTempDirectory("toneshelf-bulk-cancel-")
        try {
            subsonicPlaylistFixture(
                beforeRequest = { exchange ->
                    val payload = when (exchange.requestURI.path) {
                        "/rest/getAlbum.view" -> ""","album":{"song":[{"id":"a","title":"A"},{"id":"b","title":"B"},{"id":"c","title":"C"}]}"""
                        "/rest/getPlaylists.view" -> ""","playlists":{"playlist":[{"id":"solo"},{"id":"others"}]}"""
                        "/rest/getPlaylist.view" -> if (exchange.query()["id"] == "solo") {
                            ""","playlist":{"name":"Solo","entry":[{"id":"a"},{"id":"a"}]}"""
                        } else {
                            ""","playlist":{"name":"Others","entry":[{"id":"b"},{"id":"c"}]}"""
                        }
                        else -> null
                    }
                    if (payload == null) false else {
                        exchange.respond(200, """{"subsonic-response":{"status":"ok"$payload}}""")
                        true
                    }
                },
                download = { exchange ->
                    exchange.responseHeaders.set("Content-Type", "audio/wav")
                    exchange.sendResponseHeaders(200, wav.size.toLong())
                    exchange.responseBody.use { stream ->
                        if (exchange.query()["id"] == "b") {
                            stream.write(wav, 0, wav.size / 2)
                            stream.flush()
                            allowSlowResponse.await(12, TimeUnit.SECONDS)
                        } else stream.write(wav)
                    }
                },
            ).use { fixture ->
                runBlocking {
                    withContext(Dispatchers.Swing) {
                        PlayerModel(directory).use { model ->
                            withTimeout(10_000) { model.startupReady.first { it } }
                            model.setServerDownloadFolder(directory)
                            withTimeout(10_000) { model.state.first { it.offlineFolder != null } }
                            model.connectServer(ServerKind.SUBSONIC, fixture.base, "user", "fixture-navidrome-password")
                            val connected = withTimeout(10_000) {
                                model.state.first { it.serverPlaylists.size == 2 && !it.serverBusy }
                            }
                            model.downloadServerCatalog()
                            val progress = withTimeout(10_000) {
                                model.state.first { it.offlineTransfers.any { job -> job.title == "B" && job.received > 0 } }
                            }
                            check(progress.offlineCatalogDownload?.ready == 1)
                            check(progress.offlinePlaylists.single().let { it.name == "Solo" && it.tracks.size == 2 })
                            model.download(connected.serverTracks.single { it.title == "C" })
                            val store = OfflineDownloadsStore(directory.resolve("offline-downloads.json"))
                            withTimeout(5_000) {
                                while (store.read().queue.none { it.title == "C" && it.catalogOnly == false }) delay(10)
                            }
                            model.cancelServerCatalogDownload()
                            val cancelNotice = tr("Массовая загрузка отменена. Скачанные треки сохранены.")
                            withTimeout(10_000) {
                                model.state.first { it.offlineCatalogDownload == null && it.notice == cancelNotice }
                            }
                            allowSlowResponse.countDown()
                            val canceled = withTimeout(10_000) {
                                model.state.first {
                                    it.offlineCatalogDownload == null && it.offlineTransfers.isEmpty() && it.offlineFiles.size == 2
                                }
                            }
                            check(canceled.offlinePlaylists.single().name == "Solo")
                            check(canceled.error == null) { "Canceling a transfer showed an error: ${canceled.error}" }
                            check(canceled.offlineFiles.all { it.track.path in canceled.downloadedPaths })
                            check(connected.serverTracks.single { it.title == "B" }.path !in canceled.downloadedPaths)
                            model.disconnectServer()
                            withTimeout(10_000) { model.state.first { it.serverLabel == null && !it.serverBusy } }
                        }
                        PlayerModel(directory).use { restored ->
                            withTimeout(10_000) { restored.startupReady.first { it } }
                            check(restored.state.value.offlinePlaylists.single().tracks.size == 2)
                        }
                    }
                }
            }
        } finally {
            allowSlowResponse.countDown()
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun downloadRejectsUnsupportedAudioAndCanRetryUnavailableServer() {
        val transient = AtomicBoolean(true)
        subsonicPlaylistFixture(beforeRequest = { exchange ->
            if (exchange.requestURI.path == "/rest/getAlbum.view") {
                exchange.respond(200, """{"subsonic-response":{"status":"ok","album":{"song":[
                    {"id":"a","suffix":"webm"},{"id":"b","suffix":"wav"}]}}}""")
                true
            } else false
        }) { exchange ->
            when {
                exchange.query()["id"] == "a" -> exchange.respond(200, "audio", "audio/webm")
                transient.getAndSet(false) -> exchange.respond(503, "Offline")
                else -> exchange.respond(200, "audio", "audio/wav")
            }
        }.use { fixture ->
            val directory = Files.createTempDirectory("toneshelf-transient-download")
            try {
                MusicServer.connect(ServerKind.SUBSONIC, fixture.base, "user", "fixture-navidrome-password").use { server ->
                    val tracks = server.tracks().associateBy(RemoteTrack::id)
                    assertFailsWith<IOException> { server.download(tracks.getValue("a"), directory) }
                    assertFailsWith<MusicServerUnavailable> { server.download(tracks.getValue("b"), directory) }
                    check(Files.list(directory).use { it.count() } == 0L)
                    check(Files.readString(server.download(tracks.getValue("b"), directory)) == "audio")
                }
            } finally {
                directory.toFile().deleteRecursively()
            }
        }
    }

    @Test
    fun serverJsonTimesOutWhenHeadersArriveButTheBodyStalls() {
        val release = CountDownLatch(1)
        withFixture { exchange ->
            exchange.sendResponseHeaders(200, 8)
            exchange.responseBody.write("{".encodeToByteArray())
            exchange.responseBody.flush()
            release.await(5, TimeUnit.SECONDS)
        }.use { fixture ->
            try {
                val failure = assertFailsWith<MusicServerUnavailable> {
                    json(Endpoint(URI.create(fixture.base)), timeout = java.time.Duration.ofSeconds(1), timedBody = true)
                }
                check(failure.message == tr("Сервер не ответил вовремя"))
            } finally {
                release.countDown()
            }
        }
    }

    @Test
    fun downloadChecksCloseDelimitedOriginalAgainstServerSize() {
        val directory = Files.createTempDirectory("toneshelf-close-delimited-download")
        try {
            ServerSocket().use { fixture ->
                fixture.bind(InetSocketAddress("127.0.0.1", 0))
                fixture.soTimeout = 5_000
                Executors.newSingleThreadExecutor().use { worker ->
                    val served = worker.submit {
                        repeat(4) { request ->
                            fixture.accept().use { socket ->
                                socket.soTimeout = 5_000
                                val input = socket.getInputStream().bufferedReader()
                                val path = input.readLine().split(' ')[1].substringBefore('?')
                                val headers = generateSequence(input::readLine).takeWhile(String::isNotEmpty).toList()
                                val length = headers.firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                                    ?.substringAfter(':')?.trim()?.toInt() ?: 0
                                repeat(length) { check(input.read() >= 0) }
                                val (type, body) = when (path) {
                                    "/Users/AuthenticateByName" -> "application/json" to """{"AccessToken":"token","User":{"Id":"listener"}}"""
                                    "/Items" -> "application/json" to """{"TotalRecordCount":1,"Items":[{
                                        "Id":"track","MediaSources":[{"Container":"flac","Size":4}]
                                    }]}"""
                                    else -> "audio/flac" to if (request == 2) "fl" else "flac"
                                }
                                socket.getOutputStream().write(
                                    "HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Type: $type\r\n\r\n$body".encodeToByteArray(),
                                )
                            }
                        }
                    }
                    try {
                        val base = "http://127.0.0.1:${fixture.localPort}"
                        MusicServer.connect(ServerKind.JELLYFIN, base, "listener", "fixture-password").use { server ->
                            val track = server.tracks().single()
                            assertFailsWith<IOException> { server.download(track, directory) }
                            check(Files.list(directory).use { it.count() } == 0L)
                            check(Files.readString(server.download(track, directory)) == "flac")
                        }
                        served.get(5, TimeUnit.SECONDS)
                    } finally {
                        fixture.close()
                    }
                }
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun jellyfinRejectsIncompleteCatalogAndReportsExpiredAuthentication() {
        val catalogStatus = AtomicInteger(200)
        val catalogPage = AtomicReference("""{"TotalRecordCount":1,"Items":[{"Id":"track"}]}""")
        withFixture { exchange ->
            when (exchange.requestURI.path) {
                "/Users/AuthenticateByName" -> exchange.respond(200, """{"AccessToken":"token","User":{"Id":"listener"}}""")
                "/Items" -> exchange.respond(catalogStatus.get(), catalogPage.get())
                else -> exchange.respond(404, "")
            }
        }.use { fixture ->
            MusicServer.connect(ServerKind.JELLYFIN, fixture.base, "listener", "fixture-password").use { server ->
                check(server.tracks().map(RemoteTrack::id) == listOf("track"))
                for (page in listOf(
                    """{"TotalRecordCount":1,"Items":[]}""",
                    """{"Items":{}}""",
                    """{"TotalRecordCount":2,"Items":[{"Id":"track"}]}""",
                )) {
                    catalogPage.set(page)
                    assertFailsWith<IOException> { server.tracks() }
                }
                catalogStatus.set(401)
                assertFailsWith<MusicServerAuthenticationExpired> { server.tracks() }
            }
        }
    }

    @Test
    fun removingBulkDownloadedPlaylistReclaimsItsFilesAndDisablesSubscription() {
        val directory = Files.createTempDirectory("toneshelf-offline-removal").toRealPath()
        val wav = ByteArrayOutputStream().also { out ->
            val format = AudioFormat(8000f, 16, 1, true, false)
            AudioInputStream(ByteArrayInputStream(ByteArray(16000)), format, 8000).use { audio ->
                AudioSystem.write(audio, AudioFileFormat.Type.WAVE, out)
            }
        }.toByteArray()
        val requests = AtomicInteger()
        try {
            subsonicPlaylistFixture { exchange ->
                requests.incrementAndGet()
                exchange.responseHeaders.set("Content-Type", "audio/wav")
                exchange.sendResponseHeaders(200, wav.size.toLong())
                exchange.responseBody.use { it.write(wav) }
            }.use { fixture ->
                runBlocking {
                    withContext(Dispatchers.Swing) {
                        PlayerModel(directory).use { model ->
                            withTimeout(10_000) { model.startupReady.first { it } }
                            model.setServerDownloadFolder(directory)
                            val root = Path.of(withTimeout(10_000) {
                                model.state.first { it.offlineFolder != null }
                            }.offlineFolder!!)
                            model.connectServer(ServerKind.SUBSONIC, fixture.base, "user", "fixture-navidrome-password")
                            val connected = withTimeout(10_000) {
                                model.state.first { it.serverPlaylists.isNotEmpty() && !it.serverBusy }
                            }
                            val id = connected.serverPlaylists.first().offlineId
                            val playlistKeys = connected.serverPlaylists.first().downloadKeys.toSet()
                            model.downloadServerCatalog()
                            val finished = withTimeout(10_000) {
                                model.state.first { it.offlinePlaylists.singleOrNull()?.tracks?.size == 3 && it.offlineTransfers.isEmpty() }
                            }
                            check(finished.offlineFiles.map { it.track.title }.toSet() == setOf("A", "B"))
                            val original = finished.offlineFiles.map { Path.of(it.track.path) }
                            model.setAutoDownloadPlaylist(id, true)
                            withTimeout(10_000) { model.state.first { id in it.autoDownloadPlaylists } }
                            val next = Files.createDirectory(directory.resolve("next"))
                            model.setServerDownloadFolder(next)
                            withTimeout(10_000) { model.state.first { it.offlineFolder == next.resolve("ToneShelf-Offline").toString() } }
                            val moved = Files.move(root, directory.resolve("unmounted"))
                            model.dismissError()
                            model.removeOfflinePlaylist(id, playlistKeys)
                            withTimeout(10_000) { model.state.first { it.error != null } }
                            val store = OfflineDownloadsStore(directory.resolve("offline-downloads.json"))
                            check(store.read().playlists.any { it.id == id })
                            check(original.all { Files.isRegularFile(moved.resolve(it.fileName)) })
                            Files.move(moved, root)
                            model.dismissError()
                            model.removeOfflinePlaylist(id, playlistKeys)
                            withTimeout(10_000) {
                                model.state.first { it.offlineFiles.isEmpty() && id !in it.autoDownloadPlaylists }
                            }
                            check(original.none { Files.exists(it) } && requests.get() == 2)
                            check(store.read().playlists.none { it.id == id })
                        }
                    }
                }
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun removingPlaylistFilesAfterItsDownloadEntryWasRemovedDeletesSharedFilesWithinItsScope() {
        val directory = Files.createTempDirectory("toneshelf-legacy-offline-removal").toRealPath()
        val wav = ByteArrayOutputStream().also { out ->
            val format = AudioFormat(8000f, 16, 1, true, false)
            AudioInputStream(ByteArrayInputStream(ByteArray(16000)), format, 8000).use { audio ->
                AudioSystem.write(audio, AudioFileFormat.Type.WAVE, out)
            }
        }.toByteArray()
        try {
            subsonicPlaylistFixture(beforeRequest = { exchange ->
                val response = when (exchange.requestURI.path) {
                    "/rest/getAlbum.view" -> """"album":{"song":[{"id":"a","title":"A"},{"id":"b","title":"B"},{"id":"c","title":"C"},{"id":"d","title":"D"}]}"""
                    "/rest/getPlaylist.view" -> if (exchange.query()["id"] == "mix + one")
                        """"playlist":{"name":"Mix","entry":[{"id":"a"},{"id":"b"},{"id":"c"}]}""" else null
                    else -> null
                }
                if (response != null) exchange.respond(200, """{"subsonic-response":{"status":"ok",$response}}""")
                response != null
            }).use { fixture ->
                val store = OfflineDownloadsStore(directory.resolve("offline-downloads.json"))
                val root = Files.createDirectory(directory.resolve("ToneShelf-Offline"))
                val (id, keys) = MusicServer.connect(ServerKind.SUBSONIC, fixture.base, "user", "fixture-navidrome-password").use { server ->
                    "${server.downloadNamespace}:mix + one" to server.tracks().associate { it.id to it.downloadKey }
                }
                val unrelated = keys.getValue("d")
                val shared = SavedServerPlaylist("${id.substringBeforeLast(':')}:shared", "Shared", listOf(keys.getValue("b"), unrelated))
                val files = keys.mapValues { (_, key) -> Files.write(root.resolve("$key.wav"), wav) }
                store.write(OfflineDownloads(
                    singles = keys.values.toSet(),
                    playlists = listOf(shared),
                    folder = root.toString(), pastFolders = setOf(root.toString()),
                    metadata = keys.map { (id, key) -> key to OfflineTrackMetadata(id.uppercase(), "", setOf(root.toString())) }.toMap(),
                ))
                runBlocking {
                    withContext(Dispatchers.Swing) {
                        PlayerModel(directory).use { model ->
                            withTimeout(10_000) { model.startupReady.first { it } }
                            model.connectServer(ServerKind.SUBSONIC, fixture.base, "user", "fixture-navidrome-password")
                            val connected = withTimeout(10_000) { model.state.first { it.serverPlaylists.isNotEmpty() && !it.serverBusy } }
                            check(connected.downloadedServerKeys == keys.values.toSet())
                            check(connected.offlinePlaylists.none { it.id == id })
                            model.removeOfflinePlaylist(shared.id, setOf(keys.getValue("b")))
                            withTimeout(10_000) {
                                model.state.first { it.error == tr("Состав загрузки изменился. Открой удаление ещё раз.") }
                            }
                            check(store.read().playlists == listOf(shared) && files.values.all(Files::isRegularFile))
                            model.dismissError()

                            model.removeOfflinePlaylist(id, connected.serverPlaylists.first().downloadKeys.toSet())
                            val cleaned = withTimeout(10_000) {
                                model.state.first { it.notice == tr("Удалено файлов · {0}", 3) }
                            }
                            check(cleaned.downloadedServerKeys == setOf(unrelated))
                            check(cleaned.offlinePlaylists.single().let { it.id == shared.id && it.tracks.size == 1 })
                            check(files.filterKeys { it != "d" }.values.none(Files::exists) && Files.isRegularFile(files.getValue("d")))
                            check(store.read().singles == setOf(unrelated) && store.read().playlists == listOf(shared))
                        }
                    }
                }
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun unavailableDownloadExhaustsRetryBudgetAndUnblocksNextTrack() {
        val directory = Files.createTempDirectory("toneshelf-offline-retry-budget").toRealPath()
        val attempts = AtomicInteger()
        val wav = ByteArrayOutputStream().also { out ->
            val format = AudioFormat(8000f, 16, 1, true, false)
            AudioInputStream(ByteArrayInputStream(ByteArray(16000)), format, 8000).use { audio ->
                AudioSystem.write(audio, AudioFileFormat.Type.WAVE, out)
            }
        }.toByteArray()
        try {
            subsonicPlaylistFixture { exchange ->
                if (exchange.query()["id"] == "b") {
                    attempts.incrementAndGet()
                    exchange.respond(503, "Offline")
                } else {
                    exchange.responseHeaders.set("Content-Type", "audio/wav")
                    exchange.sendResponseHeaders(200, wav.size.toLong())
                    exchange.responseBody.use { it.write(wav) }
                }
            }.use { fixture ->
                runBlocking {
                    withContext(Dispatchers.Swing) {
                        PlayerModel(directory).use { model ->
                            withTimeout(10_000) { model.startupReady.first { it } }
                            model.setServerDownloadFolder(directory)
                            withTimeout(10_000) { model.state.first { it.offlineFolder != null } }
                            model.connectServer(ServerKind.SUBSONIC, fixture.base, "user", "fixture-navidrome-password")
                            val connected = withTimeout(10_000) {
                                model.state.first { it.serverPlaylists.isNotEmpty() && !it.serverBusy }
                            }
                            model.downloadServerPlaylist(connected.serverPlaylists.first().id)
                            withTimeout(10_000) { model.state.first { it.offlineTransfers.any { job -> job.waiting } } }
                            val settled = withTimeout(10_000) {
                                model.state.first {
                                    it.offlineFiles.size == 1 && it.offlineTransfers.singleOrNull()?.failure != null
                                }
                            }
                            check(attempts.get() == 3)
                            check(settled.offlineTransfers.single().title == "B" && settled.offlineTransfers.single().retryable)
                            check(settled.offlineFiles.single().track.title == "A")
                        }
                    }
                }
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun removingPlaylistRequestsPreservesOtherSources() {
        val pending = DownloadRequest("track", "account", "Track", "Artist", catalogOnly = true)
        val initial = OfflineDownloads(catalogDownloads = mapOf("account" to setOf(pending.key))).enqueue(listOf(pending))
        val first = SavedServerPlaylist("first", "First", listOf(pending.key))
        val second = SavedServerPlaylist("second", "Second", listOf(pending.key))
        val shared = initial.enqueue(listOf(pending.copy(catalogOnly = false)), first)
            .enqueue(listOf(pending.copy(catalogOnly = false)), second)
        val remaining = shared.removePlaylistRequests(first.id)
        check(remaining.playlistOwners(remaining.queue.single()) == setOf(second.id))
        val catalog = remaining.removePlaylistRequests(second.id)
        check(!catalog.isStandalone(catalog.queue.single()) && catalog.playlistOwners(catalog.queue.single()).isEmpty())
        val independent = shared.enqueue(listOf(pending.copy(catalogOnly = false)))
            .removePlaylistRequests(first.id).removePlaylistRequests(second.id)
        check(independent.isStandalone(independent.queue.single()))
        check(independent.removeBatchKeys(setOf(pending.key)).queue.single().key == pending.key)
        val withoutStandalone = shared.enqueue(listOf(pending.copy(catalogOnly = false))).removeStandaloneRequest(pending.key)
        check(!withoutStandalone.isStandalone(withoutStandalone.queue.single()))
        check(withoutStandalone.playlistOwners(withoutStandalone.queue.single()) == setOf(first.id, second.id))
        val catalogOnly = independent.removeStandaloneRequest(pending.key)
        check(catalogOnly.queue.single().catalogOnly == true)
        check(independent.removeBatchKeys(setOf(pending.key)).removeStandaloneRequest(pending.key).queue.isEmpty())
        val old = OfflineDownloads(queue = listOf(pending.copy(catalogOnly = null)), catalogDownloads = initial.catalogDownloads)
        check(old.isStandalone(old.queue.single()))
    }

    private fun subsonicPlaylistFixture(
        beforeRequest: (HttpExchange) -> Boolean = { false },
        download: (HttpExchange) -> Unit = { it.respond(404, "") },
    ): Fixture =
        withFixture { exchange ->
            if (beforeRequest(exchange)) return@withFixture
            val params = exchange.query()
            val hash = MessageDigest.getInstance("MD5").digest(("fixture-navidrome-password" + params["s"]).encodeToByteArray())
            val token = HexFormat.of().formatHex(hash)
            check(params["u"] == "user" && params["t"] == token)
            val response = when (exchange.requestURI.path) {
                "/rest/ping.view" -> """{"status":"ok"}"""
                "/rest/getAlbumList2.view" -> if (exchange.query()["offset"] == "0") {
                    """{"status":"ok","albumList2":{"album":[{"id":"album"}]}}"""
                } else """{"status":"ok","albumList2":{}}"""
                "/rest/getAlbum.view" -> """{"status":"ok","album":{"song":[{"id":"a","title":"A"},{"id":"b","title":"B"}]}}"""
                "/rest/getPlaylists.view" -> """{"status":"ok","playlists":{"playlist":[
                    {"id":"mix + one","name":"Mix"},{"id":"empty","name":"Empty"},{"id":"gone","name":"Gone"}]}}"""
                "/rest/getPlaylist.view" -> when (exchange.query()["id"]) {
                    "mix + one" -> """{"status":"ok","playlist":{"name":"Mix","entry":[{"id":"b"},{"id":"a"},{"id":"b"}]}}"""
                    "empty" -> """{"status":"ok","playlist":{"name":"Empty"}}"""
                    else -> """{"status":"failed","error":{"code":70}}"""
                }
                "/rest/download.view" -> return@withFixture download(exchange)
                else -> error("Unexpected API request")
            }
            exchange.respond(200, """{"subsonic-response":$response}""")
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
    fun lrclibLyricsfileTakesPriorityAndShowsWordTimingOnlyForTimedWords() {
        withFixture { exchange ->
            val withWords = "version: 1.0\nlines:\n- start_ms: 1000\n  text: One two\n  words:\n  - {start_ms: 1000, text: One}\n  - {start_ms: 1400, text: two}\n"
            val lineOnly = "version: 1.0\nlines:\n- start_ms: 1000\n  text: One two\n"
            val payload = listOf(withWords, lineOnly, "version: 2.0").mapIndexed { index, lyricsfile ->
                """{"id":${index + 1},"name":"Fixture","syncedLyrics":"[00:01.00]One two","lyricsfile":${kotlinx.serialization.json.JsonPrimitive(lyricsfile)}}"""
            }.joinToString(prefix = "[", postfix = "]")
            exchange.respond(200, payload)
        }.use { fixture ->
            val results = OnlineLyrics.search("Fixture", "", URI.create(fixture.base))
            check(results.map { it.hasWordTiming } == listOf(true, false, false))
            check(results.first().synced == "[00:01.00]<00:01.00>One <00:01.40>two")
            check(results.drop(1).all { it.synced == "[00:01.00]One two" })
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
                check(DeezerArtistArt.cachedPhoto("EXAMPLE ARTIST", dir) == file)
                check(DeezerArtistArt.cachedPhoto("Missing Artist", dir) == null)
                check(DeezerArtistArt.lookup("EXAMPLE ARTIST", dir, base) { error("Expected cache") } == file)
                check(requests.size == 1 && downloads.single().path.endsWith("/correct.jpg"))
            } finally {
                file?.let(Files::deleteIfExists)
                Files.deleteIfExists(dir)
            }
        }
    }

    @Test
    fun wikimediaUsesArtistIdentityAndCachesThePhotoWithItsCredit() {
        val mbid = "064db6e8-fdfb-4acb-a327-fc2de75b37de"
        val requests = ConcurrentLinkedQueue<URI>()
        withFixture { exchange ->
            requests += exchange.requestURI
            val params = exchange.query()
            if (requests.size == 2) {
                exchange.responseHeaders.set("Retry-After", "1")
                exchange.respond(503, "{}")
                return@withFixture
            }
            val response = when (exchange.requestURI.path) {
                "/ws/2/artist" -> if (params.getValue("query").contains("Ambiguous")) {
                    """{"artists":[{"name":"Ambiguous","id":"$mbid"},
                        {"name":"Ambiguous","id":"a74b1b7f-71a5-4011-9441-d0b5e4122711"}]}"""
                } else {
                    check(params.getValue("query").contains("Example Artist"))
                    """{"artists":[{"name":"Example Artist Cover Band","id":"wrong"},
                        {"name":"Canonical Name","id":"$mbid","aliases":[{"name":"Example Artist"}]}]}"""
                }
                "/ws/2/artist/$mbid" -> {
                    check(params["inc"] == "url-rels")
                    """{"relations":[{"type":"wikidata","url":{"resource":"https://unexpected.invalid/wiki/Q1"}},
                        {"type":"wikidata","url":{"resource":"https://www.wikidata.org/wiki/Q650555"}}]}"""
                }
                "/w/api.php" -> when (params["action"]) {
                    "wbgetclaims" -> {
                        check(params["entity"] == "Q650555" && params["property"] == "P18")
                        """{"claims":{"P18":[
                            {"rank":"deprecated","mainsnak":{"datavalue":{"value":"Wrong.jpg"}}},
                            {"rank":"preferred","mainsnak":{"datavalue":{"value":"Artist.jpg"}}}
                        ]}}"""
                    }
                    "query" -> {
                        check(params["titles"] == "File:Artist.jpg")
                        """{"query":{"pages":[{"imageinfo":[{
                            "thumburl":"https://upload.wikimedia.org/wikipedia/commons/artist.jpg",
                            "descriptionurl":"https://commons.wikimedia.org/wiki/File:Artist.jpg",
                            "extmetadata":{"Artist":{"value":"<a href='https://example.test/'>A &amp; B</a>"},
                                "LicenseShortName":{"value":"CC BY 2.0"}}
                        }]}]}}"""
                    }
                    else -> error("Unexpected Wikimedia request")
                }
                else -> error("Unexpected endpoint")
            }
            exchange.respond(200, response)
        }.use { fixture ->
            val dir = Files.createTempDirectory("toneshelf-wikimedia-test")
            try {
                val base = URI.create(fixture.base)
                val musicBrainz = MusicBrainzClient(base)
                check(musicBrainz.artistWikidataId("Ambiguous", null) == null)
                check(requests.size == 1)
                val photo = checkNotNull(WikimediaArtistArt.lookup(
                    "Example Artist", null, dir, musicBrainz::artistWikidataId, base, base,
                ) { uri ->
                    check(uri.host == "upload.wikimedia.org")
                    byteArrayOf(1, 2, 3)
                })
                check(photo.credit == ArtworkCredit("https://commons.wikimedia.org/wiki/File:Artist.jpg", "A & B", "CC BY 2.0"))
                check(musicBrainz.artistWikidataId("Ambiguous", mbid) == "Q650555")
                check(requests.size == 7)
                val cached = checkNotNull(WikimediaArtistArt.lookup(
                    "EXAMPLE ARTIST", null, dir, { _, _ -> error("Expected cache") }, base, base,
                ) { error("Expected cache") })
                check(cached.credit == photo.credit && cached.bytes.contentEquals(photo.bytes))
            } finally {
                dir.toFile().deleteRecursively()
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

    private fun withFixture(executor: Executor? = null, handler: (HttpExchange) -> Unit): Fixture {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = executor
        server.createContext("/") { exchange -> exchange.use(handler) }
        server.start()
        return Fixture(server)
    }

    private class Fixture(private val server: HttpServer) : AutoCloseable {
        val base = "http://127.0.0.1:${server.address.port}"
        override fun close() = server.stop(0)
    }
}
