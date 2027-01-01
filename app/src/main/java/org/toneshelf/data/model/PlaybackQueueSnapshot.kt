package org.toneshelf.data.model

import kotlinx.serialization.Serializable

@Serializable
data class PlaybackQueueItemSnapshot(
    val mediaId: String,
    val uri: String,
    val title: String? = null,
    val artist: String? = null,
    val albumTitle: String? = null,
    val artworkUri: String? = null,
    val durationMs: Long? = null,
    val playlistId: String? = null,
    val queueSource: String? = null,
)

@Serializable
data class PlaybackQueueSnapshot(
    val items: List<PlaybackQueueItemSnapshot>,
    val currentMediaId: String? = null,
    val currentIndex: Int = 0,
    val currentPositionMs: Long = 0L,
    val playWhenReady: Boolean = false,
    val repeatMode: Int = 0,
    val shuffleEnabled: Boolean = false,
    val savedAtEpochMs: Long = System.currentTimeMillis(),
)

internal fun List<PlaybackQueueItemSnapshot>.occurrence(index: Int, id: String?): Int {
    if (index in indices && (id == null || this[index].mediaId == id)) return index
    return indexOfFirst { it.mediaId == id }.takeIf { it >= 0 } ?: index.coerceIn(0, lastIndex.coerceAtLeast(0))
}

internal fun restoreWindow(index: Int, count: Int): IntRange =
    if (count <= 256) 0 until count else maxOf(0, index - 8)..minOf(count - 1, index + 16)
