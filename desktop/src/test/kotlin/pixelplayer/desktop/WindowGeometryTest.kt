package pixelplayer.desktop

import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WindowGeometryTest {
    @Test
    fun keepsNormalBoundsOnSecondaryMonitorWhileMaximized() {
        val saved = WindowGeometry(-1590, 100, 1100, 730, "Maximized")
        val screens = listOf(Rectangle(0, 0, 1920, 1040), Rectangle(-1920, 0, 1920, 1040))
        assertEquals(saved, saved.onScreens(screens))
    }

    @Test
    fun bringsAnOffscreenWindowBackWhenMonitorWasDisconnected() {
        val saved = WindowGeometry(-1600, 120, 1100, 730, "Maximized")
        val visible = saved.onScreens(listOf(Rectangle(0, 0, 1280, 720)))
        assertNull(visible.x)
        assertNull(visible.y)
        assertEquals(720, visible.height)
        assertEquals("Maximized", visible.placement)
    }
}
