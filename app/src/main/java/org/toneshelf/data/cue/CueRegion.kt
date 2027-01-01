package org.toneshelf.data.cue

import java.io.File

internal const val MAX_CUE_BYTES = 512 * 1024
private const val MARK = ".toneshelf-cue-"

// The library key is deliberately not a path to the writable album image.
data class CueRegion(val image: String, val startMs: Long, val endMs: Long) {
    val key: String get() = image + MARK + startMs + "-" + endMs
    val duration: Long get() = endMs - startMs
}

fun cueRegion(path: String): CueRegion? {
    val mark = path.lastIndexOf(MARK)
    if (mark <= 0) return null
    val image = path.substring(0, mark)
    if (!File(image).isAbsolute) return null
    val bounds = path.substring(mark + MARK.length)
    val start = bounds.substringBefore('-').toLongOrNull() ?: return null
    val end = bounds.substringAfter('-').toLongOrNull() ?: return null
    if (start < 0 || start >= end || end > Long.MAX_VALUE / 1000) return null
    return CueRegion(image, start, end).takeIf { it.key == path }
}

internal fun CueFile.validFor(durationMs: Long): Boolean =
    tracks.size in 2..1000 && tracks.map { it.number }.distinct().size == tracks.size &&
        tracks.all { it.number in 1..9999 && it.startMs in 0 until durationMs && it.startMs < (it.endMs ?: durationMs) }

// Match only a scanned sibling. A path from a sheet never opens a file by itself.
internal fun resolveCueSibling(fileName: String, candidates: List<String>): String? {
    val name = fileName.trim().replace('\\', '/').substringAfterLast('/')
    if (name.isBlank()) return null
    candidates.singleOrNull { File(it).name == name }?.let { return it }
    candidates.singleOrNull { File(it).name.equals(name, true) }?.let { return it }
    val stem = name.substringBeforeLast('.').takeIf { it.isNotBlank() } ?: return null
    return candidates.singleOrNull { File(it).nameWithoutExtension.equals(stem, true) }
}
