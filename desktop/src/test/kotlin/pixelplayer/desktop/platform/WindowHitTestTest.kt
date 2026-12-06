package pixelplayer.desktop.platform

import kotlin.test.Test
import kotlin.test.assertEquals

class WindowHitTestTest {
    private fun area(x: Int, y: Int, floating: Boolean = true, fullscreen: Boolean = false) =
        windowArea(x, y, 1000, 800, 8, 36, 46, floating, fullscreen)

    @Test
    fun resizeEdgesTakePrecedenceOverCaptionAndButtons() {
        assertEquals(WindowArea.TopLeft, area(1, 1))
        assertEquals(WindowArea.TopRight, area(999, 1))
        assertEquals(WindowArea.BottomLeft, area(1, 799))
        assertEquals(WindowArea.BottomRight, area(999, 799))
        assertEquals(WindowArea.Top, area(936, 1))
        assertEquals(WindowArea.Bottom, area(500, 799))
        assertEquals(WindowArea.Left, area(1, 400))
        assertEquals(WindowArea.Right, area(999, 400))
    }

    @Test
    fun captionAndSnapButtonLeaveComposeControlsClickable() {
        assertEquals(WindowArea.Caption, area(30, 20))
        assertEquals(WindowArea.Client, area(880, 20))
        assertEquals(WindowArea.Maximize, area(930, 20))
        assertEquals(WindowArea.Client, area(973, 20))
        assertEquals(WindowArea.Client, area(500, 45))
    }

    @Test
    fun maximizedAndFullscreenWindowsHaveNoResizeHandles() {
        assertEquals(WindowArea.Caption, area(1, 1, floating = false))
        assertEquals(WindowArea.Maximize, area(930, 20, floating = false))
        assertEquals(WindowArea.Client, area(930, 20, floating = false, fullscreen = true))
    }
}
