package pixelplayer.desktop.platform

import java.awt.GraphicsEnvironment
import java.awt.Point
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class HyprlandTest {
    @Test fun scaledScreenDoesNotSelectTheOutputAtTheSameUnscaledCoordinates() {
        val displays = mapOf(Point(0, 0) to "A", Point(1920, 0) to "B", Point(3840, 0) to "C")
        assertEquals("B", Hyprland.outputAt(displays, Point(1920, 0), 1.0))
        assertEquals("B", Hyprland.outputAt(displays, Point(960, 0), 2.0))
        assertEquals("C", Hyprland.outputAt(displays, Point(1920, 0), 2.0))
        assertEquals("D", Hyprland.outputAt(mapOf(Point(-1921, 1081) to "D"), Point(-961, 540), 2.0))
        assertNull(Hyprland.outputAt(displays, Point(3840, 0), 2.0))
    }

    @Test fun matchXwaylandScreensToConnectorsWithoutUsingMonitorNumbers() {
        if (!Hyprland.available || GraphicsEnvironment.isHeadless()) return
        val screens = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices
        val outputs = runBlocking { Hyprland.outputs() }
        val names = screens.map { outputs[it.defaultConfiguration.bounds.location] }
        assertTrue(names.all { !it.isNullOrBlank() })
        assertEquals(screens.size, names.distinct().size)
    }
}
