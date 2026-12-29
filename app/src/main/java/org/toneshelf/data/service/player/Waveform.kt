package org.toneshelf.data.service.player

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.collection.LruCache
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.toneshelf.data.model.Song

/** A bounded peak envelope. Decoding only runs when a local waveform is actually visible. */
internal object Waveform {
    private const val BINS = 640
    private val decoder = Mutex()
    private val memory = LruCache<String, FloatArray>(24)

    private fun cacheKey(song: Song) =
        "${song.id}:${song.contentUriString}:${song.path}:${song.duration}:${song.dateModified}"

    fun cached(song: Song): FloatArray? = memory.get(cacheKey(song))

    private fun ByteArray.levels() = FloatArray(size) { (this[it].toInt() and 255) / 255f }

    suspend fun load(context: Context, song: Song, preview: (FloatArray) -> Unit): FloatArray? = withContext(Dispatchers.IO) {
        if (song.duration !in 1L..7_200_000L) return@withContext null
        val key = cacheKey(song)
        memory.get(key)?.let { return@withContext it }
        val content = Uri.parse(song.contentUriString)
        val sources = buildList {
            if (content.scheme == "file" || content.scheme == "content" && content.authority in setOf(
                    "media", "com.android.providers.media.documents", "com.android.externalstorage.documents",
                )) add(content)
            if (song.path.startsWith("/") && File(song.path).isFile) add(Uri.fromFile(File(song.path)))
        }.distinct()
        if (sources.isEmpty()) return@withContext null
        decoder.withLock {
            memory.get(key)?.let { return@withLock it }
            try {
                val dir = File(context.cacheDir, "waveforms")
                val files = sources.map { uri ->
                    val identity = "2:${song.id}:$uri:${song.duration}:${song.dateModified}"
                    File(dir, UUID.nameUUIDFromBytes(identity.toByteArray()).toString())
                }
                val data = files.firstOrNull { it.length() == BINS.toLong() }?.readBytes() ?: run {
                    val result = sources.firstNotNullOfOrNull { uri ->
                        try {
                            analyze(context, uri, song.duration, preview)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    } ?: return@withLock null
                    if (dir.isDirectory || dir.mkdirs()) {
                        runCatching { files.first().writeBytes(result) }
                    }
                    result
                }
                if (data.size != BINS) null
                else data.levels().also { memory.put(key, it) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
        }
    }

    private suspend fun analyze(
        context: Context, uri: Uri, durationMs: Long, preview: (FloatArray) -> Unit
    ): ByteArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val index = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            val format = extractor.getTrackFormat(index)
            extractor.selectTrack(index)
            val instance = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME) ?: return null)
            codec = instance
            instance.configure(format,null,null,0)
            instance.start()
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            val info = MediaCodec.BufferInfo()
            val bins = FloatArray(BINS)
            val energy = DoubleArray(BINS)
            val counts = IntArray(BINS)
            var eos = false
            var emptyPolls = 0
            val zero = extractor.sampleTime.coerceAtLeast(0L)
            val started = android.os.SystemClock.elapsedRealtime()
            var nextPreview = started + 65L
            while (true) {
                currentCoroutineContext().ensureActive()
                val now = android.os.SystemClock.elapsedRealtime()
                if (emptyPolls > 250 || now - started > 60_000L) return null
                // Keep the decoder fed instead of waiting for a single output after every input.
                var queued = 0
                while (!eos && queued < 8) {
                    val input = instance.dequeueInputBuffer(0)
                    if (input < 0) break
                    val buffer = instance.getInputBuffer(input) ?: return null
                    val bytes = extractor.readSampleData(buffer, 0)
                    if (bytes < 0) {
                        instance.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        eos = true
                    } else {
                        instance.queueInputBuffer(input, 0, bytes, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                    queued++
                }
                val output = instance.dequeueOutputBuffer(info, if (queued > 0) 0L else 4_000L)
                when {
                    output >= 0 -> {
                        emptyPolls = 0
                        val pcm = instance.getOutputBuffer(output)
                        if (pcm != null && info.size > 0) {
                            if (rate <= 0 || channels <= 0 ||
                                encoding != AudioFormat.ENCODING_PCM_16BIT && encoding != AudioFormat.ENCODING_PCM_FLOAT) return null
                            accumulate(pcm.order(ByteOrder.nativeOrder()),info.offset,info.size,encoding==AudioFormat.ENCODING_PCM_FLOAT,
                                rate,channels,info.presentationTimeUs - zero,durationMs * 1000L,bins,energy,counts)
                        }
                        instance.releaseOutputBuffer(output,false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                        // Only the final envelope goes to disk or memory. Previews never outlive this request.
                        if (now >= nextPreview) {
                            envelope(bins, energy, counts)?.let { preview(it.levels()) }
                            nextPreview = now + 120L
                        }
                    }
                    output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val actual = instance.outputFormat
                        rate = actual.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = actual.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        encoding = actual.getInteger(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_16BIT)
                    }
                    else -> if (queued == 0) emptyPolls++
                }
            }
            return envelope(bins, energy, counts)
        } finally {
            try { codec?.release() } finally { extractor.release() }
        }
    }

    // Keep transients, but retain the variation in loud masters whose peaks all hit the limiter.
    internal fun envelope(peaks: FloatArray, energy: DoubleArray, counts: IntArray): ByteArray? {
        val peak = peaks.maxOrNull()?.takeIf { it > 0f } ?: return null
        val rms = FloatArray(peaks.size) { sqrt(energy[it] / counts[it].coerceAtLeast(1)).toFloat() }
        val loudest = rms.maxOrNull()?.takeIf { it > 0f } ?: return null
        return ByteArray(peaks.size) {
            ((.24f * peaks[it] / peak + .76f * rms[it] / loudest) * 255f).roundToInt().toByte()
        }
    }

    internal fun accumulate(
        pcm: ByteBuffer, offset: Int, bytes: Int, floating: Boolean, rate: Int, channels: Int,
        startUs: Long, lengthUs: Long, bins: FloatArray, energy: DoubleArray, counts: IntArray
    ) {
        val size = if (floating) 4 else 2
        val frames = bytes / (size * channels)
        var frame = 0
        while (frame < frames) {
            val t = (startUs + frame * 1_000_000L / rate).coerceAtLeast(0)
            if (t >= lengthUs) break
            val index = (t * bins.size / lengthUs).toInt()
            val endUs = (index + 1L) * lengthUs / bins.size
            val until = min(frames.toLong(), (endUs - startUs) * rate / 1_000_000L).toInt().coerceAtLeast(frame+1)
            var max = bins[index]
            var power = 0.0
            var pos = offset + frame*channels*size
            val end = offset + until*channels*size
            while (pos < end) {
                val x = if (floating) abs(pcm.getFloat(pos)) else abs(pcm.getShort(pos).toInt()) / 32768f
                if (x.isFinite()) {
                    if (x > max) max = x
                    power += x.toDouble() * x
                }
                pos += size
            }
            bins[index] = max
            energy[index] += power
            counts[index] += (until - frame) * channels
            frame = until
        }
    }
}
