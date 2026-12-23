@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package pixelplayer.desktop.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing

class CurrentTrackOutlineTest {
    @Test
    fun currentRowKeepsItsOutlineWhenPlaybackControlsTakeFocus() = runBlocking(Dispatchers.Swing) {
        var current by mutableStateOf(true)
        var playing by mutableStateOf(true)
        var primary = 0
        val control = FocusRequester()
        val scene = ImageComposeScene(440, 140, coroutineContext = Dispatchers.Swing) {
            PixelTheme(true, 252f) {
                primary = MaterialTheme.colorScheme.primary.toArgb()
                CompositionLocalProvider(LocalPixelMotion provides false) {
                    Column {
                        MusicTrackRow("Track", "Artist", "1:36", 1, current, playing, true, {}, {}, {}) {}
                        ToolIcon(Glyph.Pause, "Pause", Modifier.focusRequester(control)) { playing = false }
                    }
                }
            }
        }
        try {
            fun edge(): Int {
                scene.render().close()
                return scene.render().use { image ->
                    image.encodeToData()!!.use { ImageIO.read(it.bytes.inputStream()).getRGB(220, 1) }
                }
            }
            val initial = edge()
            assertEquals(primary, initial)
            control.requestFocus()
            val button = Offset(24f, 85f)
            scene.sendPointerEvent(PointerEventType.Press, button, button = PointerButton.Primary)
            scene.sendPointerEvent(PointerEventType.Release, button, button = PointerButton.Primary)
            assertEquals(primary, edge())
            assertEquals(false, playing)
            current = false
            assertNotEquals(primary, edge())
        } finally {
            scene.close()
        }
    }
}
