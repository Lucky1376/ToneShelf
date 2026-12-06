package pixelplayer.desktop.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import pixelplayer.desktop.ArtworkQuality
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.library.Track

@Composable
internal fun <T> PrefetchLibraryArtwork(
    items: List<T>, layoutState: Any, visible: () -> IntRange?,
    load: suspend (T, Long, ArtworkQuality) -> Unit,
) {
    val revision = LocalArtworkRevision.current
    val quality = LocalArtworkQuality.current
    val currentLoad = rememberUpdatedState(load)
    LaunchedEffect(items, layoutState, revision, quality) {
        var previousFirst = 0
        snapshotFlow(visible).collectLatest { viewport ->
            if (viewport == null) return@collectLatest
            val forward = viewport.first >= previousFirst
            previousFirst = viewport.first
            for (index in nearbyArtworkIndices(viewport, items.size, forward)) {
                currentLoad.value(items[index], revision, quality)
            }
        }
    }
}

internal fun nearbyArtworkIndices(visible: IntRange, itemCount: Int, forward: Boolean): List<Int> {
    val ahead = (visible.last - visible.first + 1).coerceIn(4, 18)
    val before = (visible.first - 1 downTo (visible.first - if (forward) 3 else ahead).coerceAtLeast(0))
    val after = (visible.last + 1..(visible.last + if (forward) ahead else 3).coerceAtMost(itemCount - 1))
    return if (forward) after.toList() + before.toList() else before.toList() + after.toList()
}

internal fun LazyListState.artworkViewport(): IntRange? = layoutInfo.visibleItemsInfo.let { visible ->
    if (visible.isEmpty()) null else visible.first().index..visible.last().index
}

internal suspend fun prefetchTrackArtwork(model: PlayerModel, track: Track?, revision: Long, quality: ArtworkQuality, size: ArtworkSize) {
    if (track != null && !track.path.startsWith("http://", true) && !track.path.startsWith("https://", true)) {
        loadArtwork(model, track, ArtworkKey(track.path, revision, null, size, quality), prefetch = true)
    }
}
