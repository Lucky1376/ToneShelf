package org.toneshelf.data.service.player

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import org.toneshelf.utils.PlaybackSpeedUtils

/** Shared by the two playback decks. The override never enters the saved queue or preferences. */
internal class TrackSpeed {
    private val current = MutableStateFlow<Pair<String, Float>?>(null)
    private val linked = MutableStateFlow(false)

    fun choose(id: String, speed: Float) {
        if (!linked.value && id.isNotBlank() && speed.isFinite()) current.value = id to PlaybackSpeedUtils.normalize(speed)
    }

    fun transition(id: String?) {
        if (current.value?.first != id) clear()
    }

    fun clear() { current.value = null }

    fun link(active: Boolean) {
        linked.value = active
        if (active) clear()
    }

    fun effective(preference: Flow<Float>): Flow<Float> = combine(preference, current, linked) { normal, track, synchronized ->
        if (synchronized) 1f else track?.second ?: normal
    }.distinctUntilChanged()
}
