package pixelplayer.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import java.awt.Color
import java.awt.image.BufferedImage
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.library.LyricLine

@Composable
internal fun PlayerModel.collectPlaybackPosition(trackPath: String?): State<Long> {
    val position = remember(this, trackPath) {
        state.map { if (it.current?.path == trackPath) it.audio.positionMs else 0L }.distinctUntilChanged()
    }
    return key(position) {
        val initial = state.value
        position.collectAsState(if (initial.current?.path == trackPath) initial.audio.positionMs else 0L)
    }
}

internal fun lyricIndex(timestamps: List<Long>, position: Long): Int {
    var start = 0
    var end = timestamps.size
    while (start < end) {
        val mid = (start + end) ushr 1
        if (timestamps[mid] <= position) start = mid + 1 else end = mid
    }
    return start - 1
}

@Composable
internal fun rememberTimedLyricRows(state: PlayerState): List<LyricLine> {
    val duration = state.audio.durationMs.takeIf { it > 0 } ?: state.current?.durationMs ?: 0L
    val offset = state.lyricsOffsetMs
    return remember(state.lyrics, offset, duration) {
        val timed = state.lyrics.filter { it.timeMs != null }
        timedLyricsWithInstrumentalRows(timed, -offset, duration.takeIf { it > 0 }?.minus(offset))
    }
}

internal fun timedLyricsWithInstrumentalRows(lyrics: List<LyricLine>, start: Long, end: Long?): List<LyricLine> {
    val firstTime = lyrics.firstOrNull()?.timeMs ?: return lyrics
    return buildList {
        if (firstTime - start >= 1_000) add(LyricLine(start, ""))
        lyrics.forEachIndexed { index, line ->
            add(line)
            val lineTime = line.timeMs ?: return@forEachIndexed
            val next = lyrics.getOrNull(index + 1)
            if (line.text.isBlank() || next?.text?.isBlank() == true) return@forEachIndexed
            val boundary = (if (next == null) end else next.timeMs) ?: return@forEachIndexed
            val lastWord = line.words.maxOfOrNull { it.timeMs }
            // LRC without word timing only has a start cue, so allow longer for the sung line.
            val gapStart = if (lastWord == null) lineTime + 4_000 else lastWord + 2_500
            val minimumGap = if (lastWord == null) 8_000 else 4_000
            if (gapStart > lineTime && boundary - gapStart >= minimumGap) {
                add(LyricLine(gapStart, ""))
            }
        }
    }
}

/** Select the most common chromatic family, not the most saturated single pixel. */
internal fun artworkHue(image: BufferedImage): Float? {
    val weights = DoubleArray(24)
    val hueSums = DoubleArray(24)
    val sampleWidth = min(36, image.width)
    val sampleHeight = min(36, image.height)
    val hsb = FloatArray(3)
    for (row in 0 until sampleHeight) for (column in 0 until sampleWidth) {
        val pixel = image.getRGB(column * image.width / sampleWidth, row * image.height / sampleHeight)
        if (pixel ushr 24 < 128) continue
        Color.RGBtoHSB((pixel shr 16) and 255, (pixel shr 8) and 255, pixel and 255, hsb)
        val saturation = hsb[1]
        val brightness = hsb[2]
        if (saturation < .16f || brightness < .16f) continue
        val hue = hsb[0] * 360f
        val bin = (hue / 15f).roundToInt() % weights.size
        val weight = saturation * saturation * (brightness + .4)
        weights[bin] += weight
        hueSums[bin] += weight * if (bin == 0 && hue > 180) hue - 360 else hue
    }
    val largest = weights.indices.maxBy { weights[it] }
    if (weights[largest] == 0.0) return null
    return ((hueSums[largest] / weights[largest] + 360) % 360).toFloat()
}
