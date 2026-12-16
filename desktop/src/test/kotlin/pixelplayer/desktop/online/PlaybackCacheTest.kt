package pixelplayer.desktop.online

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test

class PlaybackCacheTest {
    @Test
    fun incompleteEntryAndClearDuringTransferKeepPartialsOut() {
        val directory = Files.createTempDirectory("toneshelf-cache-test")
        try {
            val key = "a".repeat(64)
            val cache = PlaybackCache(directory)
            check(cache.begin(key, 3) == null)
            cache.configure(true, PlaybackCache.DEFAULT_LIMIT)
            checkNotNull(cache.begin(key, 3)).use {
                it.append(ByteArray(2), 2)
                check(cache.begin(key, 3) == null)
                it.commit()
            }
            check(cache.open(key) == null && cache.status.value.used == 0L)
            checkNotNull(cache.begin(key, -1)).use {
                it.append(ByteArray(2), 2)
                cache.clear()
                it.commit()
            }
            check(cache.open(key) == null)
            Files.list(directory).use { check(it.count() == 0L) }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun limitEvictsOlderFilesAndClearPreservesOtherFiles() {
        val directory = Files.createTempDirectory("toneshelf-cache-test")
        try {
            val limit = PlaybackCache.LIMITS.first()
            val first = directory.resolve("a".repeat(64))
            val next = "b".repeat(64)
            val other = Files.writeString(directory.resolve("other.txt"), "keep")
            Files.newByteChannel(first, CREATE_NEW, WRITE).use {
                it.position(limit - 1)
                it.write(ByteBuffer.allocate(1))
            }
            val cache = PlaybackCache(directory)
            cache.configure(true, limit)
            check(cache.status.value.used == limit)
            check(cache.begin(next, limit + 1) == null)
            check(Files.isRegularFile(first))
            checkNotNull(cache.begin(next, 2)).use {
                it.append(ByteArray(2), 2)
                it.commit()
            }
            check(Files.notExists(first) && cache.status.value.used == 2L)
            cache.configure(false, limit)
            check(cache.open(next) == null && cache.status.value.used == 2L)
            cache.clear()
            check(cache.status.value.used == 0L && Files.readString(other) == "keep")
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun proxyCachesOnlyCompleteAudioAndSupportsRangesOnReplay() = runBlocking {
        val directory = Files.createTempDirectory("toneshelf-cache-test")
        val requests = AtomicInteger()
        val replaced = AtomicBoolean()
        val fixture = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        fixture.createContext("/") { exchange ->
            exchange.use {
                when (it.requestURI.path) {
                    "/rest/getAlbumList2.view" -> {
                        val album = if ("offset=0" in it.requestURI.rawQuery) """{"album":[{"id":"album"}]}""" else "{}"
                        it.json(""""albumList2":$album""")
                    }
                    "/rest/getAlbum.view" -> it.json(""""album":{"song":[
                        {"id":"track","title":"Test","suffix":"mp3","changed":"${replaced.get()}"}
                    ]}""")
                    "/rest/stream.view" -> {
                        requests.incrementAndGet()
                        val full = it.requestHeaders.getFirst("Range") != "bytes=1-2"
                        val bytes = when {
                            !full -> "ud"
                            replaced.get() -> "music"
                            else -> "audio"
                        }
                        it.responseHeaders.set("Content-Type", "audio/mpeg")
                        it.responseHeaders.set("Content-Range", if (full) "bytes 0-4/5" else "bytes 1-2/5")
                        it.sendResponseHeaders(206, bytes.length.toLong())
                        it.responseBody.write(bytes.encodeToByteArray())
                    }
                    else -> it.json()
                }
            }
        }
        try {
            fixture.start()
            val cache = PlaybackCache(directory)
            cache.configure(true, PlaybackCache.DEFAULT_LIMIT)
            HttpClient.newHttpClient().use { client ->
                MusicServer.connect(ServerKind.SUBSONIC, "http://127.0.0.1:${fixture.address.port}", "test", "test").use { server ->
                    server.playbackCache = cache
                    val track = server.tracks().single()
                    fun get(range: String) = client.send(
                        HttpRequest.newBuilder(URI.create(track.streamUrl)).header("Range", range).GET().build(),
                        HttpResponse.BodyHandlers.ofString(),
                    )
                    check(get("bytes=1-2").body() == "ud")
                    check(cache.status.value.used == 0L)
                    check(get("bytes=0-").body() == "audio")
                    withTimeout(3_000) { cache.status.first { it.used == 5L } }
                    val replay = get("bytes=1-2")
                    check(replay.statusCode() == 206 && replay.body() == "ud")
                    check(replay.headers().firstValue("Content-Range").orElseThrow() == "bytes 1-2/5")
                    check(requests.get() == 2)
                    replaced.set(true)
                    check(server.tracks().single().streamUrl == track.streamUrl)
                    check(get("bytes=0-").body() == "music")
                    check(requests.get() == 3)
                }
            }
        } finally {
            fixture.stop(0)
            directory.toFile().deleteRecursively()
        }
    }

    private fun HttpExchange.json(payload: String? = null) {
        val extra = payload?.let { ",$it" }.orEmpty()
        val content = """{"subsonic-response":{"status":"ok"$extra}}""".encodeToByteArray()
        responseHeaders.set("Content-Type", "application/json")
        sendResponseHeaders(200, content.size.toLong())
        responseBody.write(content)
    }
}
