package com.lostf1sh.pixelplayeross.presentation.components

import com.lostf1sh.pixelplayeross.data.model.SyncedLine

private fun SyncedLine.isInstrumental() = line.isBlank() && background?.text.isNullOrBlank() &&
    words.isNullOrEmpty() && background?.words.isNullOrEmpty()

/** Adds display rows without changing the saved lyric data or its timestamps. */
internal fun timedLyricsWithInstrumentalRows(
    lines: List<SyncedLine>,
    offsetMs: Long,
    durationMs: Long,
): List<SyncedLine> {
    val firstTime = lines.firstOrNull()?.time?.toLong() ?: return lines
    val start = offsetMs.coerceAtLeast(0L)
    val end = durationMs.takeIf { it > 0 }?.plus(offsetMs)?.coerceAtMost(Int.MAX_VALUE.toLong())
    return buildList {
        if (firstTime - start >= 1_000L) add(SyncedLine(start.toInt(), ""))
        var latestVocalEnd = Long.MIN_VALUE
        lines.forEachIndexed { index, line ->
            add(line)
            if (line.isInstrumental()) return@forEachIndexed

            val lineStart = line.time.toLong()
            val words = line.words.orEmpty() + line.background?.words.orEmpty()
            val lastWord = words.maxOfOrNull { it.time.toLong() }
            val estimatedEnd = if (lastWord == null) lineStart + 4_000L else lastWord + 2_500L
            val explicitEnd = words.maxOfOrNull { (it.endTime ?: it.time).toLong() }
            latestVocalEnd = maxOf(latestVocalEnd, estimatedEnd, explicitEnd ?: estimatedEnd)

            val next = lines.getOrNull(index + 1)
            if (next?.isInstrumental() == true) return@forEachIndexed
            val boundary = next?.time?.toLong() ?: end ?: return@forEachIndexed
            val minimumGap = if (lastWord == null) 8_000L else 4_000L
            if (latestVocalEnd > lineStart && boundary - latestVocalEnd >= minimumGap) {
                add(SyncedLine(latestVocalEnd.toInt(), ""))
            }
        }
    }
}
