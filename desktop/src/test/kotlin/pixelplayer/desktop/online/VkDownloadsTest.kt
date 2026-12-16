package pixelplayer.desktop.online

import com.sun.net.httpserver.HttpServer
import com.sun.jna.Platform
import kotlinx.coroutines.runBlocking
import org.bytedeco.ffmpeg.ffmpeg
import org.bytedeco.javacpp.Loader
import org.junit.jupiter.api.io.TempDir
import pixelplayer.desktop.audio.DecodeResources
import pixelplayer.desktop.audio.FfmpegDecoder
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class VkDownloadsTest {
    @TempDir
    lateinit var root: Path

    private val track = VkTrack("fixture", -42, 17, "Name / ending", "Artist", 1_000)

    @Test
    fun `clears only owned playback cache files`() {
        val cache = Files.createDirectory(root.resolve("vk-play"))
        val music = Files.writeString(cache.resolve("other.mp3"), "music")
        val cached = Files.writeString(cache.resolve("-42_17.audio"), "cache")
        clearVkPlaybackCache(cache)
        assertTrue(Files.isRegularFile(music))
        assertTrue(Files.notExists(cached))
        val redirected = root.resolve("redirected")
        if (Platform.isWindows()) {
            val process = ProcessBuilder("cmd.exe", "/c", "mklink", "/J", redirected.toString(), cache.toString())
                .redirectErrorStream(true).start()
            val log = process.inputStream.bufferedReader().use { it.readText() }
            assertEquals(0, process.waitFor(), log)
        } else {
            Files.createSymbolicLink(redirected, cache)
        }
        try {
            assertFailsWith<IOException> { clearVkPlaybackCache(redirected) }
        } finally {
            Files.delete(redirected)
        }
    }

    @Test
    fun `keeps VK track identity with a multibyte title`() = runBlocking {
        val cache = Files.write(root.resolve("cache.audio"), byteArrayOf(0, 0, 0, 12) + "ftypM4A ".encodeToByteArray())
        val saved = saveVkDownload(track.copy(title = "音楽".repeat(70)), root, cache, "unused")
        assertTrue(saved.fileName.toString().encodeToByteArray().size <= 255)
        assertEquals(setOf("-42_17"), existingVkDownloads(root))
    }

    @Test
    fun `copies the cached bytes and keeps the track identity in the saved folder`() = runBlocking {
        val cache = root.resolve("cache.audio")
        val bytes = byteArrayOf(0, 0, 0, 12) + "ftypM4A ".encodeToByteArray()
        Files.write(cache, bytes)
        val first = saveVkDownload(track, root, cache, "unused")
        val second = saveVkDownload(track, root, cache, "unused")
        assertEquals("Artist - Name _ ending [VK -42_17].m4a", first.fileName.toString())
        assertEquals("Artist - Name _ ending [VK -42_17] (2).m4a", second.fileName.toString())
        assertContentEquals(bytes, Files.readAllBytes(first))
        assertContentEquals(bytes, Files.readAllBytes(second))
        assertContentEquals(bytes, Files.readAllBytes(cache))
        assertEquals(setOf("-42_17"), existingVkDownloads(root))
    }

    @Test
    fun `saves a playable audio file from a streamed HLS playlist and cleans a failed export`() = runBlocking {
        val playlist = root.resolve("fixture.m3u8")
        val encoder = ProcessBuilder(
            Loader.load(ffmpeg::class.java), "-nostdin", "-loglevel", "error", "-f", "lavfi", "-i", "sine=440",
            "-t", "1", "-c:a", "aac", "-f", "hls", playlist.toString(),
        ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            assertTrue(encoder.waitFor(10, TimeUnit.SECONDS))
            assertEquals(0, encoder.exitValue())
        } finally {
            if (encoder.isAlive) encoder.destroyForcibly()
        }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val manifest = Files.readString(playlist).replace("fixture0.ts", "$base/vkmedia/opaque-token").encodeToByteArray()
            val segment = Files.readAllBytes(root.resolve("fixture0.ts"))
            server.createContext("/") { exchange ->
                exchange.use {
                    val path = it.requestURI.path
                    val body = when (path) {
                        "/vk/track" -> manifest
                        "/vkmedia/opaque-token" -> segment
                        else -> null
                    }
                    if (body == null) {
                        it.sendResponseHeaders(404, -1)
                    } else {
                        it.responseHeaders.add("Content-Type",
                            if (path == "/vk/track") "application/vnd.apple.mpegurl" else "video/mp2t")
                        it.sendResponseHeaders(200, body.size.toLong())
                        it.responseBody.write(body)
                    }
                }
            }
            server.start()
            val destination = saveVkDownload(track, root, null, "$base/vk/track")
            DecodeResources().use { resources ->
                FfmpegDecoder().open(destination.toString(), 0, resources).use { audio ->
                    val pcm = ByteArray(4096)
                    assertTrue(audio.read(pcm, pcm.size) > 0)
                }
            }
            assertFailsWith<IOException> { saveVkDownload(track, root, null, "$base/missing.m3u8") }
            assertTrue(Files.newDirectoryStream(root, "*.part").use { !it.iterator().hasNext() })
        } finally {
            server.stop(0)
        }
    }
}
