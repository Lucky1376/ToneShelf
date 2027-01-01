package org.toneshelf.utils

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ShelfQueueTest {
    @Test fun queuedItemsKeepOrderAndPriorityOverRecommendations() {
        val tags = listOf(null, "manual", "manual", null, "automatic")
        assertEquals(1, queueInsertionIndex(0, tags.size, next = true, last = false, tags::get))
        assertEquals(3, queueInsertionIndex(0, tags.size, next = false, last = false, tags::get))
        assertEquals(4, queueInsertionIndex(0, tags.size, next = false, last = true, tags::get))
        assertEquals(0, queueInsertionIndex(-1, 0, false, false) { error("No entry") })
    }

    @Test fun shuffleKeepsManualRequestsAndCopiesAheadOfLastAndAutomatic() {
        val ids = listOf("A", "B", "B", "C", "B", "A", "Z", "Q")
        val sources = listOf(null, "manual", null, "manual", null, null, "last", "automatic")
        val original = listOf("A", "A", "B", "B")
        assertEquals(listOf(1, 3, 5, 2, 4, 6, 7), orderQueueTail(0, ids, sources, original, false))
        val shuffled = orderQueueTail(0, ids, sources, original, true)
        assertEquals(listOf(1, 3), shuffled.take(2))
        assertEquals(listOf(6, 7), shuffled.takeLast(2))
        assertEquals((1..7).toList(), shuffled.sorted())
    }

}
