package org.toneshelf.presentation.screens

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class HomeRowsTest {
    @Test fun changingRowsKeepTheChosenOrderOnBothLayouts() {
        val sections = listOf("recent", "pins", "stats", "mix", "daily", "recap")
        assertEquals(sections.dropLast(1), homeRows(sections, true, false, true, false, true, true, false))
        assertEquals(listOf("recent", "stats", "mix"), homeRows(sections, false, false, false, false, false, true, true))
        assertEquals(listOf("recent", "dashboard"), homeRows(listOf("daily", "recent", "stats"), true, true, false, false, true, true, true))
        assertEquals(listOf("daily"), homeRows(listOf("daily"), true, true, false, false, true, true, true))
    }
}
