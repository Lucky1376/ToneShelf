package pixelplayer.desktop.ui

import java.awt.Color
import java.awt.image.BufferedImage
import kotlin.math.min
import kotlin.math.roundToInt
import pixelplayer.desktop.library.LyricLine

internal fun lyricIndex(timestamps: List<Long>, position: Long): Int {
    var start = 0
    var end = timestamps.size
    while (start < end) {
        val mid = (start + end) ushr 1
        if (timestamps[mid] <= position) start = mid + 1 else end = mid
    }
    return start - 1
}

internal fun timedLyricsWithInstrumentalRows(lyrics: List<LyricLine>, start: Long): List<LyricLine> {
    val firstTime = lyrics.firstOrNull()?.timeMs ?: return lyrics
    return buildList {
        if (firstTime - start >= 1_000) add(LyricLine(start, ""))
        lyrics.forEachIndexed { index, line ->
            add(line)
            val next = lyrics.getOrNull(index + 1) ?: return@forEachIndexed
            val nextTime = next.timeMs ?: return@forEachIndexed
            val lastWord = line.words.maxOfOrNull { it.timeMs } ?: return@forEachIndexed
            val gapStart = lastWord + 2_500
            if (next.text.isNotBlank() && gapStart > (line.timeMs ?: return@forEachIndexed) &&
                nextTime - gapStart >= 4_000) {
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
