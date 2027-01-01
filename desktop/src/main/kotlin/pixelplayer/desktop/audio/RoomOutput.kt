package pixelplayer.desktop.audio

import kotlin.math.floor
import kotlin.math.roundToInt

// Only the room decoder uses this output. Its clock counts input frames, while
// the hardware consumes the slightly shorter or longer interpolated buffer.
internal class RoomOutput(private val sink: PcmOutput, private val speed: () -> Float) : PcmOutput by sink {
    private var ratio = 1.0
    private var phase = 0.0
    private var adjustment = 0L
    private var previous = 0L
    private val last = IntArray(PCM_CHANNELS)
    private val output = ByteArray((PCM_CHUNK_FRAMES + 16) * PCM_FRAME_BYTES)

    override val playedFrames: Long get() {
        previous = maxOf(previous, sink.playedFrames + adjustment)
        return previous
    }

    override fun write(buffer: ByteArray, count: Int) {
        if (count == 0) return
        val frames = count / PCM_FRAME_BYTES
        val target = speed().toDouble().coerceIn(.985, 1.015)
        ratio += (target - ratio).coerceIn(-.00025, .00025)
        if (ratio == 1.0) {
            phase = 0.0
            sink.write(buffer, count)
        } else {
            var bytes = 0
            while (phase <= frames - 1) {
                val left = floor(phase).toInt()
                val fraction = phase - left
                for (ch in last.indices) {
                    val a = if (left < 0) last[ch] else readSample(buffer, left*PCM_FRAME_BYTES + 2*ch)
                    val b = if (left + 1 == frames) a else readSample(buffer, (left+1)*PCM_FRAME_BYTES + 2*ch)
                    putSample(output, bytes, (a + (b - a) * fraction).roundToInt())
                    bytes += 2
                }
                phase += ratio
            }
            phase -= frames
            if (bytes > 0) sink.write(output, bytes)
            adjustment += frames - bytes / PCM_FRAME_BYTES
        }
        for (ch in last.indices) last[ch] = readSample(buffer, count-PCM_FRAME_BYTES + ch*2)
    }
}
