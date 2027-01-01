package pixelplayer.desktop.ui

import org.toneshelf.library.lyricStroke

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import java.awt.Color
import java.awt.image.BufferedImage
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.library.LyricLine

@Composable
internal fun PlayerModel.collectPlaybackPosition(trackPath: String?): State<Long> {
    val position = remember(this, trackPath) {
        playerState.map { if (it.current?.path == trackPath) it.audio.positionMs else 0L }.distinctUntilChanged()
    }
    return key(position) {
        val initial = playerState.value
        position.collectAsState(if (initial.current?.path == trackPath) initial.audio.positionMs else 0L)
    }
}

@Composable
internal fun lyricPlaybackPosition(position: State<Long>?, moving: Boolean): State<Long>? {
    if (position == null || !moving) return position
    val interpolated = remember(position) { Animatable(position.value.toFloat()) }
    LaunchedEffect(position) {
        var previous = position.value
        snapshotFlow { position.value }.collectLatest { current ->
            val delta = current - previous
            previous = current
            // Audio reports the played position about every 50 ms. Seek jumps and reversals snap.
            if (delta in 1..160) interpolated.animateTo(current.toFloat(), tween(delta.toInt(), easing = LinearEasing))
            else interpolated.snapTo(current.toFloat())
        }
    }
    return remember(interpolated) { derivedStateOf { interpolated.value.toLong() } }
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
internal fun TimedLyricText(
    line: LyricLine,
    position: State<Long>?,
    offset: Long,
    color: ComposeColor,
    motion: Boolean,
    modifier: Modifier,
    style: TextStyle,
    outline: Int = 0,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    if (line.words.isEmpty() || position == null) {
        org.toneshelf.library.LyricText(line.text, modifier, color, style, outline, onTextLayout)
        return
    }
    val words = remember(line) { line.words.sortedBy { it.timeMs } }
    val timestamps = remember(words) { words.map { it.timeMs } }
    val activeIndex = remember(timestamps, position, offset) {
        derivedStateOf(structuralEqualityPolicy()) { lyricIndex(timestamps, position.value - offset) }
    }
    val layout = remember(line.text) { mutableStateOf<TextLayoutResult?>(null) }
    val muted = color.copy(alpha = color.alpha * .45f)
    Text(
        line.text, modifier.lyricStroke(outline, color) { layout.value }.drawWithCache {
            val textLayout = layout.value
            if (textLayout == null) return@drawWithCache onDrawWithContent { drawContent() }
            val index = activeIndex.value
            val active = words.getOrNull(index)
            val past = Path()
            for (i in 0 until index) {
                val word = words[i]
                past.addPath(textLayout.getPathForRange(word.startIndex, word.startIndex + word.text.length))
            }
            val current = active?.let { textLayout.getPathForRange(it.startIndex, it.startIndex + it.text.length) }
            val duration = active?.let { (it.endMs?.minus(it.timeMs) ?: 180L).coerceIn(1L, 300L) } ?: 1L
            // Keep the glyph layout fixed and update only its paint as playback advances.
            onDrawWithContent {
                clipPath(past, ClipOp.Difference) {
                    if (current == null) drawText(textLayout, color = muted)
                    else clipPath(current, ClipOp.Difference) { drawText(textLayout, color = muted) }
                }
                if (index > 0) clipPath(past) { drawText(textLayout, color = color) }
                if (current != null) {
                    val progress = if (motion) ((position.value - offset - active.timeMs).toFloat() / duration).coerceIn(0f, 1f) else 1f
                    clipPath(current) { drawText(textLayout, color = lerp(muted, color, progress)) }
                }
            }
        }, color = color, style = style, onTextLayout = {
            layout.value = it
            onTextLayout?.invoke(it)
        },
    )
}

internal class LyricTimeline(
    val rows: List<LyricLine>,
    val position: State<Long>?,
    offset: Long,
) {
    private val timestamps = rows.mapNotNull { it.timeMs }
    val active = derivedStateOf(structuralEqualityPolicy()) {
        position?.let { lyricIndex(timestamps, it.value - offset).takeIf { index -> index >= 0 } }
    }
}

// Both lyric views follow the same interpolated position, including during stage changes.
@Composable
internal fun rememberLyricTimeline(state: PlayerState, model: PlayerModel): LyricTimeline {
    val duration = state.audio.durationMs.takeIf { it > 0 } ?: state.current?.durationMs ?: 0L
    val offset = state.lyricsOffsetMs
    val rows = remember(state.lyrics, offset, duration) {
        val timed = state.lyrics.filter { it.timeMs != null }
        timedLyricsWithInstrumentalRows(timed, -offset, duration.takeIf { it > 0 }?.minus(offset))
    }
    val raw = if (rows.isEmpty()) null else model.collectPlaybackPosition(state.current?.path)
    val hasWords = remember(rows) { rows.any { it.words.isNotEmpty() } }
    val moving = hasWords && LocalPixelMotion.current && state.playback.lyricsMotion && !state.desktop.game &&
        state.audio.playing && !state.audio.buffering
    val position = lyricPlaybackPosition(raw, moving)
    return remember(rows, position, offset) { LyricTimeline(rows, position, offset) }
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
    var opaque = 0
    var chromatic = 0
    val hsb = FloatArray(3)
    for (row in 0 until sampleHeight) for (column in 0 until sampleWidth) {
        val pixel = image.getRGB(column * image.width / sampleWidth, row * image.height / sampleHeight)
        if (pixel ushr 24 < 128) continue
        opaque++
        Color.RGBtoHSB((pixel shr 16) and 255, (pixel shr 8) and 255, pixel and 255, hsb)
        val saturation = hsb[1]
        val brightness = hsb[2]
        if (saturation < .16f || brightness < .16f) continue
        chromatic++
        val hue = hsb[0] * 360f
        val bin = (hue / 15f).roundToInt() % weights.size
        val weight = saturation * saturation * (brightness + .4)
        weights[bin] += weight
        hueSums[bin] += weight * if (bin == 0 && hue > 180) hue - 360 else hue
    }
    // Tiny colored accents on a monochrome cover shouldn't tint the whole player.
    if (chromatic == 0 || chromatic < opaque * .05f) return null
    val largest = weights.indices.maxBy { weights[it] }
    return ((hueSums[largest] / weights[largest] + 360) % 360).toFloat()
}
