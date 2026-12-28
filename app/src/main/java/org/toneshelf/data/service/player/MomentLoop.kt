package org.toneshelf.data.service.player

import androidx.media3.common.Player
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest

internal data class MomentLoop(val songId: String, val start: Long, val end: Long) {
    init { require(start >= 0 && end > start) }

    fun untilSeek(position: Long, speed: Float): Long =
        ((end - position) / speed.coerceAtLeast(.1f)).toLong().coerceIn(8L, 400L)

    companion object {
        val active = MutableStateFlow<MomentLoop?>(null)

        suspend fun run(player: () -> Player) {
            active.collectLatest { segment ->
                if (segment == null) return@collectLatest
                while (active.value == segment) {
                    val p = player()
                    if (p.currentMediaItem?.mediaId != segment.songId || !p.isCurrentMediaItemSeekable ||
                        p.duration > 0 && segment.end > p.duration + 100) {
                        active.compareAndSet(segment, null)
                        break
                    }
                    val position = p.currentPosition
                    if (!p.isPlaying) delay(150)
                    else if (position >= segment.end - 12) {
                        p.seekTo(segment.start)
                        delay(65)
                    } else delay(segment.untilSeek(position, p.playbackParameters.speed))
                }
            }
        }
    }
}
