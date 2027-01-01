package pixelplayer.desktop.library

import org.toneshelf.data.chapters.MAX_CHAPTERS
import org.toneshelf.data.chapters.SongChapter
import org.toneshelf.data.chapters.usableChapters
import org.bytedeco.ffmpeg.avcodec.AVCodec
import org.bytedeco.ffmpeg.avformat.AVFormatContext
import org.bytedeco.ffmpeg.avutil.AVDictionary
import org.bytedeco.ffmpeg.global.avcodec.avcodec_get_name
import org.bytedeco.ffmpeg.global.avformat.AV_DISPOSITION_ATTACHED_PIC
import org.bytedeco.ffmpeg.global.avformat.av_find_best_stream
import org.bytedeco.ffmpeg.global.avformat.avformat_close_input
import org.bytedeco.ffmpeg.global.avformat.avformat_find_stream_info
import org.bytedeco.ffmpeg.global.avformat.avformat_open_input
import org.bytedeco.ffmpeg.global.avutil.AVMEDIA_TYPE_AUDIO
import org.bytedeco.ffmpeg.global.avutil.av_dict_free
import org.bytedeco.ffmpeg.global.avutil.av_dict_get
import org.bytedeco.ffmpeg.global.avutil.av_dict_set
import org.bytedeco.javacpp.BytePointer
import org.bytedeco.javacpp.Pointer
import java.nio.file.Path
import java.nio.file.Files
import kotlin.io.path.nameWithoutExtension
import kotlin.math.roundToLong
import pixelplayer.desktop.SongFileInfo

internal data class ProbedAudio(val track: Track, val lyrics: String?)

private inline fun <T> withMediaInput(file: Path, read: (AVFormatContext) -> T?): T? = runCatching {
    val context = AVFormatContext(null as Pointer?)
    val options = AVDictionary(null as Pointer?)
    try {
        av_dict_set(options, "protocol_whitelist", "file", 0)
        av_dict_set(options, "format_whitelist", "aac,aiff,ape,asf,flac,mov,mp4,m4a,3gp,3g2,mj2,mp3,ogg,wav,wv", 0)
        val opened = BytePointer(file.toString(), Charsets.UTF_8).use {
            avformat_open_input(context, it, null, options)
        }
        if (opened < 0) return null
        read(context)
    } finally {
        av_dict_free(options)
        if (!context.isNull) avformat_close_input(context)
    }
}.getOrNull()

internal fun probeAudio(file: Path): ProbedAudio? = withMediaInput(file) { context ->
        if (avformat_find_stream_info(context, null as AVDictionary?) < 0) return null
        val index = av_find_best_stream(context, AVMEDIA_TYPE_AUDIO, -1, -1, null as AVCodec?, 0)
        if (index < 0) return null
        val stream = context.streams(index)
        val tags = listOf(stream.metadata(), context.metadata())
        fun read(vararg names: String): String {
            for (name in names) for (dict in tags) {
                if (dict == null || dict.isNull) continue
                val value = av_dict_get(dict, name, null, 0)?.value()?.getString(Charsets.UTF_8)?.trim()
                if (!value.isNullOrEmpty()) return value
            }
            return ""
        }
        val timeBase = stream.time_base()
        val seconds = if (stream.duration() > 0 && timeBase.den() > 0) {
            stream.duration().toDouble() * timeBase.num() / timeBase.den()
        } else context.duration() / 1_000_000.0
        ProbedAudio(
            Track(
                path = file.toString(),
                title = read("title").ifBlank { file.nameWithoutExtension },
                artist = read("artist"),
                album = read("album"),
                durationMs = if (seconds.isFinite() && seconds > 0) (seconds * 1_000).roundToLong() else 0L,
                genre = read("genre"),
                disc = read("disc", "discnumber").trackNumber(),
                number = read("track", "tracknumber").trackNumber(),
                albumArtist = read("album_artist", "albumartist"),
                year = read("date", "year"),
                composer = read("composer"),
                comment = read("comment", "description"),
            ),
            read("lyrics", "unsyncedlyrics").takeIf { it.isNotBlank() && it.length <= MAX_LYRICS_BYTES },
        )
}

internal fun probeArtwork(file: Path): ByteArray? = withMediaInput(file) { context ->
    for (index in 0 until context.nb_streams()) {
        val stream = context.streams(index)
        if (stream.disposition() and AV_DISPOSITION_ATTACHED_PIC == 0) continue
        val packet = stream.attached_pic()
        val data = packet.data()
        val size = packet.size()
        if (size in 1..MAX_ARTWORK_BYTES && data != null && !data.isNull) {
            return ByteArray(size).also { data.get(it) }
        }
    }
    null
}

internal fun probeFileInfo(file: Path): SongFileInfo? = withMediaInput(file) { context ->
    if (avformat_find_stream_info(context, null as AVDictionary?) < 0) return null
    val index = av_find_best_stream(context, AVMEDIA_TYPE_AUDIO, -1, -1, null as AVCodec?, 0)
    if (index < 0) return null
    val parameters = context.streams(index).codecpar()
    SongFileInfo(
        codec = avcodec_get_name(parameters.codec_id()).string.uppercase(java.util.Locale.ROOT),
        sampleRateHz = parameters.sample_rate().coerceAtLeast(0),
        bitDepth = parameters.bits_per_raw_sample().takeIf { it > 0 } ?: parameters.bits_per_coded_sample().coerceAtLeast(0),
        channels = parameters.ch_layout().nb_channels().coerceAtLeast(0),
        bitrateKbps = ((parameters.bit_rate().takeIf { it > 0 } ?: context.bit_rate()).coerceAtLeast(0) / 1000)
            .coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        sizeBytes = runCatching { Files.size(file) }.getOrDefault(0),
        chapters = usableChapters((0 until context.nb_chapters().coerceAtMost(MAX_CHAPTERS)).mapNotNull { i ->
            val chapter = context.chapters(i) ?: return@mapNotNull null
            val base = chapter.time_base()
            if (base.den() <= 0 || base.num() <= 0 || chapter.start() < 0L) return@mapNotNull null
            val milliseconds = chapter.start() * 1000.0 * base.num() / base.den()
            val tags = chapter.metadata()?.takeUnless { it.isNull }
            val title = tags?.let { av_dict_get(it, "title", null, 0)?.value()?.getString(Charsets.UTF_8) }
            SongChapter(milliseconds.toLong(), title.orEmpty())
        }, context.duration() / 1000),
    )
}
