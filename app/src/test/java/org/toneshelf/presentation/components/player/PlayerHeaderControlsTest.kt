package org.toneshelf.presentation.components.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerHeaderControlsTest {
    @Test fun changingVisibleButtonsPreservesUnavailableSlots() {
        val buttons = listOf("room", "download", "studio", "output", "queue")
        val visible = buttons - "download"
        assertEquals(listOf("output", "download", "room", "studio", "queue"),
            moveHeaderControl(buttons, "output", visible, 0))
        assertEquals(buttons, moveHeaderControl(buttons, "download", visible, 1))
        assertEquals(buttons, moveHeaderControl(buttons, "room", visible, -1))
    }

    @Test fun collapsedReorderLeavesOtherButtonsInPlace() {
        val buttons = listOf("room", "studio", "output", "bookmark", "queue")
        assertEquals(listOf("studio", "room", "output", "bookmark", "queue"),
            moveHeaderControl(buttons, "room", buttons.take(2), 1))
    }
}
