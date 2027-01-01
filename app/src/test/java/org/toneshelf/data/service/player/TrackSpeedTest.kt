package org.toneshelf.data.service.player

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

class TrackSpeedTest {
    @Test fun onlyThisTrackAndNeverInSyncPlayback() = runTest {
        val tempo = TrackSpeed()
        val speed = tempo.effective(flowOf(1.1f))
        tempo.choose("episode", 1.4f)
        tempo.transition("episode")
        assertEquals(1.4f, speed.first())
        tempo.transition("music")
        assertEquals(1.1f, speed.first())
        tempo.choose("music", .75f)
        tempo.link(true)
        tempo.choose("music", 1.8f)
        assertEquals(1f, speed.first())
        tempo.link(false)
        assertEquals(1.1f, speed.first())
    }
}
