package pixelplayer.desktop.audio

import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaybackAnalysisTest {
    private fun tone(hz: Int) = ByteArray(PCM_CHUNK_BYTES).also { pcm ->
        for (i in 0 until PCM_CHUNK_FRAMES) {
            val value = (sin(2 * PI * i * hz / PCM_RATE) * 14500).toInt()
            putSample(pcm, i * 4, value)
            putSample(pcm, i * 4 + 2, -value)
        }
    }

    @Test fun meterFollowsDeviceTimeAndResetsAfterSeek() {
        val meter = SoundMeter("test")
        val bass = tone(100)
        val high = tone(9000)
        meter.accept(ByteArray(PCM_CHUNK_BYTES), PCM_CHUNK_BYTES, 0)
        repeat(40) { meter.accept(bass, bass.size, 10L + it * 10) }
        assertEquals(0f, meter.at(5).beat)
        assertTrue(meter.at(15).beat > meter.at(400).beat)
        assertTrue(meter.at(15).bass > meter.at(15).high)
        meter.accept(high, high.size, 9000L)
        assertTrue(meter.at(9000).high > meter.at(9000).bass)
        assertEquals(SoundMeter.Silent, meter.at(30))
    }

    @Test fun streamFillsOnlyHeardPartsEvenAfterBackwardSeek() {
        val peaks = TrackPeaks("test", 2000)
        val pcm = tone(500)
        peaks.accept(pcm, pcm.size, PCM_RATE.toLong())
        val first = peaks.snapshot()!!
        assertNull(peaks.snapshot())
        peaks.accept(pcm, pcm.size, 0)
        val next = peaks.snapshot()!!
        assertEquals(0f, first[0])
        assertTrue(next[0] > 0 && next[next.size / 2] > 0)
        assertEquals(0f, next.last())
    }
}
