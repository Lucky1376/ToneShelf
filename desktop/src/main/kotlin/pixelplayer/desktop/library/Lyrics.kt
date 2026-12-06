package pixelplayer.desktop.library

data class LyricWord(val timeMs: Long, val text: String)
data class LyricLine(val timeMs: Long?, val text: String, val words: List<LyricWord> = emptyList())

private const val TIME = """(\d{1,5}):([0-5]\d)(?:[.:](\d{1,3}))?"""
private val lineStamp = Regex("""\[""" + TIME + "]")
private val wordStamp = Regex("<" + TIME + ">")
private val metadata = Regex("""^\[[a-zA-Z]+:.*]$""")
private val offsetTag = Regex("""(?im)^\[offset:\s*([+-]?\d+)\s*]""")
private val ttmlRoot = Regex("""<(?:[\w-]+:)?tt(?:[\s>/])""")

fun parseLyrics(text: String): List<LyricLine> {
    val unmarked = text.removePrefix("\uFEFF")
    val normalized = if (unmarked.trimStart().startsWith('<') && ttmlRoot.containsMatchIn(unmarked)) {
        TtmlLyricsParser.parseToEnhancedLrc(unmarked) ?: return emptyList()
    } else unmarked
    val offset = offsetTag.find(normalized)?.groupValues?.get(1)?.toLongOrNull()
        ?.coerceIn(-1_000_000L, 1_000_000L) ?: 0L
    val lines = normalized.lineSequence().flatMap { raw ->
        val line = raw.trim()
        val stamps = buildList {
            var start = 0
            while (true) {
                val stamp = lineStamp.matchAt(line, start) ?: break
                add(stamp)
                start = stamp.range.last + 1
            }
        }
        if (stamps.isEmpty()) {
            return@flatMap if (line.isEmpty() || metadata.matches(line)) emptySequence()
            else sequenceOf(LyricLine(null, line))
        }
        val content = line.substring(stamps.last().range.last + 1).replaceFirst(voicePrefix, "")
        val stampsPerWord = wordStamp.findAll(content).toList()
        val words = stampsPerWord.mapIndexedNotNull { index, stamp ->
            val word = content.substring(stamp.range.last + 1, stampsPerWord.getOrNull(index + 1)?.range?.first ?: content.length)
            if (word.isEmpty()) null else LyricWord((stamp.milliseconds() + offset).coerceAtLeast(0L), word)
        }
        val displayText = wordStamp.replace(content, "").trim()
        stamps.asSequence().map { LyricLine((it.milliseconds() + offset).coerceAtLeast(0L), displayText, words) }
    }.toList()
    return if (lines.any { it.timeMs != null }) lines.filter { it.timeMs != null }.sortedBy { it.timeMs } else lines
}

private val voicePrefix = Regex("""^v\d{1,4}:\s*""")

private fun MatchResult.milliseconds(): Long {
    val (_, minutes, seconds, fraction) = groupValues
    return minutes.toLong() * 60_000L + seconds.toLong() * 1_000L + fraction.padEnd(3, '0').toLong()
}
