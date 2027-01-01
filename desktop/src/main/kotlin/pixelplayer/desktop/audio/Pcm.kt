package pixelplayer.desktop.audio

import pixelplayer.desktop.i18n.tr

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import kotlin.math.roundToInt

internal const val PCM_RATE = 48_000
internal const val PCM_CHANNELS = 2
internal const val PCM_FRAME_BYTES = PCM_CHANNELS * 2
internal const val PCM_CHUNK_FRAMES = 480
internal const val PCM_CHUNK_BYTES = PCM_CHUNK_FRAMES * PCM_FRAME_BYTES

internal interface PcmOutput : AutoCloseable {
    val deviceId: String? get() = null
    val exclusive: Boolean get() = false
    val exclusiveFailure: ExclusiveOutputFailure? get() = null
    val playedFrames: Long
    fun start()
    fun pause()
    fun write(buffer: ByteArray, count: Int)
}

internal class JavaSoundOutput : PcmOutput {
    private val format = AudioFormat(PCM_RATE.toFloat(), 16, PCM_CHANNELS, true, false)
    private val line: SourceDataLine = AudioSystem.getSourceDataLine(format).also {
        // Keep enough PCM beside the Windows audio device to absorb delays in the writer thread.
        it.open(format, PCM_CHUNK_BYTES * 22)
    }
    private val scheduling = WindowsAudioScheduling.register()
    private var submittedFrames = 0L
    private var lastPlayedFrame = 0L

    override val playedFrames: Long
        get() {
            // DirectSound can report a backward cursor jump after the device buffer runs dry.
            lastPlayedFrame = maxOf(lastPlayedFrame, minOf(line.longFramePosition, submittedFrames))
            return lastPlayedFrame
        }
    override fun start() = line.start()
    override fun pause() = line.stop()

    override fun write(buffer: ByteArray, count: Int) {
        var offset = 0
        while (offset < count) {
            val written = line.write(buffer, offset, count - offset)
            check(written > 0) { tr("Аудиоустройство перестало принимать звук.") }
            offset += written
            submittedFrames += written / PCM_FRAME_BYTES
        }
    }

    override fun close() {
        try {
            line.stop()
            line.flush()
            line.close()
        } finally {
            scheduling?.close()
        }
    }
}

internal fun readSample(buffer: ByteArray, offset: Int): Int =
    (buffer[offset].toInt() and 0xff) or (buffer[offset + 1].toInt() shl 8)

internal fun putSample(buffer: ByteArray, offset: Int, value: Int) {
    buffer[offset] = value.toByte()
    buffer[offset + 1] = (value shr 8).toByte()
}

internal fun mixPcm(output: ByteArray, incoming: ByteArray, count: Int, offsetFrames: Long, fadeFrames: Long) {
    val lastFrame = (fadeFrames - 1).coerceAtLeast(1)
    for (offset in 0 until count step PCM_FRAME_BYTES) {
        val amount = ((offsetFrames + offset / PCM_FRAME_BYTES).toDouble() / lastFrame).coerceIn(0.0, 1.0)
        for (channel in 0 until PCM_CHANNELS) {
            val index = offset + 2 * channel
            val sample = readSample(output, index) * (1.0 - amount) + readSample(incoming, index) * amount
            putSample(output, index, sample.roundToInt())
        }
    }
}

internal class PcmProcessor {
    private val equalizer = EqualizerDsp().apply { configure(PCM_RATE, PCM_CHANNELS) }
    private val samples = DoubleArray(PCM_CHUNK_FRAMES * PCM_CHANNELS)
    private var volume = 1f

    fun prepare(initialVolume: Float) {
        volume = initialVolume
        equalizer.reset()
    }

    fun apply(buffer: ByteArray, count: Int, requestedVolume: Float, effects: AudioEffectsSettings) {
        equalizer.update(effects)
        val useEqualizer = !equalizer.isBypassed
        if (!useEqualizer && volume == 1f && requestedVolume == 1f) return

        if (useEqualizer) {
            for (i in 0 until count / 2) samples[i] = readSample(buffer, i * 2) / 32_768.0
            equalizer.process(samples, count / PCM_FRAME_BYTES)
        }

        val frames = count / PCM_FRAME_BYTES
        val step = (requestedVolume - volume) / frames
        for (frame in 0 until frames) {
            volume += step
            for (ch in 0 until PCM_CHANNELS) {
                val i = frame * PCM_CHANNELS + ch
                val sample = if (useEqualizer) samples[i] * 32_768.0 else readSample(buffer, i * 2).toDouble()
                putSample(buffer, i * 2, (sample * volume).roundToInt().coerceIn(-32_768, 32_767))
            }
        }
        volume = requestedVolume
    }
}

internal fun rampGain(gain: Float, playing: Boolean, durationMs: Int, frames: Int): Float {
    if (durationMs <= 0) return if (playing) 1f else 0f
    val change = frames * 1000f / (PCM_RATE * durationMs)
    return (gain + if (playing) change else -change).coerceIn(0f, 1f)
}
