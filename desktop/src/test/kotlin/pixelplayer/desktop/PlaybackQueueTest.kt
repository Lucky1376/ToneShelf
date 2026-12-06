package pixelplayer.desktop

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaybackQueueTest {
    @Test
    fun keepsPlayNextAtTheFrontWithoutTrimmingNormalOrder() {
        val queue = PlaybackQueue<String>(Random(19))
        queue.start("B", listOf("A", "B", "C", "D"))
        queue.insertNext("D")
        assertEquals(listOf("D", "C"), queue.upcoming)
        assertEquals("D", queue.advance())
        assertEquals("B", queue.back())
        assertEquals("D", queue.peek())
    }

    @Test
    fun repeatOneAppliesAtTrackEndAndNotWhenSkipping() {
        val queue = PlaybackQueue<String>()
        queue.start("A", listOf("A", "B"))
        assertEquals("A", queue.peek(RepeatMode.ONE, automatic = true))
        assertEquals("B", queue.advance(RepeatMode.ONE))
        assertNull(queue.peek())
        assertEquals("A", queue.advance(RepeatMode.ALL))
    }

    @Test
    fun shufflePreservesCurrentAndRestoresUnplayedOrder() {
        val queue = PlaybackQueue<String>(Random(19))
        queue.start("B", listOf("A", "B", "C", "D", "E"))
        queue.setShuffle(true)
        assertEquals("B", queue.current)
        assertEquals(setOf("A", "C", "D", "E"), queue.upcoming.toSet())
        queue.setShuffle(false)
        assertEquals(listOf("C", "D", "E"), queue.upcoming)
    }
}
