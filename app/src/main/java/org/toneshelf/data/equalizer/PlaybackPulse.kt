package org.toneshelf.data.equalizer

import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** Read-only metering. No microphone, allocation or suspension on the render thread. */
internal class PlaybackPulse {
    companion object {
        val observers = AtomicInteger()
        @Volatile private var output: PlaybackPulse? = null
        fun current(): PlaybackPulse? = output?.takeIf {
            System.nanoTime() - it.publishedAt in 0L..300_000_000L
        }
    }

    private val times = LongArray(192)
    private val lows = FloatArray(times.size)
    private val mids = FloatArray(times.size)
    private val highs = FloatArray(times.size)
    private var start = 0
    private var end = 0
    private var smooth = 0f
    private var previous = 0f
    private var count = 0
    private var lo = 0f
    private var mid = 0f
    private var hi = 0f
    private var stamp = 0L
    @Volatile private var publishedAt = 0L
    @Volatile var bass = 0f
        private set
    @Volatile var body = 0f
        private set
    @Volatile var treble = 0f
        private set

    fun reset() {
        start = 0
        end = 0
        count = 0
        lo = 0f
        mid = 0f
        hi = 0f
        previous = 0f
        smooth = 0f
        bass = 0f
        body = 0f
        treble = 0f
        publishedAt = 0L
    }

    private fun read(input: ByteBuffer, p: Int, bytes: Int, float: Boolean, bigEndian: Boolean): Float {
        val v = when {
            float && bytes == 4 -> input.getFloat(p)
            float && bytes == 8 -> input.getDouble(p).toFloat()
            bytes == 1 -> ((input[p].toInt() and 255) - 128) / 128f
            else -> {
                val high = if (bigEndian) p else p + bytes - 1
                (input[high].toInt() * 256 + (input[if (bigEndian) high + 1 else high - 1].toInt() and 255)) / 32768f
            }
        }
        return if (v.isFinite()) v.coerceIn(-1f, 1f) else 0f
    }

    fun sample(
        input: ByteBuffer, ptsUs: Long, rate: Int, channels: Int, bytes: Int,
        float: Boolean, bigEndian: Boolean
    ) {
        if (rate <= 0 || bytes <= 0 || channels <= 0 || ptsUs < 0L) return
        val stride = channels * bytes
        val frames = input.remaining() / stride
        val step = (rate / 12000).coerceAtLeast(1)
        val window = (rate / step / 80).coerceAtLeast(1)
        val alpha = (1.0 - exp(-1005.3 * step / rate)).toFloat()
        val base = input.position()
        var i = 0
        while (i < frames) {
            val p = base + stride * i
            val left = read(input, p, bytes, float, bigEndian)
            val x = if (channels == 1) left else (left + read(input, p + bytes, bytes, float, bigEndian)) * .5f
            if (count == 0) stamp = ptsUs + i * 1_000_000L / rate
            smooth += (x - smooth) * alpha
            lo += smooth * smooth
            mid += (x - smooth) * (x - smooth)
            hi += abs(x - previous)
            previous = x
            if (++count == window) {
                times[end] = stamp
                lows[end] = sqrt(lo / count)
                mids[end] = sqrt(mid / count)
                highs[end] = hi / count
                end = (end + 1) % times.size
                if (start == end) start = (start + 1) % times.size
                count = 0
                lo = 0f
                mid = 0f
                hi = 0f
            }
            i += step
        }
    }

    // Decoders can run well ahead of the DAC. Release only bins that reached the playback head.
    fun present(positionUs: Long) {
        if (positionUs < 0L || start == end || times[start] > positionUs) return
        do {
            val i = start
            start = (start + 1) % times.size
            if (positionUs - times[i] > 120_000L) continue
            bass = (lows[i] * 4.5f).coerceAtMost(1f)
            body = (mids[i] * 4f).coerceAtMost(1f)
            treble = (highs[i] * 9f).coerceAtMost(1f)
            publishedAt = System.nanoTime()
            output = this
        } while (start != end && times[start] <= positionUs)
    }
}
