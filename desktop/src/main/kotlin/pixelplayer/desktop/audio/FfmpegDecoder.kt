package pixelplayer.desktop.audio

import pixelplayer.desktop.i18n.tr

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import org.bytedeco.ffmpeg.ffmpeg
import org.bytedeco.ffmpeg.ffprobe
import org.bytedeco.javacpp.Loader
import kotlin.math.roundToLong

internal fun interface DecoderFactory {
    fun open(source: String, startMs: Long, resources: DecodeResources): PcmStream
}

internal interface PcmStream : AutoCloseable {
    val durationMs: Long
    fun read(buffer: ByteArray, limit: Int): Int
}

/** Terminates blocking native reads when a user changes tracks or seeks. */
internal class DecodeResources : AutoCloseable {
    private val processes = mutableSetOf<Process>()
    private var closed = false

    @Synchronized
    fun start(builder: ProcessBuilder): Process {
        if (closed) throw InterruptedException()
        return builder.start().also(processes::add)
    }

    @Synchronized
    fun remove(process: Process) {
        processes.remove(process)
    }

    @Synchronized
    override fun close() {
        terminate()
    }

    @Synchronized
    fun terminate(): List<Process> {
        if (closed) return emptyList()
        closed = true
        val running = processes.toList()
        running.forEach(Process::destroyForcibly)
        processes.clear()
        return running
    }
}

internal class FfmpegDecoder : DecoderFactory {
    private val decoderPath by lazy { Loader.load(ffmpeg::class.java) }
    private val probePath by lazy { Loader.load(ffprobe::class.java) }
    private val durations = object : LinkedHashMap<String, Long>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>): Boolean = size > 128
    }

    override fun open(source: String, startMs: Long, resources: DecodeResources): PcmStream {
        val isNetwork = source.startsWith("https://", true) || source.startsWith("http://", true)
        val input = if (isNetwork) source else try {
            Path.of(source).toAbsolutePath().normalize().also {
                if (!Files.isRegularFile(it)) throw IOException(tr("Аудиофайл больше не существует."))
            }.toString()
        } catch (_: IllegalArgumentException) {
            throw IOException(tr("Неверный путь к аудиофайлу."))
        }
        val inputOptions = if (isNetwork) {
            listOf("-protocol_whitelist", "http,https,tcp,tls,crypto", "-rw_timeout", "8000000") +
                if (input.startsWith("https://", true)) listOf("-tls_verify", "1") else emptyList()
        } else listOf("-protocol_whitelist", "file")
        val duration = synchronized(durations) { durations[input] } ?: probe(input, inputOptions, resources).also {
            if (it > 0) synchronized(durations) { durations[input] = it }
        }

        val command = buildList {
            addAll(listOf(decoderPath, "-nostdin", "-hide_banner", "-loglevel", "error"))
            addAll(inputOptions)
            if (startMs > 0) addAll(listOf("-ss", "${startMs / 1000}.${(startMs % 1000).toString().padStart(3, '0')}"))
            addAll(listOf("-i", input, "-map", "0:a:0", "-vn", "-sn", "-dn", "-ac", "$PCM_CHANNELS",
                "-ar", "$PCM_RATE", "-c:a", "pcm_s16le", "-f", "s16le", "pipe:1"))
        }
        val process = resources.start(ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD))
        return ProcessPcm(duration, process, resources)
    }

    private fun probe(input: String, options: List<String>, resources: DecodeResources): Long {
        val process = resources.start(ProcessBuilder(
            listOf(probePath, "-hide_banner", "-v", "error") + options +
                listOf("-select_streams", "a:0", "-show_entries", "format=duration", "-of", "csv=p=0", "-i", input),
        ).redirectError(ProcessBuilder.Redirect.DISCARD))
        try {
            if (!process.waitFor(9, TimeUnit.SECONDS) || process.exitValue() != 0) return 0
            return process.inputStream.bufferedReader().use { it.readLine() }
                ?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }?.times(1000)?.roundToLong() ?: 0
        } finally {
            if (process.isAlive) process.destroyForcibly()
            resources.remove(process)
        }
    }

    private class ProcessPcm(
        override val durationMs: Long,
        private val process: Process,
        private val resources: DecodeResources,
    ) : PcmStream {
        private val stream = process.inputStream.buffered()

        override fun read(buffer: ByteArray, limit: Int): Int {
            val count = stream.readNBytes(buffer, 0, limit)
            if (count == 0) {
                if (!process.waitFor(2, TimeUnit.SECONDS) || process.exitValue() != 0) {
                    throw IOException(tr("FFmpeg не смог декодировать аудио."))
                }
            }
            return count - count % PCM_FRAME_BYTES
        }

        override fun close() {
            if (process.isAlive) process.destroyForcibly()
            try {
                // Windows keeps the source file open until the native process has exited.
                process.waitFor(2, TimeUnit.SECONDS)
            } finally {
                resources.remove(process)
                stream.close()
            }
        }
    }
}
