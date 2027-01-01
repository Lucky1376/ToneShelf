package org.toneshelf.library

import kotlinx.serialization.Serializable

@Serializable
data class LayoutOrder(val order: List<String> = emptyList(), val hidden: Set<String> = emptySet()) {
    fun arranged(keys: Collection<String>) = (order.filter { it in keys } + keys).distinct()
    fun visible(keys: Collection<String>) = arranged(keys).filterNot { it in hidden }
}

@Serializable
data class ShelfOptions(
    val pins: List<HomePin> = emptyList(),
    val home: LayoutOrder = LayoutOrder(),
    val menu: LayoutOrder = LayoutOrder(),
    val buttons: LayoutOrder = LayoutOrder(),
    val liked: List<String> = emptyList(),
    val playlistPresets: Map<String, String> = emptyMap(),
    val playlists: List<String> = emptyList(),
    val hidden: Map<String, String> = emptyMap(),
    val autoplay: Boolean = false,
    val resume: String = "off",
    val remaining: Boolean = false,
    val chapters: Boolean = true,
    val fadeIn: Int = 0,
    val fadeOut: Int = 0,
    val menuBlur: Boolean = false,
    val compactOnScroll: Boolean = false,
    val topControls: List<String> = emptyList(),
    val topControlsCollapsed: Boolean = false,
    val reading: ReadingStyle = ReadingStyle(),
)

internal fun <T> List<T>.inCustomOrder(order: List<String>, key: (T) -> String): List<T> {
    if (order.isEmpty() || size < 2) return this
    val ranks = order.withIndex().associate { it.value to it.index }
    return sortedBy { ranks[key(it)] ?: Int.MAX_VALUE }
}

internal fun resumablePosition(duration: Long, position: Long): Long? =
    position.takeIf { duration >= 15 * 60_000L && it in 10_000L until duration - 15_000L }

// Only the local library is eligible. A related artist or genre matters more than a shared album.
internal fun <T> similarTracks(
    seed: T, library: List<T>, excluded: Set<String>,
    key: (T) -> String, artist: (T) -> String, genre: (T) -> String, album: (T) -> String,
): List<T> {
    val author = artist(seed).trim()
    val style = genre(seed).trim()
    val record = album(seed).trim()
    fun same(value: String, other: String) =
        value.isNotEmpty() && !value.equals("<unknown>", true) && value.equals(other.trim(), true)
    val buckets = List(8) { mutableListOf<T>() }
    val seen = hashSetOf(key(seed))
    for (track in library) {
        val id = key(track)
        if (id in excluded || !seen.add(id)) continue
        val score = (if (same(author, artist(track))) 4 else 0) +
            (if (same(style, genre(track))) 2 else 0) + (if (same(record, album(track))) 1 else 0)
        if (score > 0 && buckets[score].size < 12) buckets[score] += track
    }
    return buckets.asReversed().flatten().take(12)
}
