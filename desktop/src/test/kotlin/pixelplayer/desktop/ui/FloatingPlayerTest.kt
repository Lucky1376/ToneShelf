@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package pixelplayer.desktop.ui

import java.awt.Rectangle
import java.nio.file.Path
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.jupiter.api.io.TempDir
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.library.Track
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FloatingPlayerTest {
    @Test fun disclosureKeepsOpacityAndReversesWithoutJumping(@TempDir profile: Path) = runBlocking(Dispatchers.Swing) {
        PlayerModel(profile).use { model ->
            withTimeout(10_000) { model.startupReady.first { it } }
            val phase = mutableFloatStateOf(0f)
            val expanded = mutableStateOf(true)
            val state = model.state.value.copy(current = Track("local", "Song"),
                appearance = model.state.value.appearance.copy(miniOpacity = .65f))
            val scene = ImageComposeScene(390, 220, coroutineContext = Dispatchers.Swing) {
                PixelTheme(true, 245f) {
                    CompositionLocalProvider(LocalPixelMotion provides false) {
                        FloatingPlayer(state, model, null, expanded.value, {}, {}, Modifier.fillMaxSize(),
                            progress = { phase.floatValue }) { it() }
                    }
                }
            }
            try {
                for ((progress, height) in listOf(0f to 74, .5f to 147, 1f to 220, .5f to 147, 0f to 74)) {
                    phase.floatValue = progress
                    repeat(3) { yield(); scene.render().close() }
                    val image = scene.render().use { frame ->
                        frame.encodeToData()!!.use { ImageIO.read(it.bytes.inputStream()) }
                    }
                    assertEquals(height, (0 until 220).count { image.getRGB(195, it) ushr 24 > 10 })
                    assertTrue(image.getRGB(195, 4) ushr 24 in 164..168)
                }
                // AWT hasn't resized the transparent frame yet when the spring reaches zero.
                expanded.value = false
                repeat(2) { yield(); scene.render().close() }
                val last = scene.render().use { frame ->
                    frame.encodeToData()!!.use { ImageIO.read(it.bytes.inputStream()) }
                }
                assertEquals(74, (0 until 220).count { last.getRGB(195, it) ushr 24 > 10 })
            } finally { scene.close() }
        }
    }

    @Test fun draggingTheMiniPlayerPreservesBothHeightsAndPinning() {
        val open = pixelplayer.desktop.AppearanceSettings(miniPinned = true).resizedMini(412f, 260f, true)
        val small = open.resizedMini(400f, 92f, false)
        assertEquals(260f, small.miniExpandedHeightDp)
        assertEquals(92f, small.miniHeightDp)
        assertEquals(400f, small.miniWidthDp)
        assertEquals(true, small.miniPinned)
        assertEquals(320f, small.resizedMini(0f, 0f, false).miniWidthDp)
        assertEquals(216f, small.resizedMini(0f, 0f, true).miniExpandedHeightDp)
    }

    @Test fun expandingStaysOnTheCurrentMonitorAndClearOfTheTaskbar() {
        val screens = listOf(Rectangle(0, 0, 2560, 1400), Rectangle(-1920, 0, 1920, 1030))
        assertEquals(Rectangle(-390, 798, 390, 232),
            floatingBounds(Rectangle(-370, 948, 390, 74), screens, 390, 232))
        assertEquals(Rectangle(20, 200, 320, 74),
            floatingBounds(Rectangle(20, 200, 390, 74), screens, 320, 74))
        assertEquals(Rectangle(0, 798, 390, 232),
            floatingBounds(Rectangle(-850, 798, 390, 74), screens.take(1), 390, 232))
    }
}
