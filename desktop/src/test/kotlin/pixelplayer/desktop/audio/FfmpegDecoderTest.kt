package pixelplayer.desktop.audio

import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.bytedeco.ffmpeg.ffmpeg
import org.bytedeco.javacpp.Loader
import pixelplayer.desktop.library.LyricsLocation
import pixelplayer.desktop.library.MusicLibrary
import pixelplayer.desktop.online.MusicServer
import pixelplayer.desktop.online.ServerKind

class FfmpegDecoderTest {
    @Test
    fun cueSongsSeekAndStopAtTheirOwnBoundaries() {
        val folder = Files.createTempDirectory("toneshelf-cue-")
        try {
            val file = folder.resolve("Диск.wav")
            val cue = folder.resolve("Диск.cue")
            val second = PCM_RATE * PCM_FRAME_BYTES
            val samples = ByteArray(3 * second)
            for (i in samples.indices step 2) putSample(samples, i, 1024 * (1 + i / second))
            Files.write(file, wav(samples))
            Files.writeString(cue, """
                TITLE "Альбом"
                PERFORMER "Группа"
                FILE "Диск.wav" WAVE
                TRACK 01 AUDIO
                TITLE "Начало"
                INDEX 01 00:00:00
                TRACK 02 AUDIO
                TITLE "Средняя"
                INDEX 01 00:01:00
                TRACK 03 AUDIO
                INDEX 01 00:02:00
            """.trimIndent())
            MusicLibrary(folder.resolve("profile")).use { library ->
                library.scan(folder)
                val songs = library.tracks().sortedBy { it.number }
                assertEquals(3, songs.size)
                val song = songs[1]
                assertEquals("Средняя", song.title)
                assertEquals(1000L, song.durationMs)
                assertTrue(!library.canEmbedLyrics(song))
                library.setFavorite(song.path, true)
                library.rescan()
                assertTrue(song.path in library.favorites())
                for (offset in listOf(0L, 300L, 1000L)) {
                    DecodeResources().use { resources ->
                        FfmpegDecoder().open(song.path, offset, resources).use { audio ->
                            assertEquals(1000L, audio.durationMs)
                            val buffer = ByteArray(PCM_CHUNK_BYTES)
                            var bytes = 0
                            while (true) {
                                val size = audio.read(buffer, buffer.size)
                                if (size == 0) break
                                assertEquals(2048, readSample(buffer, 0))
                                assertEquals(2048, readSample(buffer, size - 2))
                                bytes += size
                            }
                            assertEquals(second * (1000L - offset) / 1000L, bytes.toLong())
                        }
                    }
                }
                Files.delete(cue)
                library.rescan()
                assertEquals(file.toRealPath().toString(), library.tracks().single().path)
                assertContentEquals(wav(samples), Files.readAllBytes(file))
            }
        } finally {
            folder.toFile().deleteRecursively()
        }
    }

    @Test
    fun builtInChaptersStayWithinTheSameTrack() {
        val folder = Files.createTempDirectory("toneshelf-chapters")
        val audio = folder.resolve("Подкаст.m4a")
        val tags = folder.resolve("chapters.txt")
        try {
            Files.writeString(tags, """
                ;FFMETADATA1
                [CHAPTER]
                TIMEBASE=1/1000
                START=0
                END=800
                title=Intro
                [CHAPTER]
                TIMEBASE=1/1000
                START=800
                END=2000
                title=Интервью
            """.trimIndent())
            val encoder = ProcessBuilder(
                Loader.load(ffmpeg::class.java), "-loglevel", "error", "-f", "lavfi", "-i", "anullsrc",
                "-i", tags.toString(), "-map_chapters", "1", "-t", "2", audio.toString()
            ).start()
            try {
                assertTrue(encoder.waitFor(10, TimeUnit.SECONDS))
                assertEquals(0, encoder.exitValue(), encoder.errorStream.bufferedReader().readText())
            } finally {
                if (encoder.isAlive) encoder.destroyForcibly()
            }
            val chapters = checkNotNull(pixelplayer.desktop.library.probeFileInfo(audio)).chapters
            assertEquals(listOf(0L, 800L), chapters.map { it.startMs })
            assertEquals("Интервью", chapters.last().title)
            val snapshot = org.toneshelf.data.chapters.SongChapters(audio.toString(), chapters, 0, true)
            assertEquals(800L, snapshot.nextStartMs(500L))
            assertEquals(0L, snapshot.previousStartMs(950L) { false })
            assertNull(snapshot.nextStartMs(1100L))
            assertNull(snapshot.copy(areSkipped = false).nextStartMs(100L))
        } finally {
            Files.deleteIfExists(tags)
            Files.deleteIfExists(audio)
            Files.deleteIfExists(folder)
        }
    }

    @Test
    fun `bundled decoder opens a Unicode path, probes duration and seeks into PCM`() {
        val directory = Files.createTempDirectory("pixelplayer-audio-")
        val file = directory.resolve("Проверка музыки 01.wav")
        try {
            val frames = PCM_RATE / 2
            val pcm = ByteArray(frames * PCM_FRAME_BYTES)
            for (offset in 0 until pcm.size / 2 step 2) putSample(pcm, offset, 512)
            for (offset in pcm.size / 2 until pcm.size step 2) putSample(pcm, offset, 4096)
            Files.write(file, wav(pcm))
            val peaks = kotlinx.coroutines.runBlocking { TrackPeaks(file.toString(), 500).scanFile(file.toString())!! }
            assertTrue(peaks.first() > 0 && peaks.last() > peaks.first() * 4)
            DecodeResources().use { resources ->
                FfmpegDecoder().open(file.toString(), 300, resources).use { stream ->
                    assertEquals(500L, stream.durationMs)
                    val samples = ByteArray(PCM_CHUNK_BYTES)
                    assertEquals(samples.size, stream.read(samples, samples.size))
                    assertEquals(4096, readSample(samples, 0))
                    var decodedBytes = samples.size
                    while (true) {
                        val read = stream.read(samples, samples.size)
                        if (read == 0) break
                        decodedBytes += read
                    }
                    assertEquals(PCM_RATE / 5 * PCM_FRAME_BYTES, decodedBytes)
                }
            }
        } finally {
            deleteFixture(file)
            Files.deleteIfExists(directory)
        }
    }

    @Test
    fun `a server track resolved to a downloaded file decodes locally`() {
        val file = Files.createTempFile("toneshelf-offline-", ".wav")
        try {
            Files.write(file, wav(ByteArray(PCM_RATE * PCM_FRAME_BYTES)))
            val source = "http://127.0.0.1:1/track"
            val decoder = FfmpegDecoder(resolveNetworkInput = { file.toString() })
            DecodeResources().use { resources ->
                decoder.open(source, 300, resources).use { stream ->
                    assertEquals(1000L, stream.durationMs)
                    val samples = ByteArray(PCM_CHUNK_BYTES)
                    assertEquals(samples.size, stream.read(samples, samples.size))
                }
            }
        } finally {
            deleteFixture(file)
        }
    }

    @Test
    fun `server playback recovers from short responses at the start and mid track`() {
        val second = PCM_RATE * PCM_FRAME_BYTES
        val pcm = ByteArray(second * 6)
        for (index in 0 until pcm.size step 2) putSample(pcm, index, 1000 + index / second * 200)
        val full = wav(pcm)

        for (shortResponse in listOf(true, false)) {
            val requests = AtomicInteger()
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/rest/stream.view") { exchange ->
                exchange.use {
                    val range = it.requestHeaders.getFirst("Range")?.substringAfter("bytes=")?.substringBefore('-')
                    val from = range?.toIntOrNull() ?: 0
                    val firstRequest = requests.getAndIncrement() == 0
                    it.responseHeaders.set("Content-Type", "audio/wav")
                    if (firstRequest && shortResponse) {
                        it.sendResponseHeaders(200, 0)
                        it.responseBody.write(wav(pcm.copyOf(second * 3 / 4)))
                    } else {
                        val remaining = full.size - from
                        if (range != null) {
                            it.responseHeaders.set("Accept-Ranges", "bytes")
                            it.responseHeaders.set("Content-Range", "bytes $from-${full.lastIndex}/${full.size}")
                        }
                        it.sendResponseHeaders(if (range == null) 200 else 206, remaining.toLong())
                        it.responseBody.write(full, from, if (firstRequest) 44 + second * 2 else remaining)
                    }
                }
            }
            server.createContext("/rest") { exchange ->
                exchange.use {
                    val payload = when (it.requestURI.path) {
                        "/rest/ping.view" -> ""
                        "/rest/getAlbumList2.view" -> if ("offset=0" in it.requestURI.rawQuery) {
                            ""","albumList2":{"album":[{"id":"album"}]}"""
                        } else ""","albumList2":{"album":[]}"""
                        "/rest/getAlbum.view" -> ""","album":{"song":[{"id":"track","duration":6,"suffix":"wav"}]}"""
                        else -> error("Unexpected Subsonic request")
                    }
                    val json = """{"subsonic-response":{"status":"ok"$payload}}""".encodeToByteArray()
                    it.sendResponseHeaders(200, json.size.toLong())
                    it.responseBody.write(json)
                }
            }
            server.start()
            try {
                MusicServer.connect(ServerKind.SUBSONIC, "http://127.0.0.1:${server.address.port}", "test", "test").use { music ->
                    val track = music.tracks().single()
                    DecodeResources().use { resources ->
                        FfmpegDecoder(serverDurationMs = { track.durationMs }).open(track.streamUrl, 0, resources).use { stream ->
                            val samples = ByteArray(PCM_CHUNK_BYTES)
                            val decoded = ByteArrayOutputStream()
                            while (true) {
                                val count = stream.read(samples, samples.size)
                                if (count == 0) break
                                decoded.write(samples, 0, count)
                            }
                            assertContentEquals(pcm, decoded.toByteArray())
                        }
                    }
                }
                assertTrue(requests.get() >= 2)
            } finally {
                server.stop(0)
            }
        }
    }

    @Test
    fun `truncated server audio fails instead of reaching a normal end`() {
        val second = PCM_RATE * PCM_FRAME_BYTES
        val data = wav(ByteArray(second * 5))
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/track") { exchange ->
            exchange.use {
                it.responseHeaders.set("Content-Type", "audio/wav")
                it.sendResponseHeaders(200, data.size.toLong())
                it.responseBody.write(data, 0, second + 44)
            }
        }
        server.start()
        try {
            val source = "http://127.0.0.1:${server.address.port}/track"
            DecodeResources().use { resources ->
                FfmpegDecoder(serverDurationMs = { 5_000 }).open(source, 0, resources).use { stream ->
                    val samples = ByteArray(PCM_CHUNK_BYTES)
                    var decodedBytes = stream.read(samples, samples.size)
                    assertTrue(decodedBytes > 0)
                    assertFailsWith<IOException> {
                        while (true) {
                            val count = stream.read(samples, samples.size)
                            if (count == 0) break
                            decodedBytes += count
                        }
                    }
                    assertTrue(decodedBytes <= second)
                }
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `server playback resumes from a local copy downloaded during the stream`() {
        val second = PCM_RATE * PCM_FRAME_BYTES
        val pcm = ByteArray(second * 2)
        for (index in 0 until pcm.size step 2) putSample(pcm, index, 1000 + index / second * 200)
        val short = wav(pcm.copyOf(second * 3 / 4))
        val local = Files.createTempFile("toneshelf-recovery-", ".wav")
        val requests = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/track") { exchange ->
            exchange.use {
                requests.incrementAndGet()
                it.responseHeaders.set("Content-Type", "audio/wav")
                it.sendResponseHeaders(200, 0)
                it.responseBody.write(short)
            }
        }
        server.start()
        try {
            val source = "http://127.0.0.1:${server.address.port}/track"
            val decoder = FfmpegDecoder(serverDurationMs = { 2_000 }) {
                local.toString().takeIf { Files.size(local) > 0 } ?: it
            }
            DecodeResources().use { resources ->
                decoder.open(source, 0, resources).use { stream ->
                    val samples = ByteArray(PCM_CHUNK_BYTES)
                    val decoded = ByteArrayOutputStream()
                    val initial = stream.read(samples, samples.size)
                    assertTrue(initial > 0)
                    decoded.write(samples, 0, initial)
                    Files.write(local, wav(pcm))
                    while (true) {
                        val count = stream.read(samples, samples.size)
                        if (count == 0) break
                        decoded.write(samples, 0, count)
                    }
                    assertContentEquals(pcm, decoded.toByteArray())
                }
            }
            assertEquals(1, requests.get())
        } finally {
            server.stop(0)
            deleteFixture(local)
        }
    }

    @Test
    fun `removing embedded lyrics works while Windows FFmpeg holds the FLAC`() {
        if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) return
        val directory = Files.createTempDirectory("pixelplayer-audio-")
        val file = directory.resolve("playing.flac")
        val writing = CountDownLatch(1)
        val releaseOutput = CountDownLatch(1)
        val output = object : PcmOutput {
            override val playedFrames = 0L
            override fun start() = Unit
            override fun pause() = Unit
            override fun close() = Unit
            override fun write(buffer: ByteArray, count: Int) {
                writing.countDown()
                check(releaseOutput.await(10, TimeUnit.SECONDS))
            }
        }
        try {
            val encoder = ProcessBuilder(
                Loader.load(ffmpeg::class.java), "-loglevel", "error", "-f", "lavfi", "-i", "anullsrc",
                "-t", "20", file.toString(),
            ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            try {
                assertTrue(encoder.waitFor(5, TimeUnit.SECONDS))
                assertEquals(0, encoder.exitValue())
            } finally {
                if (encoder.isAlive) encoder.destroyForcibly()
            }
            AudioEngine(FfmpegDecoder()) { output }.use { engine ->
                MusicLibrary(directory.resolve("profile"), engine::replaceAudioFile).use { library ->
                    val track = library.readTrack(file)
                    library.embedLyrics(track, "Embedded lyric")
                    engine.play(track.path, 2_000)
                    try {
                        assertTrue(writing.await(5, TimeUnit.SECONDS))
                        library.removeLyrics(track, setOf(LyricsLocation.AUDIO_FILE))
                        assertNull(library.lyrics(track))
                        assertEquals(track.path, engine.state.value.source)
                        assertEquals(2_000L, engine.state.value.positionMs)
                        assertTrue(engine.state.value.playing)
                    } finally {
                        releaseOutput.countDown()
                    }
                }
            }
        } finally {
            Files.walk(directory).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach(::deleteFixture)
            }
        }
    }

    private fun wav(pcm: ByteArray): ByteArray = ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN)
        .put("RIFF".toByteArray()).putInt(36 + pcm.size)
        .put("WAVEfmt ".toByteArray()).putInt(16)
        .putShort(1).putShort(PCM_CHANNELS.toShort()).putInt(PCM_RATE)
        .putInt(PCM_RATE * PCM_FRAME_BYTES).putShort(PCM_FRAME_BYTES.toShort()).putShort(16)
        .put("data".toByteArray()).putInt(pcm.size).put(pcm).array()

    private fun deleteFixture(file: Path) {
        repeat(5) {
            try {
                Files.deleteIfExists(file)
                return
            } catch (_: FileSystemException) {
                // Windows scanners can briefly retain a newly created media fixture.
                Thread.sleep(100)
            }
        }
        assertTrue(Files.deleteIfExists(file))
    }

    @Test fun changingTempoAltersOutputLengthWithoutChangingSourceDuration() {
        val file = Files.createTempFile("toneshelf-tempo-", ".wav")
        try {
            Files.write(file, wav(ByteArray(PCM_RATE * PCM_FRAME_BYTES * 2)))
            DecodeResources().use { resources ->
                resources.tempo = 2f
                FfmpegDecoder().open(file.toString(), 0, resources).use { audio ->
                    val buffer = ByteArray(4096)
                    var size = 0
                    while (true) {
                        val bytes = audio.read(buffer, buffer.size)
                        if (bytes <= 0) break
                        size += bytes
                    }
                    check(audio.durationMs in 1950..2050)
                    check(size / PCM_FRAME_BYTES in 44_000..52_000)
                }
            }
        } finally { deleteFixture(file) }
    }

}
