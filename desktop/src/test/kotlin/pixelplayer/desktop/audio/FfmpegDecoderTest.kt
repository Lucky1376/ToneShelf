package pixelplayer.desktop.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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
