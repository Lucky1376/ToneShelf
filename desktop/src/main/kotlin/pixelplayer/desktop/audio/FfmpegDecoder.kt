package pixelplayer.desktop.audio

import pixelplayer.desktop.i18n.tr

import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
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
    var tempo: Float = 1f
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

internal class FfmpegDecoder(
    private val allowSequentialSeek: (String) -> Boolean = { false },
    private val serverDurationMs: (String) -> Long? = { null },
    private val resolveNetworkInput: (String) -> String = { it },
) : DecoderFactory {
    private val decoderPath by lazy { Loader.load(ffmpeg::class.java) }
    private val probePath by lazy { Loader.load(ffprobe::class.java) }
    private val durations = object : LinkedHashMap<String, Long>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>): Boolean = size > 128
    }

    override fun open(source: String, startMs: Long, resources: DecodeResources): PcmStream {
        val cue = org.toneshelf.data.cue.cueRegion(source)
        val input = resolveInput(cue?.image ?: source)
        val isNetwork = input.isNetworkAudio()
        val serverDuration = if (isNetwork) serverDurationMs(source) else null
        val duration = cue?.duration ?: serverDuration?.takeIf { it > 0 } ?: synchronized(durations) { durations[input] }
            ?: probe(input, inputOptions(input, serverDuration != null), resources).also {
                if (it > 0) synchronized(durations) { durations[input] = it }
            }

        fun start(positionMs: Long, playbackInput: String = input, sequential: Boolean = false): ProcessPcm {
            val serverStream = playbackInput.isNetworkAudio() && serverDuration != null
            fun seconds(value: Long) = (value / 1000).toString() + "." + (value % 1000).toString().padStart(3, '0')
            val start = if (cue == null) positionMs else cue.startMs + positionMs.coerceIn(0, duration)
            val offset = listOf("-ss", seconds(start))
            val command = buildList {
                addAll(listOf(decoderPath, "-nostdin", "-hide_banner", "-loglevel", "error"))
                // FFmpeg can return success after an HTTP read error if it decoded some audio.
                if (serverStream) add("-xerror")
                addAll(inputOptions(playbackInput, serverStream))
                if (sequential) addAll(listOf("-seekable", "0"))
                if (start > 0 && !sequential) addAll(offset)
                addAll(listOf("-i", playbackInput))
                if (sequential) addAll(offset)
                val filters = buildList {
                    if (cue != null) add("atrim=end=" + seconds((duration - positionMs).coerceAtLeast(0)))
                    if (!isNetwork && resources.tempo != 1f) add("atempo=" + resources.tempo.coerceIn(.5f, 2f))
                }
                if (filters.isNotEmpty()) addAll(listOf("-af", filters.joinToString(",")))
                addAll(listOf("-map", "0:a:0", "-vn", "-sn", "-dn", "-ac", "$PCM_CHANNELS",
                    "-ar", "$PCM_RATE", "-c:a", "pcm_s16le", "-f", "s16le", "pipe:1"))
            }
            val process = resources.start(ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD))
            return ProcessPcm(duration, process, resources)
        }
        val first = start(startMs)
        if (serverDuration != null) return recoverServerStream(first, startMs, duration) { positionMs ->
            val updated = resolveInput(source)
            start(positionMs, updated, sequential = positionMs > 0 && updated.isNetworkAudio())
        }
        if (!isNetwork || startMs <= 0 || (duration > 0 && startMs >= duration) || !allowSequentialSeek(source)) return first

        return object : PcmStream {
            override val durationMs = duration
            private var stream = first
            private var checkSeek = true

            override fun read(buffer: ByteArray, limit: Int): Int {
                if (!checkSeek) return stream.read(buffer, limit)
                checkSeek = false
                val count = try {
                    stream.read(buffer, limit)
                } catch (_: IOException) {
                    0
                }
                if (count > 0) return count
                // Some media servers serve the file from byte zero but reject FFmpeg's seek request.
                stream.close()
                stream = start(startMs, sequential = true)
                return stream.read(buffer, limit)
            }

            override fun close() = stream.close()
        }
    }

    private fun resolveInput(source: String): String {
        val resolved = if (source.isNetworkAudio()) resolveNetworkInput(source) else source
        if (resolved.isNetworkAudio()) return resolved
        return try {
            Path.of(resolved).toAbsolutePath().normalize().also {
                if (!Files.isRegularFile(it)) throw IOException(tr("Аудиофайл больше не существует."))
            }.toString()
        } catch (_: IllegalArgumentException) {
            throw IOException(tr("Неверный путь к аудиофайлу."))
        }
    }

    private fun inputOptions(input: String, serverStream: Boolean): List<String> {
        if (!input.isNetworkAudio()) return listOf("-protocol_whitelist", "file")
        return buildList {
            addAll(listOf("-protocol_whitelist", "http,https,tcp,tls,crypto", "-rw_timeout", "8000000"))
            if (serverStream) addAll(listOf(
                "-reconnect", "1", "-reconnect_on_network_error", "1", "-reconnect_on_http_error", "408,429,5xx",
                "-reconnect_max_retries", "2", "-reconnect_delay_max", "2", "-reconnect_delay_total_max", "4",
            ))
            if (input.startsWith("https://", true)) {
                val host = URI(input).host ?: throw IOException("Missing media hostname")
                addAll(listOf("-tls_verify", "1", "-verifyhost", host, "-ca_file", tlsAuthorities.toString()))
            }
        }
    }

    private fun recoverServerStream(first: PcmStream, startMs: Long, expectedMs: Long, reopen: (Long) -> PcmStream): PcmStream =
        object : PcmStream {
            override val durationMs = first.durationMs
            private var stream = first
            private var frames = 0L
            private var retried = false

            override fun read(buffer: ByteArray, limit: Int): Int {
                while (true) {
                    val positionMs = startMs + frames * 1000 / PCM_RATE
                    val failure = try {
                        val count = stream.read(buffer, limit)
                        if (count > 0) {
                            frames += count / PCM_FRAME_BYTES
                            return count
                        }
                        // Catalog durations are often rounded to whole seconds.
                        if (expectedMs == 0L || positionMs >= expectedMs - 1_000) return 0
                        IOException(tr("Сервер прервал поток до конца трека."))
                    } catch (e: IOException) {
                        e
                    }
                    if (retried) throw failure
                    retried = true
                    stream.close()
                    stream = reopen(positionMs)
                }
            }

            override fun close() = stream.close()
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

// The bundled FFmpeg uses OpenSSL and needs the same trust anchors as the Java downloader.
private val tlsAuthorities: Path by lazy {
    val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
        init(null as KeyStore?)
    }
    val certificates = trust.trustManagers.filterIsInstance<X509TrustManager>().flatMap { it.acceptedIssuers.asList() }
    if (certificates.isEmpty()) throw IOException("No trusted media certificates are available")
    val base64 = Base64.getMimeEncoder(64, byteArrayOf(10))
    val pem = certificates.joinToString("\n", postfix = "\n") {
        "-----BEGIN CERTIFICATE-----\n${base64.encodeToString(it.encoded)}\n-----END CERTIFICATE-----"
    }
    val file = Files.createTempFile("toneshelf-ca-", ".pem")
    file.toFile().deleteOnExit()
    Files.writeString(file, pem)
}
