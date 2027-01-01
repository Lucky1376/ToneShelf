package org.toneshelf.data.model

import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

class RestoreWindowTest {
    @Test fun restoreLargeQueueKeepsThePlayingOccurrenceAndBothEdges() {
        val items = List(8_000) { PlaybackQueueItemSnapshot((it % 60).toString(), "file-$it") }
        for (i in listOf(0, 3, 5_390, 7_997, 7_999)) {
            val index = items.occurrence(i, items[i].mediaId)
            val window = restoreWindow(index, items.size)
            val nearby = items.slice(window)
            kotlin.test.assertTrue(nearby.size <= 25)
            assertEquals(items[i], nearby[index - window.first])
            assertEquals(items, items.take(window.first) + nearby + items.drop(window.last + 1))
        }
        assertEquals(0..14, restoreWindow(3, 15))
        assertEquals(3, items.occurrence(6, "3"))
    }
}
