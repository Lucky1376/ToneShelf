package pixelplayer.desktop.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.bytedeco.ffmpeg.ffmpeg
import org.bytedeco.javacpp.Loader
import pixelplayer.desktop.library.LyricsLocation
import pixelplayer.desktop.library.MusicLibrary

class FfmpegDecoderTest {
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
}
