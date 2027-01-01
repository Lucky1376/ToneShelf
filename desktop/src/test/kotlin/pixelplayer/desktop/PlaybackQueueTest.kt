package pixelplayer.desktop

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaybackQueueTest {
    @Test
    fun keepsTwoPreviouslyPlayedTracksAndTwoUpcomingTracksInTheBufferWindow() {
        val queue = PlaybackQueue<String>()
        queue.start("A", listOf("A", "B", "C", "D", "E", "F", "G"))
        repeat(3) { queue.advance() }

        assertEquals(listOf("D", "E", "F", "C", "B"), queue.nearbyTracks())
        assertEquals("C", queue.back())
        assertEquals(listOf("C", "D", "E", "B", "A"), queue.nearbyTracks())

        queue.start("G", listOf("G", "A"))
        assertEquals(listOf("G", "A"), queue.nearbyTracks())
    }

    @Test
    fun clickingDuplicateConsumesOnlyTheSelectedOccurrenceAndKeepsHistory() {
        val queue = PlaybackQueue<String>()
        queue.start("A", listOf("A", "B", "C", "D"))
        queue.append("C")
        val before = queue.entries
        val chosen = before.last()

        assertEquals("C", queue.playOccurrence(chosen.id))
        assertEquals("C", queue.current)
        assertEquals(before.dropLast(1), queue.entries)
        assertEquals("A", queue.back())
        assertEquals(chosen, queue.entries.first())
        assertEquals("C", queue.advance())
        assertEquals(listOf("B", "C", "D"), queue.upcoming)
    }

    @Test
    fun movingAndRemovingDuplicateEntriesUsesOccurrenceIdentity() {
        val queue = PlaybackQueue<String>()
        queue.restore("Now", listOf("A", "B", "A", "C"), shuffle = false)
        val (firstA, b, secondA, c) = queue.entries

        queue.move(secondA.id, firstA.id)
        assertEquals(listOf(secondA, firstA, b, c), queue.entries)
        queue.remove(firstA.id)
        assertNull(queue.playOccurrence(firstA.id))
        assertEquals("Now", queue.current)
        assertEquals(listOf(secondA, b, c), queue.entries)
    }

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

    @Test
    fun startingAnOrderedCollectionReplacesThePreviousShuffledQueue() {
        val queue = PlaybackQueue<String>(Random(19))
        queue.start("B", listOf("A", "B", "C", "D"), shuffle = true)
        queue.start("E", listOf("E", "F", "G", "H"), shuffle = false)
        assertEquals("E", queue.current)
        assertEquals(listOf("F", "G", "H"), queue.upcoming)
        assertEquals("F", queue.advance())
    }

    @Test
    fun serverDisconnectKeepsLocalOccurrencesAndTheirOrder() {
        val queue = PlaybackQueue<String>()
        queue.start("remote/A", listOf("remote/A", "local/B", "remote/A", "remote/C"), occurrence = 0)
        val retainedIds = queue.entries.take(2).map { it.id }
        queue.remap { path ->
            when (path) {
                "remote/A" -> "local/A"
                "remote/C" -> null
                else -> path
            }
        }

        assertEquals("local/A", queue.current)
        assertEquals(listOf("local/B", "local/A"), queue.upcoming)
        assertEquals(retainedIds, queue.entries.map { it.id })
        assertEquals("local/B", queue.advance())
        assertEquals("local/A", queue.back())
    }

    @Test fun handQueueKeepsFifoAcrossShuffleAndBeforeAutomaticTail() {
        val q = PlaybackQueue<String>()
        q.start("A", listOf("A", "B", "C"))
        q.enqueue("X")
        q.enqueue("Y")
        q.insertNext("Z")
        q.suggest(listOf("Auto"))
        q.append("Last")
        assertEquals(listOf("Z", "X", "Y", "B", "C", "Last", "Auto"), q.upcoming)
        q.setShuffle(true)
        assertEquals(listOf("Z", "X", "Y"), q.upcoming.take(3))
        q.setShuffle(false)
        q.clearAutomatic()
        assertEquals(listOf("Z", "X", "Y", "B", "C", "Last"), q.upcoming)
        q.restore("A", q.upcoming, false, setOf(0, 1, 2), last = setOf(5))
        q.enqueue("X")
        assertEquals(listOf("Z", "X", "Y", "X", "B", "C", "Last"), q.upcoming)
    }


    @Test fun shuffleKeepsEachOccurrenceAndManualCopyIndependent() {
        val q = PlaybackQueue<String>(Random(78))
        q.start("A", listOf("A", "B", "A", "B", "C"), occurrence = 0)
        q.enqueue("B")
        q.setShuffle(true)
        assertEquals(5, q.size)
        assertEquals("B", q.advance())
        assertEquals(QueueSource.MANUAL, q.currentSource)
        q.setShuffle(false)
        assertEquals(listOf("B", "A", "B", "C"), q.upcoming)
        q.remove(q.entries[1].id)
        q.setShuffle(true)
        q.setShuffle(false)
        assertEquals(listOf("B", "B", "C"), q.upcoming)
    }

    @Test fun restoreLargeQueuePreservesFilteredIndicesAndDuplicates() {
        val original = PlaybackQueue<String>()
        val paths = List(8_000) { "song-" + it % 317 }
        original.restore("now", paths, true)
        original.enqueue("remote")
        original.enqueue("manual")
        original.append("last")
        original.suggest(listOf("auto"))
        val saved = original.entries.savedQueue { it.takeUnless { path -> path == "remote" } }
        val restored = PlaybackQueue<String>()
        restored.restore("now", saved.paths, true, saved.manual, saved.automatic, saved.last)
        assertEquals(listOf("manual") + paths + listOf("last", "auto"), restored.upcoming)
        assertEquals(QueueSource.MANUAL, restored.entries.first().source)
        assertEquals(QueueSource.AUTOMATIC, restored.entries.last().source)
        assertEquals(QueueSource.LAST, restored.entries[8001].source)
    }

}
