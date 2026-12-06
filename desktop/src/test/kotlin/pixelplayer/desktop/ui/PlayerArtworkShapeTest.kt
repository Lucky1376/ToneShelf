package pixelplayer.desktop.ui

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import pixelplayer.desktop.ArtworkShape

class PlayerArtworkShapeTest {
    @Test
    fun allShapeVariantsStayInsideArtworkBoundsForEverySliderExtreme() {
        for (shape in ArtworkShape.entries) for (corner in listOf(0.0, 1.0)) for (petals in listOf(4, 16)) {
            for (step in 0 until 360) {
                val angle = step * PI / 180
                val x = cos(angle)
                val y = sin(angle)
                val radius = polarArtworkRadius(shape, angle, x, y, corner, petals)
                assertTrue(radius.isFinite() && radius > 0.0, "$shape at $step°")
                assertTrue(kotlin.math.abs(x * radius) <= 1.001 && kotlin.math.abs(y * radius) <= 1.001, "$shape at $step°")
            }
        }
    }

    @Test
    fun roundedArtworkReachesSquareAndCircleAtSliderExtremes() {
        val diagonal = PI / 4
        val x = cos(diagonal)
        val y = sin(diagonal)
        assertEquals(1.0 / x, polarArtworkRadius(ArtworkShape.ROUNDED, diagonal, x, y, 0.0, 8), 0.0001)
        assertEquals(1.0, polarArtworkRadius(ArtworkShape.ROUNDED, diagonal, x, y, 1.0, 8), 0.0001)
    }
}
