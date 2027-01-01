package pixelplayer.desktop.audio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PcmTest {
    @Test
    fun `a linear crossfade reaches both original levels and does not clip`() {
        val first = ByteArray(PCM_FRAME_BYTES * 3)
        val second = ByteArray(first.size)
        for (i in first.indices step 2) {
            putSample(first, i, 30_000)
            putSample(second, i, -30_000)
        }
        mixPcm(first, second, first.size, 0, 3)
        assertEquals(30_000, readSample(first, 0))
        assertEquals(0, readSample(first, PCM_FRAME_BYTES))
        assertEquals(-30_000, readSample(first, PCM_FRAME_BYTES * 2))
    }

    @Test
    fun `master volume attenuates and can mute negative full scale samples`() {
        val pcm = ByteArray(PCM_FRAME_BYTES)
        putSample(pcm, 0, -32_768)
        putSample(pcm, 2, 32_767)
        val processor = PcmProcessor()
        processor.prepare(0.5f)
        processor.apply(pcm, pcm.size, 0.5f, AudioEffectsSettings())
        assertEquals(-16_384, readSample(pcm, 0))
        assertTrue(readSample(pcm, 2) in 16_383..16_384)
        processor.prepare(0f)
        processor.apply(pcm, pcm.size, 0f, AudioEffectsSettings())
        assertEquals(0, readSample(pcm, 0))
        assertEquals(0, readSample(pcm, 2))
    }

    @Test fun fadeEnvelopesAreIndependentAndZeroIsInstant() {
        check(rampGain(1f, false, 0, PCM_CHUNK_FRAMES) == 0f)
        check(rampGain(0f, true, 0, PCM_CHUNK_FRAMES) == 1f)
        check(rampGain(0f, true, 400, PCM_RATE / 5) == .5f)
        check(rampGain(.5f, false, 100, PCM_RATE / 5) == 0f)
    }

}
