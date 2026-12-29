package pixelplayer.desktop.audio

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.sqrt

internal data class SoundFrame(
    val timeMs: Long = -1,
    val bass: Float = 0f, val mid: Float = 0f, val high: Float = 0f, val beat: Float = 0f,
)

internal class SoundMeter(val source: String) {
    // The device buffers audio ahead of its cursor. Keep enough history for the audible frame.
    private val frames = AtomicReferenceArray<SoundFrame>(128)
    @Volatile private var head = -1
    private val low = FloatArray(2)
    private val middle = FloatArray(2)
    private var baseline = 0f
    private var last = Silent

    fun at(positionMs: Long): SoundFrame {
        val start = head
        if (start < 0) return Silent
        for (i in 0 until frames.length()) {
            val frame = frames.get((start - i) and 127) ?: break
            if (frame.timeMs <= positionMs) return if (positionMs - frame.timeMs < 180) frame else Silent
        }
        return Silent
    }

    fun accept(pcm: ByteArray, count: Int, timeMs: Long) {
        if (count < PCM_FRAME_BYTES) return
        if (timeMs - last.timeMs !in 0..30) {
            head = -1
            last = Silent
            baseline = 0f
            low.fill(0f)
            middle.fill(0f)
            for (i in 0 until frames.length()) frames.set(i, null)
        }
        var bass = 0f
        var mid = 0f
        var high = 0f
        for (i in 0 until count step 2) {
            val channel = (i / 2) and 1
            val v = readSample(pcm, i) / 32768f
            // One-pole crossovers at roughly 160 Hz and 2 kHz, independent stereo channels.
            low[channel] += .021f * (v - low[channel])
            middle[channel] += .23f * (v - middle[channel])
            val m = middle[channel] - low[channel]
            val h = v - middle[channel]
            bass += low[channel] * low[channel]
            mid += m * m
            high += h * h
        }
        fun level(power: Float, gain: Float) = (sqrt(power * 2f / count) * gain).coerceIn(0f, 1f)
        val energy = level(bass, 3.2f)
        val hit = ((energy - baseline * 1.24f - .035f) * 2.4f).coerceIn(0f, 1f)
        baseline += (energy - baseline) * .045f
        last = SoundFrame(timeMs, maxOf(energy, last.bass * .9f), maxOf(level(mid, 4f), last.mid * .89f),
            maxOf(level(high, 6f), last.high * .85f), maxOf(hit, last.beat * .92f))
        val next = (head + 1) and 127
        frames.set(next, last)
        head = next
    }

    companion object { val Silent = SoundFrame() }
}

internal class TrackPeaks(val source: String, durationMs: Long) {
    private val peaks = FloatArray(960)
    private val frames = durationMs.coerceIn(1L, Long.MAX_VALUE / PCM_RATE) * (PCM_RATE / 1000)
    @Volatile private var changed = false

    // Aggregate 10 ms RMS windows. The output worker never waits for the UI or disk.
    fun accept(pcm: ByteArray, count: Int, startFrame: Long) {
        for (start in 0 until count step PCM_CHUNK_BYTES) {
            val end = minOf(start + PCM_CHUNK_BYTES, count)
            val first = startFrame + start / PCM_FRAME_BYTES
            val last = first + (end - start) / PCM_FRAME_BYTES - 1
            val from = (first.coerceIn(0, frames - 1) * peaks.size / frames).toInt()
            val to = (last.coerceIn(0, frames - 1) * peaks.size / frames).toInt()
            var power = 0f
            for (i in start until end step 2) {
                val sample = readSample(pcm, i) / 32768f
                power += sample * sample
            }
            val level = sqrt(power * 2 / (end - start))
            for (index in from..to) peaks[index] = maxOf(peaks[index], 4 * level / (1 + 3 * level))
        }
        changed = true
    }

    fun snapshot(): FloatArray? {
        if (!changed) return null
        changed = false
        return peaks.copyOf()
    }

    suspend fun scanFile(file: String): FloatArray? {
        require(!file.isNetworkAudio())
        DecodeResources().use { resources ->
            FfmpegDecoder().open(file, 0, resources).use { audio ->
                val buffer = ByteArray(PCM_CHUNK_BYTES * 32)
                var frame = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = audio.read(buffer, buffer.size)
                    if (count <= 0) break
                    accept(buffer, count, frame)
                    frame += count / PCM_FRAME_BYTES
                }
                return snapshot()
            }
        }
    }
}
