package pixelplayer.desktop.online

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.bytedeco.ffmpeg.ffmpeg
import org.bytedeco.javacpp.Loader
import pixelplayer.desktop.audio.DecodeResources
import pixelplayer.desktop.audio.FfmpegDecoder
import pixelplayer.desktop.audio.PCM_FRAME_BYTES
import pixelplayer.desktop.audio.PCM_RATE
import pixelplayer.desktop.library.MusicLibrary
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import javax.imageio.ImageIO
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class JioSaavnTest {
    @Test
    fun `seeking still lands on the requested audio when the stream rejects nonzero ranges`() {
        val directory = Files.createTempDirectory("toneshelf-jiosaavn-seek")
        val fixture = directory.resolve("seek.m4a")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val encoder = ProcessBuilder(
                Loader.load(ffmpeg::class.java), "-loglevel", "error", "-f", "lavfi", "-i", "sine=440",
                "-t", "45", "-movflags", "+faststart", fixture.toString(),
            ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            try {
                assertTrue(encoder.waitFor(10, TimeUnit.SECONDS))
                assertEquals(0, encoder.exitValue())
            } finally {
                if (encoder.isAlive) encoder.destroyForcibly()
            }
            val audio = Files.readAllBytes(fixture)
            val failRanges = AtomicBoolean()
            val sequential = AtomicInteger()
            server.createContext("/seek.m4a") { exchange ->
                exchange.use {
                    val range = it.requestHeaders.getFirst("Range")
                    when {
                        range != null && range != "bytes=0-" -> {
                            it.sendResponseHeaders(416, -1)
                        }
                        else -> {
                            it.responseHeaders.add("Content-Type", "audio/mp4")
                            it.responseHeaders.add("Accept-Ranges", "bytes")
                            if (range == null) sequential.incrementAndGet()
                            else it.responseHeaders.add("Content-Range", "bytes 0-${audio.lastIndex}/${audio.size}")
                            it.sendResponseHeaders(if (range == null) 200 else 206, audio.size.toLong())
                            val length = if (failRanges.get() && range != null) 32_768 else audio.size
                            it.responseBody.write(audio, 0, length)
                        }
                    }
                }
            }
            server.start()
            val source = "http://127.0.0.1:${server.address.port}/seek.m4a"
            val decoder = FfmpegDecoder(allowSequentialSeek = { it == source })
            fun remainingSeconds(offsetMs: Long): Int = DecodeResources().use { resources ->
                decoder.open(source, offsetMs, resources).use { stream ->
                    val buffer = ByteArray(32_768)
                    var total = 0
                    while (true) {
                        val read = stream.read(buffer, buffer.size)
                        if (read == 0) break
                        total += read
                    }
                    (total + PCM_RATE * PCM_FRAME_BYTES / 2) / (PCM_RATE * PCM_FRAME_BYTES)
                }
            }
            assertEquals(45, remainingSeconds(0))
            val fullRequestsBeforeSeek = sequential.get()
            failRanges.set(true)
            assertEquals(5, remainingSeconds(40_000))
            assertEquals(33, remainingSeconds(12_000))
            assertEquals(2, sequential.get() - fullRequestsBeforeSeek)
        } finally {
            server.stop(0)
            Files.deleteIfExists(fixture)
            Files.deleteIfExists(directory)
        }
    }

    @Test
    fun `catalog audio streams through the decoder and downloads as M4A`() = verifyCatalog(false)

    @Test
    fun `HTTP proxy carries JioSaavn catalog requests downloads and decoder ranges`() = verifyCatalog(true)

    private fun verifyCatalog(proxied: Boolean) = runBlocking {
        val directory = Files.createTempDirectory("toneshelf-jiosaavn-test")
        val fixture = directory.resolve("fixture.m4a")
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val encoder = ProcessBuilder(
                Loader.load(ffmpeg::class.java), "-loglevel", "error", "-f", "lavfi", "-i", "sine=440",
                "-t", "1", "-movflags", "+faststart", fixture.toString(),
            ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            try {
                assertTrue(encoder.waitFor(10, TimeUnit.SECONDS))
                assertEquals(0, encoder.exitValue())
            } finally {
                if (encoder.isAlive) encoder.destroyForcibly()
            }
            val audio = Files.readAllBytes(fixture)
            val cover = ByteArrayOutputStream().also {
                check(ImageIO.write(BufferedImage(36, 36, BufferedImage.TYPE_INT_RGB), "png", it))
            }.toByteArray()
            val proxy = if (proxied) OnlineServiceProxy.fromFields("http", "127.0.0.1", server.address.port.toString(),
                "tester", "proxy-password")!! else null
            val origin = "http://127.0.0.1:${if (proxied) 1 else server.address.port}"
            val response = """
                {"data":{"results":[
                    {"id":"1","name":"One &amp; Two","duration":1,"album":{"name":"Album"},
                    "artists":{"primary":[{"name":"Artist"}]},
                    "image":[{"url":"$origin/cover.png"}],
                    "downloadUrl":[
                        {"quality":"512kbps","url":"http://localhost/untrusted.mp4"},
                        {"quality":"48kbps","url":"$origin/low.mp4"},
                        {"quality":"320kbps","url":"$origin/song.mp4"}]},
                    {"id":"bad","name":"Unavailable","downloadUrl":[]}
                ]}}
            """.trimIndent().encodeToByteArray()
            server.createContext("/search") { exchange ->
                exchange.use {
                    check(it.requestURI.rawQuery.startsWith("query=One+%26+Two&"))
                    if (proxied) {
                        check(it.requestURI.isAbsolute)
                        check(it.requestHeaders.getFirst("Proxy-Authorization") == "Basic dGVzdGVyOnByb3h5LXBhc3N3b3Jk")
                    }
                    it.sendResponseHeaders(200, response.size.toLong())
                    it.responseBody.write(response)
                }
            }
            server.createContext("/song.mp4") { exchange ->
                exchange.use {
                    if (proxied) {
                        check(it.requestURI.isAbsolute)
                        check(it.requestHeaders.getFirst("Proxy-Authorization") == "Basic dGVzdGVyOnByb3h5LXBhc3N3b3Jk")
                    }
                    it.responseHeaders.add("Content-Type", "audio/mp4")
                    it.sendResponseHeaders(200, audio.size.toLong())
                    it.responseBody.write(audio)
                }
            }
            server.createContext("/cover.png") { exchange ->
                exchange.use {
                    if (proxied) check(it.requestURI.isAbsolute)
                    it.responseHeaders.add("Content-Type", "image/png")
                    it.sendResponseHeaders(200, cover.size.toLong())
                    it.responseBody.write(cover)
                }
            }
            server.start()
            JioSaavn(URI("$origin/search"), "127.0.0.1", "127.0.0.1").use { service ->
                if (proxied) assertFailsWith<java.io.IOException> { service.search("One & Two") }
                val match = service.search("One & Two", proxy).single()
                assertEquals("One & Two", match.track.title)
                assertEquals("Artist", match.track.artist)
                assertEquals("$origin/song.mp4", match.track.path)
                DecodeResources().use { resources ->
                    val decoder = FfmpegDecoder { source -> if (proxy == null) source else service.playbackUrl(source, proxy) }
                    decoder.open(match.track.path, 200, resources).use { stream ->
                        val buffer = ByteArray(4096)
                        assertTrue(stream.read(buffer, buffer.size) > 0)
                    }
                }
                assertTrue(existingJioSaavnDownloads(directory, listOf(match)).isEmpty())
                Files.writeString(directory.resolve(match.filename), "not a downloaded audio file")
                assertTrue(existingJioSaavnDownloads(directory, listOf(match)).isEmpty())
                val progress = mutableListOf<Float?>()
                val download = service.download(match, directory, proxy, progress::add)
                assertEquals("Artist - One & Two (2).m4a", download.fileName.toString())
                val profile = Files.createTempDirectory("toneshelf-jio-index")
                try {
                    MusicLibrary(profile).use { library ->
                        library.scan(directory)
                        val local = library.tracks().single { it.path == download.toRealPath().toString() }
                        assertEquals("One & Two", local.title)
                        assertEquals("Artist", local.artist)
                        assertEquals("Album", local.album)
                        assertContentEquals(cover, library.artwork(local))
                        DecodeResources().use { resources ->
                            FfmpegDecoder().open(local.path, 0, resources).use { stream ->
                                val buffer = ByteArray(4096)
                                assertTrue(stream.read(buffer, buffer.size) > 0)
                            }
                        }
                    }
                } finally {
                    profile.toFile().deleteRecursively()
                }
                assertEquals(setOf(match.id), existingJioSaavnDownloads(directory, listOf(match)))
                assertEquals(0f, progress.first())
                assertEquals(1f, progress.last())
                assertTrue(progress.filterNotNull().zipWithNext().all { (first, next) -> first <= next })
            }
        } finally {
            server.stop(0)
            val fixtures = Files.list(directory).use { it.toList() }
            for (file in fixtures) {
                // Windows may briefly hold the newly tagged M4A after decoding.
                // Retry cleanup only. A persistent lock must still fail the test.
                var waitMs = 20L
                while (true) {
                    try {
                        Files.deleteIfExists(file)
                        break
                    } catch (locked: java.nio.file.FileSystemException) {
                        if (waitMs > 320L || !System.getProperty("os.name").startsWith("Windows")) throw locked
                        kotlinx.coroutines.delay(waitMs)
                        waitMs *= 2
                    }
                }
            }
            Files.deleteIfExists(directory)
        }
    }
}
