package pixelplayer.desktop.library

import java.util.Locale

internal data class LrcTimingRow(
    val timeMs: Long,
    val text: String,
    internal val sourceStart: Int,
    internal val sourceEnd: Int,
    internal val stampIndex: Int,
)

private const val TIME_PARTS = "(\\d{1,5}):([0-5]\\d)(?:[.:](\\d{1,3}))?"
private const val MAX_TIMESTAMP = 5_999_999_999L
private val editorTime = Regex(TIME_PARTS)
private val editorLineStamp = Regex("\\[" + TIME_PARTS + "]")
private val editorWordStamp = Regex("<" + TIME_PARTS + ">")
private val editorOffset = Regex("(?im)^\\[offset:\\s*([+-]?\\d+)\\s*]")
private val editorVoice = Regex("^v\\d{1,4}:\\s*")
private val physicalLines = Regex("[^\\r\\n]+")

internal fun editableLrcRows(source: String): List<LrcTimingRow> {
    val offset = lrcOffset(source)
    return physicalLines.findAll(source).flatMap { physical ->
        val stamps = leadingStamps(physical.value)
        if (stamps.isEmpty()) return@flatMap emptySequence()
        val content = physical.value.substring(stamps.last().range.last + 1).replaceFirst(editorVoice, "")
        val displayed = editorWordStamp.replace(content, "").trim()
        stamps.asSequence().mapIndexed { index, stamp ->
            LrcTimingRow(
                (stamp.toMs() + offset).coerceAtLeast(0),
                displayed,
                physical.range.first,
                physical.range.last + 1,
                index,
            )
        }
    }.sortedBy { it.timeMs }.toList()
}

internal fun editLrcTime(source: String, row: LrcTimingRow, timeMs: Long): String {
    val original = source.substring(row.sourceStart, row.sourceEnd)
    val stamps = leadingStamps(original)
    val selected = stamps[row.stampIndex]
    val originalTime = selected.toMs()
    val requestedTime = (timeMs - lrcOffset(source)).coerceIn(0, MAX_TIMESTAMP)
    if (requestedTime == originalTime || timeMs == row.timeMs) return source
    val delta = requestedTime - originalTime
    val prefix = original.substring(0, stamps.first().range.first)
    val content = original.substring(stamps.last().range.last + 1)
    val shiftedWords = editorWordStamp.replace(content) { word ->
        "<" + formatLrcEditorTime((word.toMs() + delta).coerceIn(0, MAX_TIMESTAMP)) + ">"
    }
    val edited = prefix + "[" + formatLrcEditorTime(requestedTime) + "]" + shiftedWords
    val otherStamps = stamps.filterIndexed { index, _ -> index != row.stampIndex }
    val newline = if ("\r\n" in source) "\r\n" else "\n"
    val replacement = if (otherStamps.isEmpty()) edited else {
        edited + newline + prefix.removePrefix("\uFEFF") + otherStamps.joinToString("") { it.value } + content
    }
    return source.replaceRange(row.sourceStart, row.sourceEnd, replacement)
}

internal fun parseLrcEditorTime(text: String): Long? = editorTime.matchEntire(text.trim())?.toMs()

internal fun formatLrcEditorTime(ms: Long): String {
    val value = ms.coerceIn(0, MAX_TIMESTAMP)
    return String.format(Locale.ROOT, "%02d:%02d.%03d", value / 60_000, value / 1000 % 60, value % 1000)
}

private fun lrcOffset(text: String): Long =
    editorOffset.find(text.removePrefix("\uFEFF"))?.groupValues?.get(1)?.toLongOrNull()?.coerceIn(-1_000_000L, 1_000_000L) ?: 0L

private fun leadingStamps(line: String): List<MatchResult> {
    var cursor = line.indexOfFirst { !it.isWhitespace() && it != '\uFEFF' }
    if (cursor < 0) return emptyList()
    return buildList {
        while (true) {
            val stamp = editorLineStamp.matchAt(line, cursor) ?: break
            add(stamp)
            cursor = stamp.range.last + 1
        }
    }
}

private fun MatchResult.toMs(): Long {
    val (_, minutes, seconds, fraction) = groupValues
    return minutes.toLong() * 60_000 + seconds.toLong() * 1000 + fraction.padEnd(3, '0').toLong()
}
